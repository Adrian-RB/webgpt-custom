package com.adrianrb.webgptcustom

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebSettings
import java.io.ByteArrayInputStream

@Suppress("DEPRECATION")
class WebViewController(
    private val activity: Activity, private val container: ViewGroup,
    private val events: BrowserEngine.Events, private val requestCode: () -> Int,
    private val filter: ProjectFilter = ProjectFilter.Open,
    private val diagnostics: DiscoveryDiagnostics? = null,
    private val exportDiagnostics: ()->Unit = {},
    private val visibleProject: (String?,String?,List<ProjectRef>) -> Unit = { _,_,_ -> }
) : BrowserEngine {
    private val handler = Handler(Looper.getMainLooper())
    private var view: WebView? = null
    private var closed = false
    private var loading = false
    private var awaitingStart = false
    private var lastStarted: String? = null
    private data class PendingDownload(val request: DocumentRequest,val spec: DownloadSpec)
    private data class PendingUpload(val request: DocumentRequest,val multiple: Boolean,
                                     val callback: ValueCallback<Array<Uri>>)
    private var downloadPicker: PendingDownload? = null
    private var committedSafe: String? = null
    private var failed = false
    private var securityBlocked = false
    private var lastRoute: String? = null
    private var lastTitle: String? = null
    private var documentEpoch = 0L
    private var restoreEpoch = 0L
    private var restoring = false
    private var restoreRoute: String? = null
    private var restoreCallback: ((RestoreOutcome) -> Unit)? = null
    private var picker: PendingUpload? = null
    private var permission: PermissionRequest? = null
    private var permissionCode: Int? = null
    private var permissionEpoch = -1L
    private var permissionRoute: String? = null
    private var permissionDialog: AlertDialog? = null
    private var downloadDialog: AlertDialog? = null
    private var foreground = true
    private var touchY = 0f
    private var cover: android.widget.LinearLayout? = null
    private var coverText: android.widget.TextView? = null
    private var projectRows: android.widget.LinearLayout? = null
    private var progress: android.widget.ProgressBar? = null
    private var discoveryStarted=SystemClock.uptimeMillis()
    private var lastDiscoveryScan=0L
    private var lastProbe=0L
    private var probePending=false
    private var probeToken=0L
    private fun numbers(vararg pairs:Pair<String,Int>)=org.json.JSONObject().apply { for((k,v) in pairs)put(k,v) }
    private fun probe(w:WebView) {
        if(diagnostics==null||!foreground||closed||loading||failed||!SecurityPolicy.internal(w.url))return
        val now=SystemClock.uptimeMillis()
        if(now-lastProbe<2000L)return
        if(probePending&&now-lastProbe<4000L)return
        lastProbe=now;probePending=true
        val epoch=documentEpoch;val token=++probeToken;val url=w.url
        w.evaluateJavascript(TraceProbeScript.inspect) { raw ->
            if(token!=probeToken)return@evaluateJavascript
            probePending=false
            if(closed||w!==view||epoch!=documentEpoch||url!=w.url||!foreground)return@evaluateJavascript
            val data=PositionManager.decode(raw)
            log(if(data==null||data.optInt("error")==1)DiscoveryDiagnostics.Event.PROBE_FAILED else DiscoveryDiagnostics.Event.PROBE,data)
        }
    }
    private var landingProjects:List<ProjectRef> = emptyList()
    private var landingStatus=""
    private fun dp(n:Int)=(n*activity.resources.displayMetrics.density+.5f).toInt()
    private fun log(event:DiscoveryDiagnostics.Event,counts:org.json.JSONObject?=null) { diagnostics?.record(event,DiscoveryDiagnostics.route(view?.url),counts) }
    private fun status(message:String,working:Boolean=false) { coverText?.text=message;progress?.visibility=if(working) android.view.View.VISIBLE else android.view.View.GONE }
    private fun clearLanding() { landingProjects=emptyList();landingStatus="";projectRows?.removeAllViews() }
    private fun showLanding(projects:List<ProjectRef>,message:String,working:Boolean) {
        if(landingStatus!=message) { landingStatus=message;status(message,working) } else status(message,working)
        if(landingProjects!=projects) {
            landingProjects=projects.toList()
            projectRows?.removeAllViews()
            for(p in projects)projectRows?.addView(android.widget.Button(activity).apply {
                text=p.name;isAllCaps=false;gravity=android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
                minHeight=dp(48);setOnClickListener { if(!closed&&this@WebViewController.foreground&&rawRoute()==SecurityPolicy.HOME&&landingProjects.contains(p)&&SystemClock.uptimeMillis()-lastVerifiedAt<=1500L) navigate(p.route) else events.notice("Project list expired. Refresh and retry.") }
            })
        }
    }
    private var filterRoute: String? = null
    private var filterProjectId: String? = null
    private var filterProjectName: String? = null
    private var filterProjects: List<ProjectRef> = emptyList()
    private var filterRequest = 0L
    private var filterPending = false
    private var filterDeadline = 0L
    private var lastVerifiedAt = 0L
    private val projectEvidenceGate=ProjectEvidenceGate()
    private data class DeferredActivity(val code:Int,val result:Int,val data:Intent?)
    private var deferredActivity: DeferredActivity? = null
    private var deferredPermission: Pair<Int,IntArray>? = null
    private var deferredUntil=0L
    private var filterAuth = false
    private var filterDeniedRoute: String? = null
    private val filtered get() = filter !== ProjectFilter.Open
    private fun rawRoute()=SecurityPolicy.route(view?.url)
    private fun hideFiltered(message: String = "Checking project access…",invalidate: Boolean = true) {
        if(!filtered) return
        if(invalidate) { filterRequest++; filterPending=false; filterDeadline=0L }
        val hadVisible=filterRoute!=null || filterAuth
        if(hadVisible||invalidate)log(DiscoveryDiagnostics.Event.FILTER_COVER)
        filterRoute=null;filterProjectId=null;filterProjectName=null;filterProjects=emptyList()
        filterAuth=false;lastVerifiedAt=0L
        if(invalidate) projectEvidenceGate.reset()
        if(hadVisible) {
            view?.clearFocus()
            cover?.requestFocus()
            (activity.getSystemService(Activity.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                ?.hideSoftInputFromWindow(container.windowToken,0)
            visibleProject(null,null,emptyList())
        }
        view?.alpha=0f
        view?.importantForAccessibility=android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        clearLanding()
        status(message,message.startsWith("Checking")||message.startsWith("Verifying")||message.startsWith("Rechecking"))
        cover?.visibility=android.view.View.VISIBLE
    }
    private fun revealFiltered(
        route:String?,projectId:String?,projectName:String?,projects:List<ProjectRef>,auth:Boolean=false
    ) {
        if(closed || !filtered) return
        val changed=filterRoute!=route || filterProjectId!=projectId ||
            filterProjectName!=projectName || filterProjects!=projects || filterAuth!=auth
        filterRoute=route;filterProjectId=projectId;filterProjectName=projectName
        filterProjects=projects;filterAuth=auth;lastVerifiedAt=SystemClock.uptimeMillis()
        val landing=route==SecurityPolicy.HOME&&!auth
        view?.alpha=if(landing)0f else 1f
        view?.importantForAccessibility=if(landing) android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        cover?.visibility=if(landing) android.view.View.VISIBLE else android.view.View.GONE
        if(changed) { log(DiscoveryDiagnostics.Event.FILTER_REVEAL,numbers("matches" to projects.size,"filterLocked" to 1));visibleProject(route,projectName,projects) }
    }
    private fun addFilterCover(w: WebView) {
        if(!filtered)return
        val panel=android.widget.LinearLayout(activity).apply {
            orientation=android.widget.LinearLayout.VERTICAL
            gravity=android.view.Gravity.CENTER
            setBackgroundColor(if(activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK==
                android.content.res.Configuration.UI_MODE_NIGHT_YES) 0xFF181818.toInt() else android.graphics.Color.WHITE)
            isClickable=true;isFocusable=true
            setPadding(24,24,24,24)
        }
        val label=android.widget.TextView(activity).apply {
            gravity=android.view.Gravity.CENTER
            text="Checking project access…"
            setTextSize(16f)
        }
        panel.gravity=android.view.Gravity.TOP
        panel.setPadding(dp(16),dp(16),dp(16),dp(12))
        panel.addView(android.widget.TextView(activity).apply { text="Allowed projects";textSize=22f;setTypeface(typeface,android.graphics.Typeface.BOLD) })
        panel.addView(label)
        progress=android.widget.ProgressBar(activity).also { panel.addView(it,android.widget.LinearLayout.LayoutParams(dp(32),dp(32)).apply { gravity=android.view.Gravity.CENTER_HORIZONTAL }) }
        val rows=android.widget.LinearLayout(activity).apply { orientation=android.widget.LinearLayout.VERTICAL }
        projectRows=rows
        panel.addView(android.widget.ScrollView(activity).apply { addView(rows) },android.widget.LinearLayout.LayoutParams(-1,0,1f))
        val actions=android.widget.LinearLayout(activity).apply { orientation=android.widget.LinearLayout.HORIZONTAL }
        fun action(title:String,run:()->Unit) { actions.addView(android.widget.Button(activity).apply { text=title;isAllCaps=false;setOnClickListener { run() } },android.widget.LinearLayout.LayoutParams(0,-2,1f)) }
        if(filter is ProjectFilter.Locked) {
            action("Retry") { log(DiscoveryDiagnostics.Event.RETRY);navigate(SecurityPolicy.HOME) }
            action("Sign in") { navigate("https://chatgpt.com/auth/login") }
        } else { label.text="Filter configuration is unreadable. Access remains blocked.";progress?.visibility=android.view.View.GONE }
        panel.addView(actions)
        panel.addView(android.widget.Button(activity).apply { text="Export diagnostics";isAllCaps=false;setOnClickListener { exportDiagnostics() } })
        cover=panel;coverText=label
        w.alpha=0f
        w.importantForAccessibility=android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        container.addView(panel,ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT))
    }
    private fun authPage(url: String?): Boolean = try {
        val uri=java.net.URI(url)
        SecurityPolicy.internal(url) && (uri.host.equals("auth.openai.com",true) ||
            (uri.host.equals("chatgpt.com",true) && uri.path in listOf("/auth/login","/auth/signup")))
    } catch (_: Exception) { false }
    private fun inspectFilter() {
        if(!filtered || closed || loading || failed || securityBlocked || !foreground) return
        val w=view ?: return
        val policy=filter as? ProjectFilter.Locked
        if(policy==null) { hideFiltered("Project filter configuration is unreadable. Access remains blocked.");return }
        val url=w.url
        val route=rawRoute()
        val pendingDoc=picker?.request ?: downloadPicker?.request
        if((pendingDoc!=null && !pendingDoc.matches(pendingDoc.code,route,documentEpoch)) ||
            (permission!=null && (permissionEpoch!=documentEpoch || permissionRoute!=route))) cancelPending()
        if((deferredActivity!=null || deferredPermission!=null) && SystemClock.uptimeMillis()>=deferredUntil)
            cancelPending()
        if(route!=filterDeniedRoute)filterDeniedRoute=null
        if(authPage(url)) {
            log(DiscoveryDiagnostics.Event.AUTH)
            projectEvidenceGate.reset()
            if(!filterAuth) revealFiltered(null,null,null,emptyList(),true)
            return
        }
        if(route==null) {
            if(filterRoute!=null || filterAuth) { documentEpoch++;cancelPending() }
            hideFiltered("This page cannot be verified in the project-filtered workspace.")
            return
        }
        if(filterRoute!=route) {
            if(filterRoute!=null || filterAuth) { documentEpoch++;cancelPending();projectEvidenceGate.reset() }
            hideFiltered("Checking project access…",false)
        }
        val now=SystemClock.uptimeMillis()
        if(filterRoute!=null && now-lastVerifiedAt>1500L) {
            documentEpoch++;cancelPending();cancelRestore()
            hideFiltered("Project verification timed out.")
        }
        if(filterPending && now<filterDeadline)return
        if(filterPending)log(DiscoveryDiagnostics.Event.INSPECT_TIMEOUT)
        if(route==SecurityPolicy.HOME&&now-discoveryStarted>=3000L&&now-lastDiscoveryScan>=1200L) {
            lastDiscoveryScan=now
            w.evaluateJavascript(ProjectDiscoveryScript.inspect) { raw ->
                if(!closed&&w===view&&url==w.url&&foreground)log(DiscoveryDiagnostics.Event.EXPANSION,PositionManager.decode(raw))
            }
        }
        val token=++filterRequest
        val epoch=documentEpoch
        filterPending=true
        filterDeadline=now+1000
        w.evaluateJavascript(ProjectFilterScript.inspect(policy)) { raw ->
            if(closed || token!=filterRequest || epoch!=documentEpoch || w!==view || loading ||
                failed || !foreground || url!=w.url)return@evaluateJavascript
            filterPending=false
            val o=PositionManager.decode(raw)
            val evidenceAvailable=o!=null && o.optString("route")==route && o.optBoolean("ready")
            if(!evidenceAvailable) {
                log(DiscoveryDiagnostics.Event.INSPECT_FAILED)
                hideFiltered(if(route==SecurityPolicy.HOME&&SystemClock.uptimeMillis()-discoveryStarted<15000L) "Checking project discovery…" else "Unable to identify the project list. Retry or export diagnostics.")
                return@evaluateJavascript
            }
            val counts=o?.optJSONObject("counts")
            log(DiscoveryDiagnostics.Event.DISCOVERY,counts)
            val projects=ProjectAccess.projectsFrom(o,policy)
            val projectName=o.optString("projectName").takeIf { it.isNotBlank()&&it!="null" }.orEmpty()
            val routeProjectId=ProjectAccess.projectIdForRoute(route)
            val projectId=o.optString("projectId").takeIf { it.isNotBlank()&&it!="null" }.orEmpty()
            val projectRoute=o.optString("projectRoute")
            val routeMembership=routeProjectId==projectId ||
                (ProjectAccess.isConversationRoute(route)&&o.optBoolean("membershipVerified"))
            val home=route==SecurityPolicy.HOME&&o.optBoolean("home")
            val verifiedProject=projectId.isNotBlank() && ProjectAccess.projectRoute(projectId)!=null &&
                routeMembership && projectRoute==ProjectAccess.projectRoute(projectId) &&
                o.optBoolean("projectVerified") && projectName.isNotBlank() &&
                policy.matchesProject(projectName) &&
                projects.any { it.id==projectId && ProjectFilter.normalize(it.name)==ProjectFilter.normalize(projectName) }
            val verified=home||verifiedProject
            val evidenceId=if(home)"__home__" else projectId
            val evidenceName=if(home)"__home__" else projectName
            val stable=if(verified)projectEvidenceGate.observe(route,evidenceId,evidenceName,epoch,SystemClock.uptimeMillis())
                else { projectEvidenceGate.reset();false }
            if(verified&&!stable) {
                if(filterRoute!=route||filterProjectId!=projectId||filterProjectName!=projectName)
                    hideFiltered("Verifying project identity…",false)
                return@evaluateJavascript
            }
            if(verified) {
                filterDeniedRoute=null
                revealFiltered(route,if(home)null else projectId,if(home)null else projectName,projects)
                if(home) {
                    val waiting=SystemClock.uptimeMillis()-discoveryStarted<15000L
                    val named=counts?.optInt("namedProjects") ?: 0
                    val message=when {
                        projects.isNotEmpty() -> "Select an allowed project"
                        waiting -> "Discovering your projects…"
                        named>0 -> "No matching projects found in the detected list. Retry to check again."
                        else -> "Unable to discover projects. Sign in, retry, or export diagnostics."
                    }
                    showLanding(projects,message,projects.isEmpty()&&waiting)
                }
                log(DiscoveryDiagnostics.Event.ALLOWED,counts)
                publishApprovedRoute(route,if(home)"Projects" else projectName)
                deliverDeferredResults()
            } else {
                log(DiscoveryDiagnostics.Event.DENIED,counts)
                if(filterRoute!=null) { documentEpoch++;cancelPending();cancelRestore() }
                hideFiltered(if(route==SecurityPolicy.HOME)
                    "Unable to identify the project list. Retry or export diagnostics."
                else "This conversation is not verified as belonging to an allowed project.",false)
                if(route!=SecurityPolicy.HOME&&filterDeniedRoute!=route) {
                    filterDeniedRoute=route
                    events.restrictedRoute(route)
                }
            }
        }
    }

    init {
        // Do not even instantiate a second view if the host is occupied.
        check(container.childCount == 0) { "Existing browser view must be destroyed first" }
        val w = WebView(activity)
        view=w
        try {
        WebView.setWebContentsDebuggingEnabled(false)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            mediaPlaybackRequiresUserGesture = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            if (Build.VERSION.SDK_INT >= 26) safeBrowsingEnabled = true
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, false)
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val url = r.url.toString()
                if(r.isForMainFrame)diagnostics?.record(DiscoveryDiagnostics.Event.NAVIGATION,DiscoveryDiagnostics.route(url),numbers("gesture" to if(r.hasGesture())1 else 0,"mainFrame" to 1))
                if (!r.isForMainFrame) return !SecurityPolicy.isHttps(url)
                return overrideNavigation(url, r.hasGesture())
            }
            override fun shouldOverrideUrlLoading(v: WebView, url: String): Boolean =
                overrideNavigation(url, true)
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                if (r.isForMainFrame && !SecurityPolicy.internal(r.url.toString())) {
                    return WebResourceResponse("text/plain","UTF-8",403,"Blocked",emptyMap(),
                        ByteArrayInputStream("Navigation blocked".toByteArray()))
                }
                return null
            }
            override fun onPageStarted(v: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                if (closed || securityBlocked) return
                if (!SecurityPolicy.internal(url)) {
                    containUnsafeNavigation(v)
                    return
                }
                if (!loading || (restoreRoute!=null && SecurityPolicy.route(url)!=restoreRoute)) cancelRestore()
                hideFiltered()
                documentEpoch++
                cancelPending()
                loading = true
                failed = false
                awaitingStart = false
                lastStarted = url
                discoveryStarted=SystemClock.uptimeMillis();lastDiscoveryScan=0L;lastProbe=0L;probePending=false;probeToken++
                diagnostics?.record(DiscoveryDiagnostics.Event.PAGE_START,DiscoveryDiagnostics.route(url))
                // Do not record a provisional navigation as a committed route.
            }
            override fun doUpdateVisitedHistory(v: WebView, url: String?, isReload: Boolean) {
                if (!closed && !securityBlocked && !loading && !failed) {
                    diagnostics?.record(DiscoveryDiagnostics.Event.HISTORY,DiscoveryDiagnostics.route(url),numbers("reload" to if(isReload)1 else 0))
                    if(filtered) {
                        if(!SecurityPolicy.internal(v.url)) hideFiltered()
                        inspectFilter()
                    } else if(SecurityPolicy.route(url)!=null && SecurityPolicy.route(url)==SecurityPolicy.route(v.url)) publishRoute(v.url,null)
                }
            }
            override fun onPageCommitVisible(v: WebView,url: String) { commitDocument(v,url) }
            override fun onPageFinished(v: WebView,url: String?) { commitDocument(v,url) }
            override fun onReceivedError(v: WebView,r: WebResourceRequest,e: android.webkit.WebResourceError) {
                if (Build.VERSION.SDK_INT >= 23) {
                    log(DiscoveryDiagnostics.Event.RESOURCE_ERROR,numbers("mainFrame" to if(r.isForMainFrame)1 else 0,"errorCode" to kotlin.math.abs(e.errorCode)))
                }
                if(r.isForMainFrame) failDocument(r.url.toString())
            }
            override fun onReceivedError(v: WebView,errorCode: Int,description: String?,failingUrl: String?) {
                if(Build.VERSION.SDK_INT<23) failDocument(failingUrl)
            }
            override fun onReceivedHttpError(v: WebView,r: WebResourceRequest,response: WebResourceResponse) {
                log(DiscoveryDiagnostics.Event.HTTP_ERROR,numbers("mainFrame" to if(r.isForMainFrame)1 else 0,"httpStatus" to response.statusCode))
                if(r.isForMainFrame && response.statusCode>=400) failDocument(r.url.toString())
            }
            override fun onReceivedSslError(v: WebView, h: SslErrorHandler, e: SslError) {
                h.cancel()
                log(DiscoveryDiagnostics.Event.SSL_ERROR,numbers("errorCode" to e.primaryError))
                if (!closed) { if (e.url==v.url || e.url==lastStarted) failDocument(e.url); events.notice("Secure connection failed") }
            }
            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                log(DiscoveryDiagnostics.Event.RENDERER_LOST)
                disposeView(true)
                events.rendererLost()
                return true
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v:WebView,newProgress:Int) { log(DiscoveryDiagnostics.Event.PROGRESS,numbers("progress" to (newProgress/10*10))) }
            override fun onConsoleMessage(message:android.webkit.ConsoleMessage):Boolean {
                // Classify locally, never persist message/source/line or print raw console data.
                val level=message.messageLevel()
                if(level==android.webkit.ConsoleMessage.MessageLevel.ERROR||level==android.webkit.ConsoleMessage.MessageLevel.WARNING){
                    val raw=message.message().orEmpty()
                    val kind=when {
                        raw.contains("SyntaxError",true)->1
                        raw.contains("ReferenceError",true)->2
                        raw.contains("TypeError",true)->3
                        raw.contains("network",true)||raw.contains("failed to fetch",true)->4
                        raw.contains("content security policy",true)||raw.contains("CORS",true)->5
                        else->0
                    }
                    log(DiscoveryDiagnostics.Event.CONSOLE,numbers("consoleKind" to kind,"consoleLevel" to if(level==android.webkit.ConsoleMessage.MessageLevel.ERROR)2 else 1))
                }
                return true
            }
            override fun onReceivedTitle(v: WebView, title: String?) {
                if (!closed && !securityBlocked && !loading && !failed) {
                    if(filtered) {
                        hideFiltered()
                        inspectFilter()
                    } else publishRoute(v.url, title)
                }
            }
            override fun onPermissionRequest(request: PermissionRequest) = requestMicrophone(request)
            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                if (permission === request) cancelPermission(false)
            }
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: android.webkit.GeolocationPermissions.Callback) {
                callback.invoke(origin, false, false)
            }
            override fun onShowFileChooser(v: WebView, callback: ValueCallback<Array<Uri>>,
                                           params: FileChooserParams): Boolean {
                val route=currentRoute()
                if (closed || securityBlocked || route==null || !SecurityPolicy.chatOrigin(v.url) ||
                    params.mode !in listOf(FileChooserParams.MODE_OPEN,FileChooserParams.MODE_OPEN_MULTIPLE)) {
                    callback.onReceiveValue(null)
                    return true
                }
                picker?.callback?.onReceiveValue(null)
                picker = null
                val code = requestCode()
                val types = params.acceptTypes.orEmpty().filter { it.matches(Regex("[A-Za-z0-9*.+_-]+/[A-Za-z0-9*.+_-]+")) }
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = if (types.size == 1) types[0] else "*/*"
                    if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                picker = PendingUpload(DocumentRequest(code,route,documentEpoch),params.mode==FileChooserParams.MODE_OPEN_MULTIPLE,callback)
                return try { activity.startActivityForResult(intent,code); true }
                catch (_: Exception) { picker = null; callback.onReceiveValue(null); true }
            }
        }
        w.setDownloadListener { url, agent, disposition, mime, _ -> confirmDownload(url,agent,disposition,mime) }
        w.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) touchY = event.y
            if (event.actionMasked == MotionEvent.ACTION_MOVE && kotlin.math.abs(event.y-touchY)>8) cancelRestore()
            false
        }
        w.setOnGenericMotionListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_SCROLL) cancelRestore()
            false
        }
        w.setOnKeyListener { _, key, _ ->
            if (key in listOf(android.view.KeyEvent.KEYCODE_PAGE_UP,android.view.KeyEvent.KEYCODE_PAGE_DOWN,
                    android.view.KeyEvent.KEYCODE_DPAD_UP,android.view.KeyEvent.KEYCODE_DPAD_DOWN)) cancelRestore()
            false
        }
        container.addView(w, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT))
        addFilterCover(w)
        handler.post {
            if (!closed && foreground) {
                handler.removeCallbacks(pollTask)
                pollTask.run()
            }
        }
        } catch (error: Exception) {
            // The factory never returns a partially initialized view.
            closed=true
            handler.removeCallbacksAndMessages(null)
            view=null
            runCatching { cover?.let { container.removeView(it) };cover=null }
            runCatching { (w.parent as? ViewGroup)?.removeView(w) }
            runCatching { w.destroy() }
            throw error
        }
    }
    private val pollTask = object : Runnable {
        override fun run() {
            if (closed || !foreground) return
            val w = view ?: return
            if(filtered&&loading&&SystemClock.uptimeMillis()-discoveryStarted>20000L)status("Connection is taking longer than expected. Retry or export diagnostics.")
            if (!loading && !failed && !securityBlocked) {
                val url=w.url
                if(url!=null && url!="about:blank" && !SecurityPolicy.internal(url)) {
                    containUnsafeNavigation(w)
                    return
                }
                probe(w)
                if(filtered) inspectFilter() else publishRoute(url,w.title)
            }
            handler.postDelayed(this,if(filtered) 500 else 1000)
        }
    }
    private fun overrideNavigation(url: String, gesture: Boolean): Boolean {
        if (closed || securityBlocked) return true
        if (SecurityPolicy.internal(url)) {
            if(filtered) hideFiltered()
            return false
        }
        if (gesture && SecurityPolicy.isHttps(url)) {
            try {
                activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW,Uri.parse(url))
                    .addCategory(Intent.CATEGORY_BROWSABLE), "Open external link"))
            } catch (_: Exception) { events.notice("No external browser available") }
        } else events.notice("External or unsafe navigation blocked")
        return true
    }
    private fun containUnsafeNavigation(v: WebView) {
        if(closed || securityBlocked || view!==v) return
        securityBlocked=true
        failed=true
        loading=false
        documentEpoch++
        cancelRestore()
        cancelPending()
        // Stop and disable scripting before disposing; never leave an untrusted
        // document available to the app's file/permission/position callbacks.
        runCatching { v.stopLoading() }
        runCatching { v.settings.javaScriptEnabled=false }
        events.notice("Unsafe navigation blocked")
        handler.post {
            if(!closed && view===v) {
                disposeView(false)
                events.rendererLost()
            }
        }
    }
    private fun commitDocument(v: WebView,url: String?) {
        if(closed || securityBlocked || failed || awaitingStart || view!==v) return
        if(!SecurityPolicy.internal(v.url)) {
            if(v.url!=null && v.url!="about:blank") containUnsafeNavigation(v)
            return
        }
        if(!SecurityPolicy.internal(url)) return
        val started=lastStarted
        // The latest started URL can differ from a SPA route at visible commit.
        // Match the actual callback to the current/start URL, not an unrelated older load.
        val matchesCurrent=url==v.url || (SecurityPolicy.route(url)!=null && SecurityPolicy.route(url)==SecurityPolicy.route(v.url))
        val matchesStart=url==started || (SecurityPolicy.route(url)!=null && SecurityPolicy.route(url)==SecurityPolicy.route(started))
        if(!matchesCurrent && !(loading && matchesStart)) return
        val wasLoading=loading
        loading=false
        if(wasLoading)log(DiscoveryDiagnostics.Event.PAGE_READY)
        publishRoute(v.url,v.title)
        if(wasLoading && !filtered) currentRoute()?.let { events.routeChanged(it,v.title) }
    }
    private fun failDocument(url: String?) {
        if(closed || failed || awaitingStart || (url!=lastStarted && url!=view?.url)) return
        failed=true
        loading=false
        log(DiscoveryDiagnostics.Event.PAGE_FAILED)
        hideFiltered("Page could not be verified. Return to allowed projects or refresh.")
        cancelRestore()
        cancelPending()
        events.navigationFailed()
        events.notice("Page could not load. Refresh to retry.")
    }
    private fun publishRoute(url: String?, title: String?) {
        if (closed || securityBlocked || !SecurityPolicy.internal(url)) return
        if(filtered) { inspectFilter();return }
        publishApprovedRoute(SecurityPolicy.route(url),title)
    }
    private fun publishApprovedRoute(route: String?,title: String?) {
        if (route!=null) committedSafe=route
        if (route != lastRoute) {
            if(restoreRoute!=null && restoreRoute!=route) cancelRestore()
            if (lastRoute != null && !filtered) {
                documentEpoch++
                cancelPending()
            }
            lastRoute = route
            lastTitle = null
            if (route != null) events.routeChanged(route,null)
        }
        val label = title?.take(120)?.takeIf { it.isNotBlank() }
        if (route != null && label != null && label != lastTitle) {
            lastTitle = label
            events.routeChanged(route,label)
        }
    }
    override fun currentRoute() = if (closed || securityBlocked || loading || awaitingStart || failed) null
        else rawRoute()?.takeIf { !filtered || (filterRoute==it && SystemClock.uptimeMillis()-lastVerifiedAt<=1500L) }
    override fun checkpointRoute() = if(filtered) currentRoute() else currentRoute() ?: committedSafe
    override fun navigate(url: String) {
        if (closed || securityBlocked || !SecurityPolicy.internal(url)) return
        diagnostics?.record(DiscoveryDiagnostics.Event.ACTION,DiscoveryDiagnostics.route(url),numbers("step" to 1))
        if(filter===ProjectFilter.Damaged) { hideFiltered("Filter configuration is unreadable. Reset app data to recover.");return }
        discoveryStarted=SystemClock.uptimeMillis();lastDiscoveryScan=0L
        hideFiltered("Checking connection to ChatGPT…")
        cancelRestore()
        cancelPending()
        documentEpoch++
        failed=false
        loading = true
        awaitingStart = true
        lastStarted = null
        view?.loadUrl(url)
    }
    override fun reload() {
        log(DiscoveryDiagnostics.Event.ACTION,numbers("step" to 2))
        if (closed || securityBlocked || filter===ProjectFilter.Damaged) return
        if (failed || !SecurityPolicy.internal(view?.url)) { navigate(committedSafe ?: SecurityPolicy.HOME); return }
        hideFiltered()
        cancelRestore()
        cancelPending()
        documentEpoch++
        failed=false
        loading = true
        awaitingStart = true
        lastStarted = null
        view?.reload()
    }
    override fun capture(callback: (PageSnapshot?) -> Unit) {
        val w = view
        val route = currentRoute()
        if (w == null || route == null || closed) { callback(null); return }
        val epoch = documentEpoch
        val wasRestoring = restoring
        var delivered = false
        val timeout = Runnable {
            if (!delivered) { delivered = true; callback(null) }
        }
        handler.postDelayed(timeout,750)
        w.evaluateJavascript(PositionManager.capture(route)) { raw ->
            if (!delivered) {
                delivered = true
                handler.removeCallbacks(timeout)
                if (closed || epoch != documentEpoch || currentRoute()!=route) callback(null)
                else {
                    val o = PositionManager.decode(raw)
                    if (o?.optString("route") != route) callback(null)
                    else callback(PageSnapshot(route,if (wasRestoring || restoring) null else PositionManager.parsePosition(o),
                        if (picker!=null || permission!=null || downloadPicker!=null) WorkState.ACTIVE else runCatching { WorkState.valueOf(o.optString("work")) }.getOrDefault(WorkState.UNKNOWN)))
                }
            }
        }
    }
    override fun restore(route: String, target: PositionTarget, position: Position?, callback: (RestoreOutcome) -> Unit) {
        cancelRestore()
        if (closed || (target == PositionTarget.SAVED && position == null)) { callback(RestoreOutcome.UNAVAILABLE); return }
        restoring = true
        restoreRoute=route
        restoreCallback = callback
        val token = restoreEpoch
        val start = SystemClock.uptimeMillis()
        var stableSince = -1L
        var previous: String? = null
        val attempt = object : Runnable {
            override fun run() {
                if (closed || token != restoreEpoch) return
                val elapsed = SystemClock.uptimeMillis()-start
                if (elapsed >= 10000) { finishRestore(token,RestoreOutcome.UNAVAILABLE); return }
                val w = view
                if (w == null) { finishRestore(token,RestoreOutcome.UNAVAILABLE); return }
                if (loading || currentRoute()!=route) { handler.postDelayed(this,200); return }
                val fallback = position?.anchor == null || elapsed >= 5000
                w.evaluateJavascript(PositionManager.restore(route,target,position,fallback)) { result ->
                    if (closed || token != restoreEpoch) return@evaluateJavascript
                    if (currentRoute()!=route) { finishRestore(token,RestoreOutcome.UNAVAILABLE); return@evaluateJavascript }
                    val info=PositionManager.decode(result)
                    val ok=info?.optBoolean("ok")==true && info.optDouble("actual").isFinite() &&
                        info.optDouble("dest").isFinite() && kotlin.math.abs(info.optDouble("actual")-info.optDouble("dest"))<=3
                    val now=SystemClock.uptimeMillis()
                    val signature=if(ok) listOf(info!!.optDouble("max").toInt(),
                        info.optDouble("dest").toInt(),info.optInt("count"),info.optBoolean("anchorFound"),info.optBoolean("exact")).joinToString(":") else null
                    if(signature==null || signature!=previous) stableSince=if(ok) now else -1L
                    previous=signature
                    if(ok && stableSince>=0 && now-stableSince>=1200) finishRestore(token,if(info?.optBoolean("exact")==true) RestoreOutcome.EXACT else RestoreOutcome.APPROXIMATE)
                    else handler.postDelayed(this,250)
                }
            }
        }
        handler.post(attempt)
        handler.postDelayed({ if (token == restoreEpoch && restoring) finishRestore(token,RestoreOutcome.UNAVAILABLE) },10500)
    }
    private fun finishRestore(token: Long, outcome: RestoreOutcome) {
        if (token != restoreEpoch || !restoring) return
        restoreEpoch++
        restoring = false
        restoreRoute=null
        val cb = restoreCallback
        restoreCallback = null
        cb?.invoke(outcome)
    }
    override fun cancelRestore() {
        restoreEpoch++
        restoring = false
        restoreRoute=null
        // User/navigation cancellation is intentional, not a restore error.
        restoreCallback = null
    }
    private fun requestMicrophone(request: PermissionRequest) {
        if (closed || securityBlocked || !foreground || currentRoute()==null || !SecurityPolicy.chatOrigin(request.origin.toString()) ||
            !SecurityPolicy.chatOrigin(view?.url) ||
            request.origin.host != Uri.parse(view?.url ?: "").host ||
            !request.resources.contentEquals(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))) {
            request.deny(); return
        }
        cancelPermission(true)
        permission = request
        permissionEpoch = documentEpoch
        permissionRoute = currentRoute()
        permissionDialog = AlertDialog.Builder(activity).setTitle("Microphone access")
            .setMessage("Allow ${request.origin.host} to use the microphone for this request?")
            .setNegativeButton("Deny") { _,_ -> cancelPermission(true) }
            .setPositiveButton("Allow") { _,_ ->
                permissionDialog = null
                if (!validPermission()) cancelPermission(true)
                else if (Build.VERSION.SDK_INT >= 23 &&
                    activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    val code = requestCode()
                    permissionCode = code
                    activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),code)
                } else grantMicrophone()
            }.setOnCancelListener { cancelPermission(true) }.create()
        permissionDialog?.show()
    }
    private fun validPermission(): Boolean {
        val p = permission ?: return false
        return !closed && permissionEpoch==documentEpoch && permissionRoute!=null && permissionRoute==currentRoute() && SecurityPolicy.chatOrigin(view?.url) &&
            SecurityPolicy.chatOrigin(p.origin.toString()) && p.origin.host==Uri.parse(view?.url ?: "").host
    }
    private fun grantMicrophone() {
        if (!validPermission()) { cancelPermission(true); return }
        val p = permission
        permission = null; permissionCode = null; permissionRoute = null
        p?.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
    }
    private fun cancelPermission(deny: Boolean) {
        val p = permission
        permission = null; permissionCode = null; permissionRoute = null
        permissionDialog?.dismiss(); permissionDialog = null
        if (deny) p?.deny()
    }
    override fun permissionResult(code: Int, grants: IntArray): Boolean {
        if (permissionCode != code) return false
        if(filtered && grants.size==1 && grants[0]==PackageManager.PERMISSION_GRANTED &&
            permissionEpoch==documentEpoch && permissionRoute==rawRoute() && (!foreground || currentRoute()==null)) {
            deferredPermission=code to grants.copyOf()
            deferredUntil=SystemClock.uptimeMillis()+10000
            return true
        }
        if (grants.size==1 && grants[0]==PackageManager.PERMISSION_GRANTED) grantMicrophone()
        else cancelPermission(true)
        return true
    }
    private fun hasGrant(uri: Uri, flag: Int): Boolean =
        uri.scheme=="content" && uri.authority!=null && activity.checkUriPermission(uri,
            android.os.Process.myPid(),android.os.Process.myUid(),flag)==PackageManager.PERMISSION_GRANTED
    private fun deliverDeferredResults() {
        val a=deferredActivity
        val p=deferredPermission
        deferredActivity=null;deferredPermission=null;deferredUntil=0L
        a?.let { activityResult(it.code,it.result,it.data) }
        p?.let { permissionResult(it.first,it.second) }
    }
    override fun activityResult(code: Int, result: Int, data: Intent?): Boolean {
        val pending=listOfNotNull(picker?.request,downloadPicker?.request).firstOrNull { it.code==code }
        if(filtered && result==Activity.RESULT_OK && pending?.matches(code,rawRoute(),documentEpoch)==true &&
            (!foreground || currentRoute()==null)) {
            deferredActivity=DeferredActivity(code,result,data)
            deferredUntil=SystemClock.uptimeMillis()+10000
            return true
        }
        val destination=downloadPicker
        if(destination?.request?.code==code) {
            downloadPicker=null
            val uri=data?.data
            if(result==Activity.RESULT_OK && uri!=null && destination.request.matches(code,currentRoute(),documentEpoch) && hasGrant(uri,Intent.FLAG_GRANT_WRITE_URI_PERMISSION)) {
                SecureDownload.start(activity.applicationContext,destination.spec,uri)
            } else if(result==Activity.RESULT_OK) events.notice("Download destination access denied")
            return true
        }
        val p = picker ?: return false
        if (p.request.code != code) return false
        picker = null
        val uris = if (result == Activity.RESULT_OK && p.request.matches(code,currentRoute(),documentEpoch) && SecurityPolicy.chatOrigin(view?.url)) {
            val clip = data?.clipData
            val list: List<Uri?> = if (clip != null) (0 until clip.itemCount).map { clip.getItemAt(it).uri }
                else listOf(data?.data)
            val valid=validateSelection(list,p.multiple) { hasGrant(it,Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            valid?.toTypedArray()
        } else null
        p.callback.onReceiveValue(uris)
        return true
    }
    private fun confirmDownload(url: String, agent: String?, disposition: String?, mime: String?) {
        val route=currentRoute()
        if (closed || !foreground || route==null || !SecurityPolicy.chatOrigin(view?.url) || !SecurityPolicy.download(url)) {
            events.notice("Unsupported or unsafe download"); return
        }
        val filename = SecurityPolicy.safeFilename(URLUtil.guessFileName(url,disposition,mime))
        val epoch = documentEpoch
        downloadDialog?.dismiss()
        downloadDialog = AlertDialog.Builder(activity).setTitle("Download file?")
            .setMessage(filename + "\n" + Uri.parse(url).host)
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Download") { _,_ ->
                if (closed || epoch!=documentEpoch || route!=currentRoute() || !SecurityPolicy.download(url)) return@setPositiveButton
                try {
                    val code=requestCode()
                    val spec=DownloadSpec(url,filename,mime)
                    downloadPicker=PendingDownload(DocumentRequest(code,route,epoch),spec)
                    val intent=Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type=mime?.takeIf { it.matches(Regex("[A-Za-z0-9.+_-]+/[A-Za-z0-9.+_-]+")) } ?: "application/octet-stream"
                        putExtra(Intent.EXTRA_TITLE,filename)
                        addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    }
                    activity.startActivityForResult(intent,code)
                } catch (_: Exception) { downloadPicker=null; events.notice("Download destination unavailable") }
            }.create()
        downloadDialog?.show()
    }
    private fun cancelPending() {
        deferredActivity=null;deferredPermission=null;deferredUntil=0L
        downloadPicker=null
        val p = picker; picker = null
        runCatching { p?.callback?.onReceiveValue(null) }
        runCatching { cancelPermission(true) }
        downloadDialog?.dismiss(); downloadDialog = null
    }
    override fun foreground() {
        if(closed) return
        foreground=true
        log(DiscoveryDiagnostics.Event.FOREGROUND)
        view?.onResume()
        if(filtered) { hideFiltered();inspectFilter() }
        handler.removeCallbacks(pollTask)
        handler.post(pollTask)
    }
    override fun background() {
        foreground=false
        log(DiscoveryDiagnostics.Event.BACKGROUND)
        handler.removeCallbacks(pollTask)
        if(filtered) hideFiltered("Rechecking project access on return…")
        view?.onPause()
    }
    override fun close() = disposeView(false)
    private fun disposeView(rendererGone: Boolean) {
        if (closed) return
        closed = true
        cancelRestore()
        handler.removeCallbacksAndMessages(null)
        cancelPending()
        val w = view
        view = null
        cover?.let { container.removeView(it) };cover=null;coverText=null
        if(filtered) visibleProject(null,null,emptyList())
        if (w != null) {
            try {
                if (!rendererGone) {
                    runCatching { w.stopLoading() }
                    runCatching { w.setDownloadListener(null) }
                    runCatching { w.webChromeClient = null }
                    runCatching { w.webViewClient = WebViewClient() }
                }
            } finally {
                try { (w.parent as? ViewGroup)?.removeView(w) }
                finally { w.destroy() }
            }
        }
    }
}

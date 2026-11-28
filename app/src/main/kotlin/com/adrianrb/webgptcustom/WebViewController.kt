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
    private val filter: ConversationFilter = ConversationFilter.Open,
    private val visibleTitle: (String?,String?) -> Unit = { _,_ -> }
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
    private var filterRoute: String? = null
    private var filterTitle: String? = null
    private var filterRequest = 0L
    private var filterPending = false
    private var filterDeadline = 0L
    private var lastVerifiedAt = 0L
    private var lastFilterDocumentTitle: String? = null
    private val evidenceGate=FilterEvidenceGate()
    private var renameConfirmation: AlertDialog? = null
    private data class DeferredActivity(val code:Int,val result:Int,val data:Intent?)
    private var deferredActivity: DeferredActivity? = null
    private var deferredPermission: Pair<Int,IntArray>? = null
    private var deferredUntil=0L
    private var filterAuth = false
    private var filterDeniedRoute: String? = null
    private var creationPrefix: String? = (filter as? ConversationFilter.Locked)?.words?.firstOrNull()
    private var renameAttempted: String? = null
    private var candidateRename: Triple<String,String,String>? = null
    private var renameButton: android.widget.Button? = null
    private val filtered get() = filter !== ConversationFilter.Open
    private fun rawRoute()=SecurityPolicy.route(view?.url)
    private fun hideFiltered(message: String = "Checking conversation access…",invalidate: Boolean = true) {
        if(!filtered) return
        if(invalidate) { filterRequest++; filterPending=false; filterDeadline=0L; candidateRename=null; renameButton?.visibility=android.view.View.GONE; renameConfirmation?.dismiss();renameConfirmation=null }
        val hadVisible=filterRoute!=null || filterAuth
        filterRoute=null; filterTitle=null; filterAuth=false; lastVerifiedAt=0L
        if(invalidate) evidenceGate.reset()
        if(hadVisible) {
            view?.clearFocus()
            cover?.requestFocus()
            (activity.getSystemService(Activity.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                ?.hideSoftInputFromWindow(container.windowToken,0)
        }
        view?.alpha=0f
        view?.importantForAccessibility=android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        coverText?.text=message
        cover?.visibility=android.view.View.VISIBLE
        if(hadVisible) visibleTitle(null,null)
    }
    private fun revealFiltered(route: String?,title: String?,auth: Boolean=false) {
        if(closed || !filtered) return
        val changed=filterRoute!=route || filterTitle!=title || filterAuth!=auth
        filterRoute=route;filterTitle=title;filterAuth=auth;lastVerifiedAt=SystemClock.uptimeMillis()
        view?.alpha=1f
        view?.importantForAccessibility=android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        cover?.visibility=android.view.View.GONE
        candidateRename=null;renameButton?.visibility=android.view.View.GONE
        if(changed) visibleTitle(route,title)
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
            text="Checking conversation access…"
            setTextSize(16f)
        }
        panel.addView(label)
        panel.addView(android.widget.Button(activity).apply {
            text="Return to filtered home"
            setOnClickListener { navigate(SecurityPolicy.HOME) }
            isEnabled=filter is ConversationFilter.Locked
        })
        renameButton=android.widget.Button(activity).apply {
            text="Apply prefix to newly created chat"
            visibility=android.view.View.GONE
            setOnClickListener {
                val candidate=candidateRename ?: return@setOnClickListener
                if(rawRoute()!=candidate.first || closed || loading || !this@WebViewController.foreground)return@setOnClickListener
                renameConfirmation?.dismiss()
                renameConfirmation=AlertDialog.Builder(activity).setTitle("Apply selected prefix?")
                    .setMessage("Only continue if you just created this chat. This attempts to rename that new conversation on ChatGPT. Existing conversations must not be renamed by the filter.")
                    .setNegativeButton("Cancel",null)
                    .setPositiveButton("Apply") { _,_ ->
                        if(candidateRename==candidate && rawRoute()==candidate.first && !closed && !loading && this@WebViewController.foreground) {
                            renameAttempted=candidate.first;candidateRename=null
                            renameButton?.visibility=android.view.View.GONE
                            view?.evaluateJavascript(FilterScript.tryRenameNew(candidate.first,candidate.second,candidate.third)) { result ->
                                if(!closed && rawRoute()==candidate.first && result!="true") {
                                    coverText?.text="Website rename control unavailable. Rename the new chat in ChatGPT outside this app, then refresh."
                                }
                            }
                        }
                    }.create()
                renameConfirmation?.show()
            }
        }
        panel.addView(checkNotNull(renameButton))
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
    override fun prepareNewChat(prefix: String) {
        if((filter as? ConversationFilter.Locked)?.words?.contains(prefix)==true && !closed) creationPrefix=prefix
    }
    private fun inspectFilter() {
        if(!filtered || closed || loading || failed || securityBlocked || !foreground) return
        val w=view ?: return
        val policy=filter as? ConversationFilter.Locked
        if(policy==null) { hideFiltered("Filter configuration is unreadable. Reset app data to recover.");return }
        val url=w.url
        val route=rawRoute()
        val pendingDoc=picker?.request ?: downloadPicker?.request
        if((pendingDoc!=null && !pendingDoc.matches(pendingDoc.code,route,documentEpoch)) ||
            (permission!=null && (permissionEpoch!=documentEpoch || permissionRoute!=route))) cancelPending()
        if((deferredActivity!=null || deferredPermission!=null) && SystemClock.uptimeMillis()>=deferredUntil)
            cancelPending()
        if(route==SecurityPolicy.HOME && creationPrefix==null) creationPrefix=policy.words.first()
        if(authPage(url)) {
            evidenceGate.reset()
            if(!filterAuth) revealFiltered(null,null,true)
            return
        }
        if(route==null) {
            if(filterRoute!=null || filterAuth) { documentEpoch++;cancelPending() }
            hideFiltered("This page cannot be verified in the filtered workspace.")
            return
        }
        if(filterRoute!=route) {
            if(filterRoute!=null || filterAuth) { documentEpoch++;cancelPending();evidenceGate.reset() }
            // Preserve in-flight inspections of the same document.
            hideFiltered("Checking conversation access…",false)
        }
        val now=SystemClock.uptimeMillis()
        if(filterRoute!=null && now-lastVerifiedAt>1500L) {
            // A stalled renderer must not extend an old title approval indefinitely.
            documentEpoch++;cancelPending();cancelRestore()
            hideFiltered("Conversation verification timed out.")
        }
        if(filterPending && now<filterDeadline) return
        val token=++filterRequest
        val epoch=documentEpoch
        filterPending=true
        filterDeadline=SystemClock.uptimeMillis()+1000
        w.evaluateJavascript(FilterScript.inspect(policy,creationPrefix)) { raw ->
            if(closed || token!=filterRequest || epoch!=documentEpoch || w!==view || loading ||
                failed || !foreground || url!=w.url) return@evaluateJavascript
            filterPending=false
            val o=PositionManager.decode(raw)
            val title=o?.optString("title").orEmpty()
            val verified=o!=null && o.optString("route")==route && o.optBoolean("ready") &&
                (if(route==SecurityPolicy.HOME) o.optBoolean("home") else title.isNotBlank()&&policy.matches(title))
            val evidenceTime=SystemClock.uptimeMillis()
            val stable=if(verified) evidenceGate.observe(route,title,epoch,evidenceTime) else { evidenceGate.reset();false }
            if(verified && !stable) {
                // A new route needs two agreeing observations before its native cover is removed.
                if(filterRoute!=route || filterTitle!=title.takeIf { route!=SecurityPolicy.HOME }) hideFiltered("Verifying conversation title…",false)
                return@evaluateJavascript
            }
            if(verified) {
                filterDeniedRoute=null
                if(route!=SecurityPolicy.HOME) creationPrefix=null
                val fresh=filterRoute!=route
                revealFiltered(route,if(route==SecurityPolicy.HOME) null else title)
                publishApprovedRoute(route,if(route==SecurityPolicy.HOME) "ChatGPT" else title)
                if(fresh) events.routeChanged(route,if(route==SecurityPolicy.HOME) "ChatGPT" else title)
                deliverDeferredResults()
            } else {
                if(filterRoute!=null) { documentEpoch++;cancelPending();cancelRestore() }
                candidateRename=null;renameButton?.visibility=android.view.View.GONE
                hideFiltered(if(renameAttempted==route) "Title still unverified. If prefix assignment failed, rename the new chat in ChatGPT outside this app and refresh." else "Conversation unavailable: its title has not been verified against the locked filter.",false)
                if(o!=null && o.optString("route")==route && route!=SecurityPolicy.HOME && title.isNotBlank() && !policy.matches(title)) {
                    val prefix=creationPrefix
                    if(prefix!=null && o.optBoolean("newChat") && renameAttempted!=route) {
                        candidateRename=Triple(route,prefix,title)
                        renameButton?.visibility=android.view.View.VISIBLE
                        coverText?.text="New chat title does not yet match. Apply the selected prefix, or return to filtered home."
                    } else if(filterDeniedRoute!=route && renameAttempted!=route) {
                        cancelPending()
                        filterDeniedRoute=route
                        events.restrictedRoute(route)
                    }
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
                // Do not record a provisional navigation as a committed route.
            }
            override fun doUpdateVisitedHistory(v: WebView, url: String?, isReload: Boolean) {
                if (!closed && !securityBlocked && !loading && !failed) {
                    if(filtered) {
                        if(rawRoute()!=filterRoute || !SecurityPolicy.internal(v.url)) hideFiltered()
                        inspectFilter()
                    } else if(SecurityPolicy.route(url)!=null && SecurityPolicy.route(url)==SecurityPolicy.route(v.url)) publishRoute(v.url,null)
                }
            }
            override fun onPageCommitVisible(v: WebView,url: String) { commitDocument(v,url) }
            override fun onPageFinished(v: WebView,url: String?) { commitDocument(v,url) }
            override fun onReceivedError(v: WebView,r: WebResourceRequest,e: android.webkit.WebResourceError) {
                if(r.isForMainFrame) failDocument(r.url.toString())
            }
            override fun onReceivedError(v: WebView,errorCode: Int,description: String?,failingUrl: String?) {
                if(Build.VERSION.SDK_INT<23) failDocument(failingUrl)
            }
            override fun onReceivedHttpError(v: WebView,r: WebResourceRequest,response: WebResourceResponse) {
                if(r.isForMainFrame && response.statusCode>=400) failDocument(r.url.toString())
            }
            override fun onReceivedSslError(v: WebView, h: SslErrorHandler, e: SslError) {
                h.cancel()
                if (!closed) { if (e.url==v.url || e.url==lastStarted) failDocument(e.url); events.notice("Secure connection failed") }
            }
            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                disposeView(true)
                events.rendererLost()
                return true
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(v: WebView, title: String?) {
                if (!closed && !securityBlocked && !loading && !failed) {
                    if(filtered) {
                        if(title!=lastFilterDocumentTitle || rawRoute()!=filterRoute) {
                            lastFilterDocumentTitle=title
                            hideFiltered()
                        }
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
            if (!loading && !failed && !securityBlocked) {
                val url=w.url
                if(url!=null && url!="about:blank" && !SecurityPolicy.internal(url)) {
                    containUnsafeNavigation(w)
                    return
                }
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
        publishRoute(v.url,v.title)
        if(wasLoading && !filtered) currentRoute()?.let { events.routeChanged(it,v.title) }
    }
    private fun failDocument(url: String?) {
        if(closed || failed || awaitingStart || (url!=lastStarted && url!=view?.url)) return
        failed=true
        loading=false
        hideFiltered("Page could not be verified. Return to filtered home or refresh.")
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
            if (lastRoute != null) {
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
        if(filter===ConversationFilter.Damaged) { hideFiltered("Filter configuration is unreadable. Reset app data to recover.");return }
        if(filtered) {
            creationPrefix=if(SecurityPolicy.route(url)==SecurityPolicy.HOME) (filter as? ConversationFilter.Locked)?.words?.firstOrNull() else null
            renameAttempted=null
        }
        hideFiltered()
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
        if (closed || securityBlocked || filter===ConversationFilter.Damaged) return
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
        view?.onResume()
        if(filtered) { hideFiltered();inspectFilter() }
        handler.removeCallbacks(pollTask)
        handler.post(pollTask)
    }
    override fun background() {
        foreground=false
        handler.removeCallbacks(pollTask)
        if(filtered) hideFiltered("Rechecking conversation on return…")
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
        renameConfirmation?.dismiss();renameConfirmation=null
        cover?.let { container.removeView(it) };cover=null;coverText=null;renameButton=null;candidateRename=null
        if(filtered) visibleTitle(null,null)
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

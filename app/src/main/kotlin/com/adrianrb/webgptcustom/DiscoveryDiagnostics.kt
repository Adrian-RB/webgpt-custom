package com.adrianrb.webgptcustom

import android.app.Activity
import android.os.Build
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Only fixed event codes, route categories and numeric counters are accepted. */
class DiscoveryDiagnostics(activity:Activity) {
    enum class Event { START, PAGE_START, PAGE_READY, PAGE_FAILED, INSPECT_FAILED, INSPECT_TIMEOUT, DISCOVERY, ALLOWED, DENIED, AUTH, RETRY, BACKGROUND, RENDERER_LOST, PROBE, PROBE_FAILED, EXPANSION, PROGRESS, RESOURCE_ERROR, HTTP_ERROR, SSL_ERROR, CONSOLE, NAVIGATION, HISTORY, FOREGROUND, FILTER_LOCK, FILTER_COVER, FILTER_REVEAL, ACTION, EXPORT }
    enum class Route { HOME, PROJECT, CHAT, AUTH, OTHER }
    private val started=android.os.SystemClock.elapsedRealtime()
    private val rows=ArrayDeque<JSONObject>()
    private val environment=JSONObject().put("appVersion",activity.packageManager.getPackageInfo(activity.packageName,0).versionName)
        .put("androidSdk",Build.VERSION.SDK_INT)
        .put("androidRelease",Build.VERSION.RELEASE)
        .put("webViewVersion",if(Build.VERSION.SDK_INT>=26) WebView.getCurrentWebViewPackage()?.versionName ?: "unknown" else "unknown")
    private val live=activity.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
    private val previous=mutableMapOf<String,Pair<String,Long>>()
    private var sequence=0L
    @Synchronized fun record(event:Event,route:Route=Route.OTHER,counts:JSONObject?=null) {
        val safe=sanitize(counts)
        val row=JSONObject().put("event",event.name).put("route",route.name).put("counts",safe)
        val signature=row.toString()
        val now=android.os.SystemClock.elapsedRealtime()
        val group=event.name+":"+route.name
        val last=previous[group]
        if(last?.first==signature&&now-last.second<10000L)return
        previous[group]=signature to now
        row.put("sequence",++sequence)
        row.put("elapsedMs",now-started)
        row.put("utcMs",System.currentTimeMillis())
        if(rows.size>=1200)rows.removeFirst()
        rows.addLast(row)
        if(live)android.util.Log.i("WebGPTTrace",row.toString())
    }
    @Synchronized fun snapshot():String = JSONObject().put("schema",2).put("lastSequence",sequence).put("environment",environment)
        .put("events",JSONArray(rows.toList())).toString(2)
    companion object {
        internal fun sanitize(counts:JSONObject?):JSONObject {
        val safe=JSONObject()
        for(key in listOf("anchors","navigationAnchors","projectLinks","namedProjects","matches","sidebarControls","projectControls","authLinks","expanded","main","navigation","ready","error","elements","buttons","forms","inputs","iframes","scripts","modules","styles","navs","asides","headers","dialogs","roleNavigation","roleButton","testIds","ariaLabels","titles","expandedTrue","expandedFalse","sidebarId","sidebarTestId","projectNameNodes","projectRootLinks","projectChatLinks","plainChatLinks","unknownLinks","hiddenMarkers","filterStyle","filterActive","mainVisible","viewportWidth","viewportHeight","bodyWidth","bodyHeight","resourceCount","resourceScripts","resourceCss","resourceFetch","resourceXhr","resourceImages","resourceOther","resourceSlow","resourceZeroTransfer","domReadyMs","loadMs","progress","mainFrame","httpStatus","errorCode","consoleKind","consoleLevel","gesture","reload","filterLocked","step")) {
            val n=counts?.opt(key) as? Number ?: continue
            safe.put(key,n.toInt().coerceIn(0,100000))
        }
            return safe
        }
        fun route(url:String?):Route {
            val uri=runCatching { java.net.URI(url) }.getOrNull()
            if(SecurityPolicy.internal(url)&&(uri?.host.equals("auth.openai.com",true)||
                (uri?.host.equals("chatgpt.com",true)&&uri?.path.orEmpty().startsWith("/auth/"))))return Route.AUTH
            val r=SecurityPolicy.route(url)
            return when {
                r==SecurityPolicy.HOME -> Route.HOME
                ProjectAccess.isProjectRoot(r) -> Route.PROJECT
                ProjectAccess.isConversationRoute(r)||ProjectAccess.projectIdForRoute(r)!=null -> Route.CHAT
                else -> Route.OTHER
            }
        }
        fun writeZip(out:OutputStream,snapshot:String) {
            ZipOutputStream(out).use { zip ->
                fun entry(name:String,text:String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(text.toByteArray(Charsets.UTF_8));zip.closeEntry()
                }
                entry("summary.txt","WebGPT project discovery diagnostics\nPrivacy: fixed event codes, route categories, numeric structural counts and timing/error categories only. Debug builds stream the same sanitized rows under WebGPTTrace. No names, IDs, URLs, raw HTML, credentials or chat contents.\nSee events.json for timestamps and structure counts.\n")
                entry("events.json",snapshot)
            }
        }
    }
}

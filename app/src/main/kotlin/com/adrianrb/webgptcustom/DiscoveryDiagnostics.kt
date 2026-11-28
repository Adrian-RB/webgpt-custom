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
    enum class Event { START, PAGE_START, PAGE_READY, PAGE_FAILED, INSPECT_FAILED, INSPECT_TIMEOUT, DISCOVERY, ALLOWED, DENIED, AUTH, RETRY, BACKGROUND, RENDERER_LOST }
    enum class Route { HOME, PROJECT, CHAT, AUTH, OTHER }
    private val started=android.os.SystemClock.elapsedRealtime()
    private val rows=ArrayDeque<JSONObject>()
    private val environment=JSONObject().put("appVersion",activity.packageManager.getPackageInfo(activity.packageName,0).versionName)
        .put("androidSdk",Build.VERSION.SDK_INT)
        .put("androidRelease",Build.VERSION.RELEASE)
        .put("webViewVersion",if(Build.VERSION.SDK_INT>=26) WebView.getCurrentWebViewPackage()?.versionName ?: "unknown" else "unknown")
    private var previous=""
    fun record(event:Event,route:Route=Route.OTHER,counts:JSONObject?=null) {
        val safe=JSONObject()
        for(key in listOf("anchors","navigationAnchors","projectLinks","namedProjects","matches","sidebarControls","projectControls","authLinks","expanded","main","navigation","ready","error")) {
            val n=counts?.opt(key) as? Number ?: continue
            safe.put(key,n.toInt().coerceIn(0,100000))
        }
        val row=JSONObject().put("event",event.name).put("route",route.name).put("counts",safe)
        val signature=row.toString()
        if(signature==previous)return
        previous=signature
        row.put("elapsedMs",android.os.SystemClock.elapsedRealtime()-started)
        row.put("utcMs",System.currentTimeMillis())
        if(rows.size>=400)rows.removeFirst()
        rows.addLast(row)
    }
    fun snapshot():String = JSONObject().put("schema",1).put("environment",environment)
        .put("events",JSONArray(rows.toList())).toString(2)
    companion object {
        fun route(url:String?):Route {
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
                entry("summary.txt","WebGPT project discovery diagnostics\nPrivacy: fixed event codes, route categories and numeric selector counts only. No names, IDs, URLs, raw HTML, credentials or chat contents.\nSee events.json for timestamps and structure counts.\n")
                entry("events.json",snapshot)
            }
        }
    }
}

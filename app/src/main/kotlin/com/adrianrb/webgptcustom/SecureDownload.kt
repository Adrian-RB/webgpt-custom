package com.adrianrb.webgptcustom

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.net.URI
import javax.net.ssl.HttpsURLConnection

data class DownloadSpec(val url: String,val name: String,val mime: String?)

object SecureDownload {
    const val MAX_REDIRECTS = 5
    // Validate every hop before opening a connection. Never forward auth/cookies.
    fun redirect(current: String,location: String?): String? = try {
        if(location.isNullOrBlank()) null else URI(current).resolve(location).toString()
            .takeIf { SecurityPolicy.download(it) }
    } catch (_: Exception) { null }
    fun start(context: Context,spec: DownloadSpec,destination: Uri) {
        val app=context.applicationContext
        Thread {
            var opened=false
            val ok=runCatching {
                var url=spec.url
                var hops=0
                while(true) {
                    require(SecurityPolicy.download(url))
                    val c=URI(url).toURL().openConnection() as HttpsURLConnection
                    try {
                        c.instanceFollowRedirects=false
                        c.connectTimeout=15000
                        c.readTimeout=30000
                        c.useCaches=false
                        c.requestMethod="GET"
                        c.setRequestProperty("Accept-Encoding","identity")
                        when(val status=c.responseCode) {
                            301,302,303,307,308 -> {
                                require(hops++<MAX_REDIRECTS)
                                url=redirect(url,c.getHeaderField("Location")) ?: error("Unsafe redirect")
                            }
                            200 -> {
                                val length=c.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
                                c.inputStream.use { input ->
                                    val out=app.contentResolver.openOutputStream(destination,"wt") ?: error("Destination unavailable")
                                    opened=true
                                    out.use { stream ->
                                        val count=input.copyTo(stream)
                                        if(length>=0 && count!=length) error("Incomplete download")
                                    }
                                }
                                break
                            }
                            else -> error("Download status "+status)
                        }
                    } finally { c.disconnect() }
                }
            }.isSuccess
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(app,if(ok) "Download saved" else if(opened) "Download failed; selected file may be incomplete" else "Download failed",
                    Toast.LENGTH_LONG).show()
            }
        }.apply { name="webgpt-download"; start() }
    }
}

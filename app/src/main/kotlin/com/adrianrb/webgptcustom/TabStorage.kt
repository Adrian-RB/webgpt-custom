package com.adrianrb.webgptcustom

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

interface StateStore {
    fun read(): BrowserState
    fun write(state: BrowserState): Boolean
}

class TabStorage(context: Context,private val filtered: Boolean=false) : StateStore {
    private val directory = context.noBackupFilesDir
    private val base = File(directory,if(filtered) "project-filtered-tabs-v2.json" else "tabs-v1.json")
    private val file = AtomicFile(base)
    private val recovery = AtomicFile(File(directory,if(filtered) "project-filtered-tabs-v2-last-good.json" else "tabs-v1-last-good.json"))
    private var writeBlocked = false
    private var quarantinedDigest: ByteArray? = null
    var recoveryNotice = false
        private set
    private fun primaryMayExist(): Boolean =
        // A .new file alone is an uncommitted first write, not a lost primary.
        base.exists() || File(base.path+".bak").exists()
    private fun quarantine(raw: ByteArray): Boolean {
        val digest=MessageDigest.getInstance("SHA-256").digest(raw)
        if(quarantinedDigest?.contentEquals(digest)==true) return true
        val copy=AtomicFile(File(directory,base.name+"-corrupt-"+java.util.UUID.randomUUID()+".json"))
        if(!writeBytes(copy,raw)) return false
        quarantinedDigest=digest
        recoveryNotice=true
        return true
    }
    override fun read(): BrowserState = readRaw().let { if(filtered) scrub(it) else it }
    private fun scrub(state: BrowserState)=state.copy(tabs=state.tabs.map { it.copy(title="ChatGPT",customTitle=null) })
    private fun readRaw(): BrowserState {
        val raw = try { file.readFully() } catch (_: java.io.FileNotFoundException) {
            if(primaryMayExist()) { recoveryNotice=true; writeBlocked=true }
            null
        } catch (_: Exception) { recoveryNotice = true; writeBlocked = true; null }
        if (raw != null) {
            try { return decode(JSONObject(String(raw,Charsets.UTF_8))) } catch (_: Exception) {
                recoveryNotice = true
                // Never replace unreadable metadata until a private copy is durable.
                if (!quarantine(raw)) writeBlocked = true
            }
        }
        return try {
            val restored = decode(JSONObject(String(recovery.readFully(),Charsets.UTF_8)))
            recoveryNotice = true
            restored
        } catch (_: Exception) { BrowserState.fresh() }
    }
    override fun write(state: BrowserState): Boolean {
        if (writeBlocked) return false
        val bytes = try { encode(if(filtered) scrub(state) else state).toString().toByteArray(Charsets.UTF_8) }
        catch (_: Exception) { return false }
        // Keep a separate last-known-good copy before replacing the primary.
        val previous = try { file.readFully() } catch (_: java.io.FileNotFoundException) {
            if(primaryMayExist()) return false
            null
        } catch (_: Exception) { return false }
        if(previous!=null) {
            if(previous.contentEquals(bytes)) return true // already durable; avoid redundant fsyncs
            if(runCatching { decode(JSONObject(String(previous,Charsets.UTF_8))) }.isSuccess) {
                if(!writeBytes(recovery,previous)) return false
            } else if(!quarantine(previous)) {
                return false
            }
        }
        return writeBytes(file,bytes)
    }
    private fun writeBytes(target: AtomicFile,bytes: ByteArray): Boolean {
        val stream = try { target.startWrite() } catch (_: Exception) { return false }
        try {
            stream.write(bytes)
            stream.fd.sync()
            target.finishWrite(stream)
        } catch (_: Exception) {
            target.failWrite(stream)
            return false
        }
        // AtomicFile.finishWrite can log an I/O failure instead of throwing.
        return try { target.readFully().contentEquals(bytes) } catch (_: Exception) { false }
    }
    companion object {
        fun encode(state: BrowserState): JSONObject {
            val tabs = JSONArray()
            state.tabs.forEach { tab ->
                val positions = JSONObject()
                tab.positions.forEach { (route,p) ->
                    positions.put(route, JSONObject().put("anchor",p.anchor ?: JSONObject.NULL)
                        .put("offset",p.offset).put("x",p.x).put("y",p.y)
                        .put("fraction",p.fraction).put("at",p.savedAt))
                }
                tabs.put(JSONObject().put("id",tab.id).put("title",tab.title)
                    .put("customTitle",tab.customTitle ?: JSONObject.NULL)
                    .put("history",JSONArray(tab.history)).put("cursor",tab.cursor)
                    .put("positions",positions))
            }
            return JSONObject().put("version",1).put("active",state.activeId).put("tabs",tabs)
        }
        fun decode(json: JSONObject): BrowserState {
            require(json.getInt("version") == 1)
            val a = json.getJSONArray("tabs")
            val tabs = (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                val id = o.getString("id")
                require(id.matches(Regex("[A-Za-z0-9-]{1,80}")))
                val h = o.getJSONArray("history")
                require(h.length() in 1..100)
                val history = (0 until h.length()).map { j ->
                    h.getString(j).also { require(SecurityPolicy.route(it) == it) }
                }
                val cursor = o.getInt("cursor")
                require(cursor in history.indices)
                val p = o.optJSONObject("positions") ?: JSONObject()
                val positions = p.keys().asSequence().take(64).mapNotNull { route ->
                    if (SecurityPolicy.route(route) != route) return@mapNotNull null
                    val value = p.optJSONObject(route) ?: return@mapNotNull null
                    val position = PositionManager.parsePosition(value) ?: return@mapNotNull null
                    route to position
                }.toMap()
                TabState(id,o.optString("title","ChatGPT").take(120),
                    if (o.isNull("customTitle")) null else o.optString("customTitle").take(120),
                    history,cursor,positions)
            }
            require(tabs.isNotEmpty() && tabs.map { it.id }.distinct().size == tabs.size)
            val active = json.getString("active")
            require(tabs.any { it.id == active })
            return BrowserState(tabs,active)
        }
    }
}

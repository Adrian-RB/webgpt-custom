package com.adrianrb.webgptcustom

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

interface StateStore {
    fun read(): BrowserState
    fun write(state: BrowserState): Boolean
}

class TabStorage(context: Context) : StateStore {
    private val file = AtomicFile(File(context.noBackupFilesDir, "tabs-v1.json"))
    var recoveryNotice = false
        private set
    override fun read(): BrowserState {
        return try {
            decode(JSONObject(String(file.readFully(), Charsets.UTF_8)))
        } catch (_: java.io.FileNotFoundException) {
            BrowserState.fresh()
        } catch (_: Exception) {
            recoveryNotice = true
            BrowserState.fresh()
        }
    }
    override fun write(state: BrowserState): Boolean {
        val stream = try { file.startWrite() } catch (_: Exception) { return false }
        val bytes = try { encode(state).toString().toByteArray(Charsets.UTF_8) }
        catch (_: Exception) { file.failWrite(stream); return false }
        try {
            stream.write(bytes)
            stream.fd.sync()
            file.finishWrite(stream)
        } catch (_: Exception) {
            file.failWrite(stream)
            return false
        }
        // AtomicFile.finishWrite can log an I/O failure instead of throwing.
        return try { file.readFully().contentEquals(bytes) } catch (_: Exception) { false }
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

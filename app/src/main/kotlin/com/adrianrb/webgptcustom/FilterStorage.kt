package com.adrianrb.webgptcustom

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** The existence of this separate directory is a durable fail-closed marker. */
class FilterStorage(context: Context) {
    private val dir=File(context.noBackupFilesDir,"conversation-filter-v1")
    private val file=AtomicFile(File(dir,"policy.json"))
    private val marker=File(context.noBackupFilesDir,"conversation-filter-locked-v1")
    fun read(): ConversationFilter {
        if(!dir.exists()) return if(marker.exists()) ConversationFilter.Damaged else ConversationFilter.Open
        return try {
            decode(String(file.readFully(),Charsets.UTF_8))
        } catch (_: Exception) { ConversationFilter.Damaged }
    }
    fun lock(policy: ConversationFilter.Locked): ConversationFilter {
        val existing=read()
        if(existing!==ConversationFilter.Open) return existing
        if(ConversationFilter.validate(policy.words)!=policy) return ConversationFilter.Open
        if(!dir.mkdir()) return read()
        var stream: java.io.FileOutputStream?=null
        try {
            val bytes=encode(policy).toByteArray(Charsets.UTF_8)
            val out=file.startWrite()
            stream=out
            out.write(bytes)
            out.fd.sync()
            file.finishWrite(out)
            stream=null
            val result=read()
            if(result==policy) {
                runCatching { marker.outputStream().use { it.write(1);it.fd.sync() } }
                return result
            }
        } catch (_: Exception) {
            stream?.let { runCatching { file.failWrite(it) } }
        }
        // Once a valid policy exists, never erase it. A partially committed lock
        // is not allowed to silently reopen an unrestricted workspace.
        val result=read()
        return if(result is ConversationFilter.Locked) result else ConversationFilter.Damaged
    }
    companion object {
        fun encode(policy: ConversationFilter.Locked): String = JSONObject().put("version",1).put("locked",true)
            .put("words",JSONArray(policy.words)).toString()
        fun decode(raw: String): ConversationFilter {
            return try {
                val json=JSONObject(raw)
                require(json.getInt("version")==1 && json.getBoolean("locked"))
                val a=json.getJSONArray("words")
                require(a.length() in 1..64)
                val words=(0 until a.length()).map { a.get(it) as String }
                val valid=ConversationFilter.validate(words)
                require(valid!=null && valid.words==words)
                valid
            } catch(_:Exception) { ConversationFilter.Damaged }
        }
    }
}

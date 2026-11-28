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
    fun read(): ConversationFilter {
        if(!dir.exists()) return ConversationFilter.Open
        return try {
            val json=JSONObject(String(file.readFully(),Charsets.UTF_8))
            require(json.getInt("version")==1 && json.getBoolean("locked"))
            val a=json.getJSONArray("words")
            val raw=(0 until a.length()).map { a.getString(it) }
            val valid=ConversationFilter.validate(raw)
            require(valid!=null && valid.words==raw)
            valid
        } catch (_: Exception) { ConversationFilter.Damaged }
    }
    fun lock(policy: ConversationFilter.Locked): ConversationFilter {
        val existing=read()
        if(existing!==ConversationFilter.Open) return existing
        if(ConversationFilter.validate(policy.words)!=policy) return ConversationFilter.Open
        if(!dir.mkdir()) return read()
        var stream: java.io.FileOutputStream?=null
        try {
            val bytes=JSONObject().put("version",1).put("locked",true)
                .put("words",JSONArray(policy.words)).toString().toByteArray(Charsets.UTF_8)
            val out=file.startWrite()
            stream=out
            out.write(bytes)
            out.fd.sync()
            file.finishWrite(out)
            stream=null
            val result=read()
            if(result==policy) return result
        } catch (_: Exception) {
            stream?.let { runCatching { file.failWrite(it) } }
        }
        // Once a valid policy exists, never erase it. A partially committed lock
        // is not allowed to silently reopen an unrestricted workspace.
        val result=read()
        return if(result is ConversationFilter.Locked) result else ConversationFilter.Damaged
    }
}

package com.adrianrb.webgptcustom

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Versioned, permanent project-name policy with fail-closed migration from the old chat-title lock. */
class FilterStorage(context:Context) {
    private val directory=File(context.noBackupFilesDir,"project-filter-v2")
    private val file=AtomicFile(File(directory,"policy.json"))
    private val marker=File(context.noBackupFilesDir,"project-filter-locked-v2")
    private val legacyDirectory=File(context.noBackupFilesDir,"conversation-filter-v1")
    private val legacyFile=AtomicFile(File(legacyDirectory,"policy.json"))
    private val legacyMarker=File(context.noBackupFilesDir,"conversation-filter-locked-v1")
    var migratedFromConversationFilter=false
        private set

    fun read():ProjectFilter {
        if(directory.exists()||marker.exists()){
            if(!directory.exists())return ProjectFilter.Damaged
            return try { decode(String(file.readFully(),Charsets.UTF_8)) }
            catch(_:Exception){ ProjectFilter.Damaged }
        }
        if(legacyDirectory.exists()||legacyMarker.exists())return migrateLegacy()
        return ProjectFilter.Open
    }

    private fun migrateLegacy():ProjectFilter {
        if(!legacyDirectory.exists())return ProjectFilter.Damaged
        val old=try { decodeLegacy(String(legacyFile.readFully(),Charsets.UTF_8)) }
            catch(_:Exception){ ProjectFilter.Damaged }
        if(old !is ProjectFilter.Locked)return ProjectFilter.Damaged
        val result=writePolicy(old)
        if(result is ProjectFilter.Locked)migratedFromConversationFilter=true
        return if(result===ProjectFilter.Open) ProjectFilter.Damaged else result
    }

    fun lock(policy:ProjectFilter.Locked):ProjectFilter {
        val existing=read()
        if(existing!==ProjectFilter.Open)return existing
        if(ProjectFilter.validate(policy.words)!=policy)return ProjectFilter.Open
        return writePolicy(policy)
    }

    private fun writePolicy(policy:ProjectFilter.Locked):ProjectFilter {
        if(!directory.exists()&&!directory.mkdir())return ProjectFilter.Open
        var stream:java.io.FileOutputStream?=null
        try{
            val out=file.startWrite()
            stream=out
            out.write(encode(policy).toByteArray(Charsets.UTF_8))
            out.fd.sync()
            file.finishWrite(out)
            stream=null
            val result=decode(String(file.readFully(),Charsets.UTF_8))
            if(result!=policy)return ProjectFilter.Damaged
            runCatching { marker.outputStream().use { it.write(1);it.fd.sync() } }
            return result
        }catch(_:Exception){
            stream?.let { runCatching { file.failWrite(it) } }
            return ProjectFilter.Damaged
        }
    }

    companion object {
        fun encode(policy:ProjectFilter.Locked):String =
            JSONObject().put("version",2).put("mode","project-name-prefix").put("locked",true)
                .put("words",JSONArray(policy.words)).toString()

        fun decode(raw:String):ProjectFilter {
            return try{
                val json=JSONObject(raw)
                require(json.opt("version")==2)
                require(json.opt("mode")=="project-name-prefix"&&json.opt("locked")==true)
                val array=json.getJSONArray("words")
                require(array.length() in 1..64)
                val words=(0 until array.length()).map { array.get(it) as String }
                val valid=ProjectFilter.validate(words)
                require(valid!=null&&valid.words==words)
                valid
            }catch(_:Exception){ ProjectFilter.Damaged }
        }

        /** Decode the old immutable word list only; its old conversation meaning is discarded. */
        fun decodeLegacy(raw:String):ProjectFilter {
            return try{
                val json=JSONObject(raw)
                require(json.opt("version")==1&&json.opt("locked")==true)
                val array=json.getJSONArray("words")
                require(array.length() in 1..64)
                val words=(0 until array.length()).map { array.get(it) as String }
                val valid=ProjectFilter.validate(words)
                require(valid!=null&&valid.words==words)
                valid
            }catch(_:Exception){ ProjectFilter.Damaged }
        }
    }
}

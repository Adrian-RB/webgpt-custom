package com.adrianrb.webgptcustom

import org.json.JSONObject
import java.net.URI

data class ProjectRef(val id:String,val name:String,val route:String)

object ProjectAccess {
    private val idPattern=Regex("g-p-[A-Za-z0-9_-]{1,200}")
    private val rootPattern=Regex("^/g/(g-p-[A-Za-z0-9_-]{1,200})/project$")
    private val chatPattern=Regex("^/g/(g-p-[A-Za-z0-9_-]{1,200})/c/([A-Za-z0-9_-]{1,200})$")

    fun projectIdForRoute(route:String?):String? {
        val path=try { URI(route ?: return null).rawPath.orEmpty() } catch (_:Exception) { return null }
        return rootPattern.matchEntire(path)?.groupValues?.get(1)
            ?: chatPattern.matchEntire(path)?.groupValues?.get(1)
    }
    fun isConversationRoute(route:String?):Boolean {
        val path=try { URI(route ?: return false).rawPath.orEmpty() } catch (_:Exception) { return false }
        return Regex("^/c/[A-Za-z0-9_-]{1,200}$").matches(path)
    }
    fun isProjectRoot(route:String?):Boolean {
        val path=try { URI(route ?: return false).rawPath.orEmpty() } catch (_:Exception) { return false }
        return rootPattern.matches(path)
    }
    fun projectRoute(id:String):String? =
        id.takeIf { idPattern.matches(it) }?.let { "https://chatgpt.com/g/$it/project" }

    fun projectsFrom(json:JSONObject?,policy:ProjectFilter.Locked):List<ProjectRef> {
        val array=json?.optJSONArray("projects") ?: return emptyList()
        val byId=linkedMapOf<String,ProjectRef>()
        val conflicts=mutableSetOf<String>()
        for(i in 0 until array.length()) {
            val item=array.optJSONObject(i) ?: continue
            val id=item.optString("id")
            val name=item.optString("name").trim()
            val route=item.optString("route")
            if(!idPattern.matches(id) || name.isEmpty() || name.length>120 ||
                name.any { it.isISOControl() } || !policy.matchesProject(name) ||
                route!=projectRoute(id) || SecurityPolicy.route(route)!=route) continue
            val ref=ProjectRef(id,name,route)
            val previous=byId[id]
            if(previous!=null && ProjectFilter.normalize(previous.name)!=ProjectFilter.normalize(name)) {
                byId.remove(id);conflicts.add(id)
            } else if(id !in conflicts) byId[id]=ref
        }
        return byId.values.sortedBy { ProjectFilter.normalize(it.name) }
    }
}

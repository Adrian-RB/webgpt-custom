package com.adrianrb.webgptcustom

import android.content.Intent

enum class WorkState { IDLE, ACTIVE, UNKNOWN }
data class PageSnapshot(val route: String, val position: Position?, val work: WorkState)
enum class PositionTarget { TOP, SAVED, BOTTOM }
enum class RestoreOutcome { EXACT, APPROXIMATE, UNAVAILABLE }

/** Activity results are valid only for the initiating document and request. */
data class DocumentRequest(val code: Int,val route: String,val epoch: Long) {
    fun matches(code: Int,route: String?,epoch: Long): Boolean =
        this.code==code && this.route==route && this.epoch==epoch
}

interface BrowserEngine {
    interface Events {
        fun routeChanged(route: String, title: String?)
        fun navigationFailed() {}
        fun restrictedRoute(route: String) {}
        fun rendererLost()
        fun notice(message: String)
    }
    fun prepareNewChat(prefix: String) {}
    fun navigate(url: String)
    fun reload()
    fun currentRoute(): String?
    // Last verified committed route, not the provisional request URL.
    fun checkpointRoute(): String? = currentRoute()
    fun capture(callback: (PageSnapshot?) -> Unit)
    fun restore(route: String, target: PositionTarget, position: Position?, callback: (RestoreOutcome) -> Unit)
    fun cancelRestore()
    fun foreground()
    fun background()
    fun activityResult(code: Int, result: Int, data: Intent?): Boolean
    fun permissionResult(code: Int, grants: IntArray): Boolean
    fun close()
}

/** Reject an entire malformed picker result instead of uploading a partial subset. */
fun <T: Any> validateSelection(items: List<T?>,multiple: Boolean,allowed: (T)->Boolean): List<T>? {
    if(items.isEmpty() || (!multiple && items.size!=1)) return null
    val result=items.filterNotNull()
    return result.takeIf { it.size==items.size && it.all(allowed) }
}

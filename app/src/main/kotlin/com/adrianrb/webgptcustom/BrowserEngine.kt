package com.adrianrb.webgptcustom

import android.content.Intent

enum class WorkState { IDLE, ACTIVE, UNKNOWN }
data class PageSnapshot(val route: String, val position: Position?, val work: WorkState)
enum class PositionTarget { TOP, SAVED, BOTTOM }

interface BrowserEngine {
    interface Events {
        fun routeChanged(route: String, title: String?)
        fun rendererLost()
        fun notice(message: String)
    }
    fun navigate(url: String)
    fun reload()
    fun currentRoute(): String?
    fun capture(callback: (PageSnapshot?) -> Unit)
    fun restore(route: String, target: PositionTarget, position: Position?, callback: (Boolean) -> Unit)
    fun cancelRestore()
    fun foreground()
    fun background()
    fun activityResult(code: Int, result: Int, data: Intent?): Boolean
    fun permissionResult(code: Int, grants: IntArray): Boolean
    fun close()
}

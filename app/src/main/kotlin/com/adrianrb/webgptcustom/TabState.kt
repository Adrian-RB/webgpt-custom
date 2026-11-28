package com.adrianrb.webgptcustom

import java.util.UUID

data class Position(
    val anchor: String?, val offset: Double, val x: Double, val y: Double,
    val fraction: Double, val savedAt: Long
)

data class TabState(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "ChatGPT", val customTitle: String? = null,
    val history: List<String> = listOf(SecurityPolicy.HOME), val cursor: Int = 0,
    val positions: Map<String, Position> = emptyMap()
) {
    val route: String get() = history[cursor]
    val label: String get() = customTitle ?: title
    fun visit(url: String, title: String? = null): TabState {
        val safe = SecurityPolicy.route(url) ?: return this
        val updatedTitle = title?.take(120)?.takeIf { it.isNotBlank() } ?: if (safe != route) "ChatGPT" else this.title
        if (safe == route) return copy(title = updatedTitle)
        val h = (history.take(cursor + 1) + safe).takeLast(100)
        return copy(title = updatedTitle, history = h, cursor = h.lastIndex)
    }
    // A redirect into an adjacent history entry must not create duplicate steps.
    fun redirectAtCursor(url: String,title: String?): TabState {
        val safe=SecurityPolicy.route(url) ?: return this
        val h=history.toMutableList()
        h[cursor]=safe
        var i=cursor
        if(i>0 && h[i-1]==safe) { h.removeAt(i); i-- }
        if(i<h.lastIndex && h[i+1]==safe) h.removeAt(i+1)
        return copy(history=h,cursor=i,title="ChatGPT").visit(safe,title)
    }
    fun withoutRoute(route: String): TabState {
        if(route !in history && route !in positions)return this
        val remaining=history.filterNot { it==route }.ifEmpty { listOf(SecurityPolicy.HOME) }
        val index=if(this.route==route) (history.take(cursor).count { it!=route }-1).coerceIn(0,remaining.lastIndex)
            else history.take(cursor).count { it!=route }.coerceIn(0,remaining.lastIndex)
        return copy(history=remaining,cursor=index,title="ChatGPT",customTitle=null,positions=positions-route)
    }
    fun move(delta: Int): TabState {
        val target = cursor + delta
        return if (target in history.indices) copy(cursor = target, title = "ChatGPT") else this
    }
    fun savePosition(url: String, p: Position): TabState {
        if (url != route) return this
        val updated = (positions - url) + (url to p)
        return copy(positions = updated.entries.sortedByDescending { it.value.savedAt }
            .take(64).associate { it.key to it.value })
    }
}

data class BrowserState(val tabs: List<TabState>, val activeId: String) {
    val active: TabState get() = tabs.first { it.id == activeId }
    fun replace(tab: TabState) = copy(tabs = tabs.map { if (it.id == tab.id) tab else it })
    fun select(id: String) = if (tabs.any { it.id == id }) copy(activeId = id) else this
    fun add(tab: TabState = TabState()) = copy(tabs = tabs + tab, activeId = tab.id)
    fun close(id: String): BrowserState {
        val i = tabs.indexOfFirst { it.id == id }
        if (i < 0) return this
        val remaining = tabs.filterNot { it.id == id }
        if (remaining.isEmpty()) return fresh()
        return copy(tabs = remaining, activeId = if (id == activeId)
            remaining[minOf(i, remaining.lastIndex)].id else activeId)
    }
    fun reorder(from: String, to: String): BrowserState {
        val a = tabs.indexOfFirst { it.id == from }
        val b = tabs.indexOfFirst { it.id == to }
        if (a < 0 || b < 0 || a == b) return this
        return copy(tabs = tabs.toMutableList().apply { add(b, removeAt(a)) })
    }
    companion object {
        fun fresh(): BrowserState = TabState().let { BrowserState(listOf(it), it.id) }
    }
}

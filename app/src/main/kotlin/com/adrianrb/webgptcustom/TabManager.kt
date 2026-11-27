package com.adrianrb.webgptcustom

/**
 * All operations run on the UI thread. No browser engine objects are stored in tab records.
 * The factory attaches a single view; close must synchronously detach and destroy it.
 */
class TabManager(
    private val store: StateStore,
    private val factory: (BrowserEngine.Events) -> BrowserEngine,
    private val ui: Ui
) {
    interface Ui {
        fun changed(state: BrowserState, busy: Boolean, available: Boolean)
        fun notice(message: String)
        fun confirmLoss(proceed: () -> Unit, cancel: () -> Unit)
        fun finish()
    }
    var state = store.read()
        private set
    private var engine: BrowserEngine? = null
    private var generation = 0L
    private var operation = 0L
    private var busy = false
    private var foreground = true
    private var disposed = false
    private var persistenceWarning = false

    private fun notifyUi() = ui.changed(state,busy,engine!=null)
    private fun save(next: BrowserState, required: Boolean = true): Boolean {
        if (!store.write(next)) {
            if (!required) state = next // actual navigated page still owns this in-memory state
            if (!persistenceWarning || required) ui.notice("Could not save tab state")
            persistenceWarning = true
            notifyUi()
            return false
        }
        persistenceWarning = false
        state = next
        notifyUi()
        return true
    }
    fun start() {
        if (disposed || engine!=null) return
        if (!save(state)) { notifyUi(); return }
        createEngine()
    }
    private fun createEngine() {
        check(engine==null)
        val gen = ++generation
        val id = state.activeId
        val adapter = try {
            factory(object : BrowserEngine.Events {
                override fun routeChanged(route: String, title: String?) {
                    if (disposed || gen!=generation || id!=state.activeId) return
                    val before = state.active
                    val after = before.visit(route,title)
                    if (after!=before) save(state.replace(after),false)
                    if (after.route!=before.route) {
                        engine?.cancelRestore()
                        restoreSaved(false)
                    }
                }
                override fun rendererLost() {
                    if (disposed || gen!=generation) return
                    engine = null // adapter already destroyed its view
                    generation++; operation++; busy = false
                    notifyUi()
                    ui.notice("Browser renderer stopped. Refresh to reopen.")
                }
                override fun notice(message: String) {
                    if (!disposed && gen==generation) ui.notice(message)
                }
            })
        } catch (_: Exception) {
            ui.notice("Browser could not start. Refresh to retry.")
            notifyUi()
            return
        }
        engine = adapter
        adapter.navigate(state.active.route)
        if (!foreground) adapter.background()
        restoreSaved(false)
        notifyUi()
    }
    private fun destroyEngine() {
        generation++; operation++
        val old = engine
        engine = null
        old?.close()
    }
    private fun restoreSaved(notify: Boolean) {
        val tab = state.active
        val position = tab.positions[tab.route] ?: run {
            if (notify) ui.notice("No saved position for this conversation")
            return
        }
        engine?.restore(tab.route,PositionTarget.SAVED,position) {
            if (!it) ui.notice("Saved position could not be restored")
        }
    }
    fun position(target: PositionTarget) {
        if (busy || disposed) return
        if (target==PositionTarget.SAVED) restoreSaved(true)
        else engine?.restore(state.active.route,target,null) {
            if (!it) ui.notice("Conversation position unavailable")
        }
    }
    /**
     * A capture is tied to an operation, tab and engine instance. No stale callback
     * can cross the destruction boundary. A failed disk write prevents destructive switching.
     */
    private fun checkpoint(warn: Boolean, action: () -> Unit) {
        if (busy || disposed) return
        val e = engine
        val id = state.activeId
        val token = ++operation
        busy = true
        notifyUi()
        fun valid() = !disposed && token==operation && engine===e && state.activeId==id
        fun done() {
            if (!valid()) return
            busy = false
            notifyUi()
            action()
        }
        fun captured(snapshot: PageSnapshot?) {
            if (!valid()) return
            val tab = state.active
            val p = snapshot?.position
            val correct = snapshot!=null && snapshot.route==tab.route && e?.currentRoute()==tab.route
            val next = if (correct && p!=null) state.replace(tab.savePosition(tab.route,p)) else state
            if (!save(next)) {
                busy = false
                notifyUi()
                return
            }
            if (!correct || p==null) {
                if (e!=null) ui.notice(if (tab.positions.containsKey(tab.route))
                    "Using previous saved position" else "Current position unavailable")
            }
            if (warn && snapshot?.mayLoseWork==true) {
                ui.confirmLoss({
                    if (valid()) {
                        // Recapture after the dialog, without repeatedly prompting.
                        busy = false
                        checkpoint(false,action)
                    }
                },{
                    if (valid()) { busy = false; notifyUi() }
                })
            } else done()
        }
        if (e==null) captured(null) else e.capture(::captured)
    }
    private fun switchTo(next: BrowserState) {
        // Persist the selected tab before destroying the old view. Failure leaves it live.
        if (!save(next)) return
        destroyEngine()
        createEngine()
    }
    fun select(id: String) {
        if (id==state.activeId || state.tabs.none { it.id==id }) return
        checkpoint(true) { switchTo(state.select(id)) }
    }
    fun add(url: String = SecurityPolicy.HOME) {
        val route = SecurityPolicy.route(url) ?: return
        checkpoint(true) { switchTo(state.add(TabState(history=listOf(route)))) }
    }
    fun closeTab(id: String) {
        if (busy || disposed || state.tabs.none { it.id==id }) return
        if (id!=state.activeId) { save(state.close(id)); return }
        checkpoint(true) { switchTo(state.close(id)) }
    }
    fun rename(id: String, title: String?) {
        if (busy || disposed) return
        val tab = state.tabs.firstOrNull { it.id==id } ?: return
        save(state.replace(tab.copy(customTitle=title?.trim()?.take(120)?.takeIf { it.isNotBlank() })))
    }
    fun reorder(from: String,to: String) {
        if (!busy && !disposed) save(state.reorder(from,to))
    }
    fun go(delta: Int) {
        if (state.active.cursor+delta !in state.active.history.indices) return
        checkpoint(true) {
            val tab = state.active.move(delta)
            if (save(state.replace(tab))) {
                engine?.navigate(tab.route)
                restoreSaved(false)
            }
        }
    }
    fun home() {
        checkpoint(true) {
            if (save(state.replace(state.active.visit(SecurityPolicy.HOME)))) {
                engine?.navigate(SecurityPolicy.HOME)
                restoreSaved(false)
            }
        }
    }
    fun refresh() {
        if (busy || disposed) return
        if (engine==null) { start(); return }
        checkpoint(true) {
            engine?.reload()
            restoreSaved(false)
        }
    }
    fun backOrExit() {
        if (busy || disposed) return
        if (state.active.cursor>0) go(-1)
        else checkpoint(true) { dispose(); ui.finish() }
    }
    fun onBackground() {
        foreground = false
        val e = engine ?: return
        if (busy) { e.background(); return }
        val id = state.activeId
        val token = ++operation
        e.capture { snapshot ->
            if (disposed || token!=operation || e!==engine || id!=state.activeId) return@capture
            val tab = state.active
            val p = snapshot?.position
            val correct = snapshot!=null && snapshot.route==tab.route && e.currentRoute()==tab.route
            if (correct && p!=null) save(state.replace(tab.savePosition(tab.route,p)),false)
            else {
                save(state,false)
                ui.notice("Current position unavailable; previous checkpoint retained")
            }
            if (!foreground) e.background()
        }
    }
    fun onForeground() {
        foreground = true
        engine?.foreground()
    }
    fun activityResult(code: Int,result: Int,data: android.content.Intent?) =
        engine?.activityResult(code,result,data) == true
    fun permissionResult(code: Int,grants: IntArray) = engine?.permissionResult(code,grants) == true
    fun dispose() {
        if (disposed) return
        disposed = true
        destroyEngine()
    }
}

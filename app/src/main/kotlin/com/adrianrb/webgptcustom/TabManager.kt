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
        fun dismissConfirmation() {}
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
    private var backgroundPending = false
    private val incoming = ArrayDeque<String>()
    private var draining = false
    private var confirming = false
    private var backgroundEpoch = 0L
    private var restoreRequest = 0L
    private val revokedRoutes=mutableSetOf<String>()
    private data class PendingNavigation(val requested: TabState, val original: TabState)
    private var pendingNavigation: PendingNavigation? = null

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
                    if (disposed || gen!=generation || id!=state.activeId ||
                        (engine!=null && engine?.currentRoute()!=route)) return
                    revokedRoutes.remove(route) // a new adapter verification may re-admit a renamed chat
                    val before = state.active
                    val after = reconcileRoute(before,route,title)
                    if (after!=before) save(state.replace(after),false)
                    if (after.route!=before.route && !busy) {
                        engine?.cancelRestore()
                        restoreSaved(false)
                    }
                }
                override fun restrictedRoute(route: String) {
                    if(disposed || gen!=generation || id!=state.activeId) return
                    revokedRoutes.add(route)
                    pendingNavigation=null
                    restoreRequest++
                    backgroundEpoch++
                    // Capture callbacks cannot repopulate a revoked route.
                    val interrupted=confirming
                    if(interrupted) { ui.dismissConfirmation();confirming=false;busy=false;operation++ }
                    val next=state.copy(tabs=state.tabs.map { it.withoutRoute(route) })
                    save(next,false)
                    if(interrupted) idle()
                }
                override fun navigationFailed() {
                    if (disposed || gen!=generation || id!=state.activeId) return
                    pendingNavigation = null
                    notifyUi()
                }
                override fun rendererLost() {
                    if (disposed || gen!=generation) return
                    engine = null // adapter already destroyed its view
                    generation++; operation++; backgroundEpoch++; busy = false; confirming = false
                    pendingNavigation = null
                    backgroundPending = false
                    ui.dismissConfirmation()
                    notifyUi()
                    ui.notice("Browser view closed. Refresh to reopen.")
                    drainIncoming()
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
        generation++; operation++; backgroundEpoch++
        pendingNavigation = null
        confirming = false
        val old = engine
        old?.close()
        engine = null
    }
    // Native navigation is speculative until the adapter reports a committed safe route.
    private fun reconcileRoute(tab: TabState,route: String,title: String?): TabState {
        val safe = SecurityPolicy.route(route) ?: return tab
        val pending = pendingNavigation
        if (pending != null && pending.original.id==tab.id) {
            pendingNavigation = null
            // Keep live metadata (rename, saved positions) when navigation commits.
            val requested = tab.copy(history=pending.requested.history,
                cursor=pending.requested.cursor,title=pending.requested.title)
            if (safe==requested.route) return requested.visit(safe,title)
            // A redirect commits at the requested history slot, not a second phantom entry.
            return requested.redirectAtCursor(safe,title)
        }
        return tab.visit(safe,title)
    }
    private fun restoreOn(e: BrowserEngine, route: String, target: PositionTarget, position: Position?) {
        val gen=generation
        val id=state.activeId
        val request=++restoreRequest
        e.restore(route,target,position) { result ->
            if (!disposed && gen==generation && engine===e && state.activeId==id && request==restoreRequest &&
                (e.currentRoute()==route || (result==RestoreOutcome.UNAVAILABLE && state.active.route==route))) reportRestore(result)
        }
    }
    private fun requestNavigation(target: TabState) {
        val e=engine ?: return
        val original=state.active
        pendingNavigation=PendingNavigation(target,original)
        e.navigate(target.route)
        target.positions[target.route]?.let { p ->
            restoreOn(e,target.route,PositionTarget.SAVED,p)
        }
    }
    // Reconcile the live route even if the SPA history notification has not arrived.
    private fun snapshotState(e: BrowserEngine?, snapshot: PageSnapshot?): BrowserState {
        val live = e?.currentRoute()
        val route = SecurityPolicy.route(live ?: e?.checkpointRoute()) ?: return state
        if(route in revokedRoutes)return state
        // Do not consume a pending navigation using the previous committed page.
        var tab = if (live!=null) reconcileRoute(state.active,route,null) else state.active.visit(route)
        if (live==route && snapshot?.route == route && snapshot.position != null) {
            val previous=tab.positions[route]
            // Operation/generation guards establish ordering. Preserve monotonic metadata
            // even when Android's wall clock moves backward.
            val position=snapshot.position.copy(savedAt=maxOf(snapshot.position.savedAt,previous?.savedAt ?: 0L))
            tab = tab.savePosition(route,position)
        }
        return state.replace(tab)
    }
    private fun idle() {
        confirming = false
        busy = false
        notifyUi()
        if (backgroundPending && !foreground) {
            backgroundPending = false
            onBackground()
        } else {
            backgroundPending = false
            drainIncoming()
        }
    }
    fun incoming(url: String) {
        val route = SecurityPolicy.route(url) ?: return
        // Repeated delivery of an identical deep link need not queue duplicate work.
        if(incoming.lastOrNull()==route) return
        incoming.addLast(route)
        drainIncoming()
    }
    private fun drainIncoming() {
        if (disposed || busy || draining || !foreground) return
        draining = true
        try {
            while (!busy && incoming.isNotEmpty()) {
                val route = incoming.removeFirst()
                val existing = state.tabs.firstOrNull { it.route == route }
                if (existing != null) select(existing.id) else add(route)
            }
        } finally { draining = false }
    }
    private fun restoreSaved(notify: Boolean) {
        val tab = state.active
        val position = tab.positions[tab.route] ?: run {
            if (notify) ui.notice("No saved position for this conversation")
            return
        }
        engine?.let { restoreOn(it,tab.route,PositionTarget.SAVED,position) }
    }
    fun position(target: PositionTarget) {
        if (busy || disposed) return
        if (target==PositionTarget.SAVED) restoreSaved(true)
        else engine?.let { restoreOn(it,state.active.route,target,null) }
    }
    private fun reportRestore(result: RestoreOutcome) {
        when(result) {
            RestoreOutcome.EXACT -> Unit
            RestoreOutcome.APPROXIMATE -> ui.notice("Approximate saved position restored")
            RestoreOutcome.UNAVAILABLE -> ui.notice("Conversation position unavailable")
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
        backgroundEpoch++
        busy = true
        notifyUi()
        fun valid() = !disposed && token==operation && engine===e && state.activeId==id
        fun done() {
            if (!valid()) return
            // Keep the operation exclusive until selection/navigation completes.
            action()
            if (!disposed) idle()
        }
        var captureHandled=false
        fun captured(snapshot: PageSnapshot?) {
            if (!valid() || captureHandled) return
            captureHandled=true
            val next = snapshotState(e,snapshot)
            val correct = snapshot!=null && snapshot.route==next.active.route &&
                e?.currentRoute()==next.active.route && snapshot.position!=null
            if (!save(next)) { idle(); return }
            if (!correct && e!=null) ui.notice(if (state.active.positions.containsKey(state.active.route))
                "Using previous saved position" else "Current position unavailable")
            val workKnownIdle=snapshot?.work==WorkState.IDLE && snapshot.route==next.active.route &&
                e?.currentRoute()==next.active.route
            // An unavailable position alone is not evidence of work in progress.
            if (warn && e!=null && !workKnownIdle) {
                confirming = true
                // The captured checkpoint is already durable. If we lost foreground while
                // capturing, pause now rather than waiting for the confirmation dialog.
                if (!foreground) {
                    backgroundPending=false
                    e.background()
                }
                ui.confirmLoss({
                    if (valid()) {
                        // Recapture after the dialog, without repeatedly prompting.
                        confirming = false
                        busy = false
                        checkpoint(false,action)
                    }
                },{
                    if (valid()) { confirming=false; idle() }
                })
            } else done()
        }
        if (e==null) captured(null) else e.capture(::captured)
    }
    private fun switchTo(next: BrowserState) {
        // Persist the selected tab before destroying the old view. Failure leaves it live.
        if (!save(next)) return
        try {
            destroyEngine()
        } catch (_: Exception) {
            // A failed disposal must never lead to creation of a second engine.
            disposed=true
            ui.dismissConfirmation()
            ui.notice("Browser could not close safely. Restart the app.")
            ui.finish()
            return
        }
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
    fun addNewChat(prefix: String) {
        checkpoint(true) {
            val before=state.activeId
            switchTo(state.add())
            if(!disposed && state.activeId!=before) engine?.prepareNewChat(prefix)
        }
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
        if (busy || state.active.cursor+delta !in state.active.history.indices) return
        checkpoint(true) {
            val tab = state.active.move(delta)
            if (tab == state.active) return@checkpoint
            requestNavigation(tab)
        }
    }
    fun home() {
        checkpoint(true) {
            requestNavigation(state.active.visit(SecurityPolicy.HOME))
        }
    }
    fun refresh() {
        if (busy || disposed) return
        if (engine==null) { start(); return }
        checkpoint(true) {
            // If a navigation is still loading, retry the intended route, not a stale page.
            val pending=pendingNavigation
            if(pending!=null) requestNavigation(pending.requested)
            else { engine?.reload(); restoreSaved(false) }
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
        if (busy && confirming) {
            // A user may leave a confirmation open indefinitely. Save independently
            // without invalidating the pending confirmation's operation token.
            val id=state.activeId
            val token=++backgroundEpoch
            var handled=false
            e.capture { snapshot ->
                if (disposed || token!=backgroundEpoch || e!==engine || id!=state.activeId || handled) return@capture
                handled=true
                val next=snapshotState(e,snapshot)
                save(next,false)
                if(snapshot?.position==null) ui.notice("Current position unavailable; previous checkpoint retained")
                if(!foreground) e.background()
            }
            return
        }
        if (busy) { backgroundPending = true; return }
        backgroundEpoch++
        val id = state.activeId
        val token = ++operation
        busy = true
        notifyUi()
        var handled=false
        e.capture { snapshot ->
            if (disposed || token!=operation || e!==engine || id!=state.activeId || handled) return@capture
            handled=true
            val next = snapshotState(e,snapshot)
            save(next,false)
            if (snapshot?.position==null || snapshot.route!=next.active.route)
                ui.notice("Current position unavailable; previous checkpoint retained")
            if (!foreground) e.background()
            idle()
        }
    }
    fun onForeground() {
        foreground = true
        engine?.foreground()
        drainIncoming()
    }
    fun activityResult(code: Int,result: Int,data: android.content.Intent?) =
        engine?.activityResult(code,result,data) == true
    fun permissionResult(code: Int,grants: IntArray) = engine?.permissionResult(code,grants) == true
    fun dispose() {
        if (disposed) return
        disposed = true
        ui.dismissConfirmation()
        runCatching { destroyEngine() }
    }
}

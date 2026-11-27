package com.adrianrb.webgptcustom

import android.content.Intent
import org.junit.Test
import org.junit.Assert.*

class TabManagerTest {
    private val p=Position("message-1",0.0,0.0,500.0,.5,1)
    private class Store: StateStore {
        var disk=BrowserState.fresh()
        var fail=false
        override fun read()=disk
        override fun write(state:BrowserState):Boolean {
            if(fail)return false
            disk=state;return true
        }
    }
    private class Ui: TabManager.Ui {
        var warning:(()->Unit)?=null
        var cancel:(()->Unit)?=null
        val notices=mutableListOf<String>()
        override fun changed(state:BrowserState,busy:Boolean,available:Boolean) {}
        override fun notice(message:String){notices.add(message)}
        override fun confirmLoss(proceed:()->Unit,cancel:()->Unit){warning=proceed;this.cancel=cancel}
        override fun finish(){}
    }
    private class Fake(val events:BrowserEngine.Events,val log:MutableList<String>,
                       val closeAction:()->Unit,val p:Position):BrowserEngine {
        var route=SecurityPolicy.HOME
        var deferred=false
        var busyPage=false
        var unknown=false
        var backgrounded=false
        val callbacks=mutableListOf<(PageSnapshot?)->Unit>()
        override fun navigate(url:String){route=url;events.routeChanged(url,null)}
        override fun reload(){log.add("reload")}
        override fun currentRoute()=route
        override fun capture(callback:(PageSnapshot?)->Unit){
            log.add("capture")
            if(deferred)callbacks.add(callback) else callback(PageSnapshot(route,p,if(unknown) WorkState.UNKNOWN else if(busyPage) WorkState.ACTIVE else WorkState.IDLE))
        }
        override fun restore(route:String,target:PositionTarget,position:Position?,callback:(Boolean)->Unit){
            log.add("restore");callback(true)
        }
        override fun cancelRestore(){}
        override fun foreground(){backgrounded=false}
        override fun background(){backgrounded=true}
        override fun activityResult(code:Int,result:Int,data:Intent?)=false
        override fun permissionResult(code:Int,grants:IntArray)=false
        override fun close(){log.add("destroy");closeAction()}
    }
    private inner class Fixture {
        val store=Store(); val ui=Ui();val log=mutableListOf<String>()
        val engines=mutableListOf<Fake>();var live=0
        fun newManager()=TabManager(store,{ events ->
            assertEquals("destroy must precede creation",0,live)
            live++;log.add("create")
            Fake(events,log,{live--},p).also{engines.add(it)}
        },ui)
        val m=newManager().also{it.start()}
        val e get()=engines.last()
    }
    @Test fun tenTabsOneLiveEngineAndIndependentPositions() {
        val f=Fixture()
        val first=f.m.state.activeId
        f.e.navigate("https://chatgpt.com/c/first")
        repeat(10){f.m.add();assertEquals(1,f.live)}
        assertEquals(11,f.m.state.tabs.size)
        assertEquals(p,f.store.disk.tabs.first().positions["https://chatgpt.com/c/first"])
        f.m.select(first)
        assertEquals("https://chatgpt.com/c/first",f.e.route)
        assertEquals(1,f.live)
        assertTrue(f.log.contains("restore"))
        f.m.dispose()
        assertEquals(0,f.live)
    }
    @Test fun failedWritePreventsDestruction() {
        val f=Fixture();val old=f.e
        f.store.fail=true;f.m.add()
        assertSame(old,f.e);assertEquals(1,f.live)
        assertEquals(1,f.m.state.tabs.size)
        assertTrue(f.ui.notices.contains("Could not save tab state"))
    }
    @Test fun backgroundSavesWithoutDestroyAndReopen() {
        val f=Fixture();f.e.navigate("https://chatgpt.com/c/first")
        f.m.onBackground()
        assertEquals(1,f.live);assertTrue(f.e.backgrounded)
        assertEquals(p,f.store.disk.active.positions[f.e.route])
        f.m.onForeground();assertFalse(f.e.backgrounded)
        f.m.dispose()
        val reopened=f.newManager();reopened.start()
        assertEquals("https://chatgpt.com/c/first",reopened.state.active.route)
        assertEquals(1,f.live)
    }
    @Test fun overlappingBackgroundAndIncomingAreSerialized() {
        val f=Fixture();val old=f.e
        old.deferred=true
        f.m.onBackground()
        f.m.onForeground()
        f.m.incoming("https://chatgpt.com/c/new")
        assertEquals(1,old.callbacks.size)
        old.callbacks[0](PageSnapshot(old.route,p,WorkState.IDLE))
        assertEquals(2,old.callbacks.size)
        old.callbacks[1](PageSnapshot(old.route,p,WorkState.IDLE))
        val selected=f.m.state.activeId
        old.callbacks[0](PageSnapshot(old.route,p.copy(y=999.0),WorkState.IDLE))
        old.events.routeChanged("https://chatgpt.com/c/stale","stale")
        assertEquals(selected,f.m.state.activeId)
        assertEquals("https://chatgpt.com/c/new",f.m.state.active.route)
        assertEquals(p,f.m.state.tabs.first().positions[SecurityPolicy.HOME])
        assertEquals(1,f.live)
    }
    @Test fun routeWithoutHistoryCallbackIsReconciledBeforeDestroy() {
        val f=Fixture()
        val route="https://chatgpt.com/c/late"
        f.e.route=route
        f.m.add()
        val old=f.store.disk.tabs.first()
        assertEquals(route,old.route)
        assertEquals(p,old.positions[route])
    }
    @Test fun unknownWorkRequiresConsent() {
        val f=Fixture();f.e.unknown=true
        f.m.add()
        assertEquals(1,f.live)
        assertNotNull(f.ui.warning)
        f.ui.warning!!.invoke()
        assertEquals(2,f.m.state.tabs.size)
        assertEquals(1,f.live)
    }
    @Test fun backgroundDuringPendingSwitchUsesNewEngine() {
        val f=Fixture();val old=f.e
        old.deferred=true
        f.m.add()
        f.m.onBackground()
        old.callbacks.single()(PageSnapshot(old.route,p,WorkState.IDLE))
        assertEquals(1,f.live)
        assertTrue(f.e.backgrounded)
        assertEquals(p,f.store.disk.active.positions[SecurityPolicy.HOME])
    }
    @Test fun warnThenCancelAndRefresh() {
        val f=Fixture();f.e.busyPage=true
        f.m.add()
        assertNotNull(f.ui.cancel);f.ui.cancel!!.invoke()
        assertEquals(1,f.m.state.tabs.size)
        f.e.busyPage=false;f.m.refresh()
        assertEquals(1,f.live)
        assertEquals(1,f.engines.size)
        assertTrue(f.log.contains("reload"))
        assertEquals(p,f.store.disk.active.positions[SecurityPolicy.HOME])
    }
}

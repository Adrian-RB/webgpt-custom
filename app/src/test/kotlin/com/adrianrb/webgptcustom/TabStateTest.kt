package com.adrianrb.webgptcustom

import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*

class TabStateTest {
    private val a = "https://chatgpt.com/c/a"
    private val b = "https://chatgpt.com/c/b"
    private val p = Position("message-1",-30.0,0.0,450.0,.5,123)
    @Test fun historyAndRouteSpecificPositions() {
        val tab = TabState().visit(a).savePosition(a,p).visit(b)
        assertNull(tab.positions[b])
        assertEquals(p,tab.move(-1).positions[a])
        assertEquals(a,tab.move(-1).route)
        assertEquals(b,tab.move(-1).move(1).route)
        assertEquals(tab,tab.savePosition(a,p))
        assertEquals(listOf(SecurityPolicy.HOME,a,"https://chatgpt.com/c/c"),
            tab.move(-1).visit("https://chatgpt.com/c/c").history)
    }
    @Test fun tabOrderAndLastClose() {
        var s = BrowserState.fresh()
        repeat(10) { s=s.add() }
        val first=s.tabs.first().id
        val last=s.activeId
        s=s.reorder(last,first)
        assertEquals(last,s.tabs.first().id)
        s.tabs.map { it.id }.forEach { s=s.close(it) }
        assertEquals(1,s.tabs.size)
        assertEquals(SecurityPolicy.HOME,s.active.route)
    }
    @Test fun serializedMetadataRoundTripAndNoQuerySecrets() {
        val tab=TabState().visit("$a?code=secret").savePosition(a,p)
        val s=BrowserState(listOf(tab),tab.id)
        val json=TabStorage.encode(s).toString()
        assertFalse(json.contains("secret"))
        assertEquals(s,TabStorage.decode(JSONObject(json)))
    }
    @Test fun rejectsMalformedPosition() {
        assertNull(PositionManager.parsePosition(JSONObject().put("x",-1).put("y",0).put("offset",0).put("fraction",0)))
        assertNull(PositionManager.parsePosition(JSONObject().put("x",0).put("y",0).put("offset",0).put("fraction",2)))
    }
}

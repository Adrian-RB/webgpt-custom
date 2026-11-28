package com.adrianrb.webgptcustom

import org.junit.Assert.*
import org.junit.Test

class ConversationFilterTest {
    @Test fun multipleWholeWordPrefixes() {
        val filter=ConversationFilter.validate(listOf(" TCG ","Forge","WebGPT"))!!
        listOf("TCG","tcg - Scanner","FORGE Development","WebGPT: Design","tcg—Review").forEach { assertTrue(it,filter.matches(it)) }
        listOf("TCGtesting","My TCG chat","TCG2","forgework","Other","TCG\u0301rest").forEach { assertFalse(it,filter.matches(it)) }
    }
    @Test fun unicodeAndValidation() {
        val filter=ConversationFilter.validate(listOf("ＦＯＲＧＥ","École","𐐀"))!!
        assertTrue(filter.matches("forge - Engine"))
        assertTrue(filter.matches("E\u0301COLE: Test"))
        assertTrue(filter.matches("𐐨 - Test"))
        assertNull(ConversationFilter.validate(emptyList()))
        assertNull(ConversationFilter.validate(listOf("TCG","tcg")))
        assertNull(ConversationFilter.validate(listOf("a b")))
        assertNull(ConversationFilter.validate(listOf(" ")))
        assertNull(ConversationFilter.validate(listOf("-")))
    }
    @Test fun newEvidenceMustBeStableAndRouteBound() {
        val gate=FilterEvidenceGate()
        assertFalse(gate.observe("a","TCG",1,100))
        assertFalse(gate.observe("a","TCG",1,150))
        assertTrue(gate.observe("a","TCG",1,300))
        assertFalse(gate.observe("b","TCG",1,400))
        assertFalse(gate.observe("b","TCG",2,700))
        assertFalse(gate.observe("b","Forge",2,1000))
        assertTrue(gate.observe("b","Forge",2,1250))
        gate.reset()
        assertFalse(gate.observe("b","Forge",2,1500))
    }
    @Test fun policyCodecFailsClosed() {
        val policy=ConversationFilter.validate(listOf("tcg","forge"))!!
        assertEquals(policy,FilterStorage.decode(FilterStorage.encode(policy)))
        listOf("{}", "{", """{"version":1,"locked":false,"words":["tcg"]}""",
            """{"version":1,"locked":true,"words":["tcg","tcg"]}""",
            """{"version":1,"locked":true,"words":[17]}""",
            """{"version":1,"locked":true,"words":["TCG"]}""",
            """{"version":"1","locked":"true","words":["tcg"]}""").forEach {
            assertSame(ConversationFilter.Damaged,FilterStorage.decode(it))
        }
    }
    @Test fun deniedRouteRemovedFromAllMetadata() {
        val route="https://chatgpt.com/c/denied"
        val allowed="https://chatgpt.com/c/allowed"
        val p=Position(null,0.0,0.0,15.0,.2,1)
        val tab=TabState().visit(route,"Other title").savePosition(route,p).visit(allowed,"TCG")
        val clean=tab.withoutRoute(route)
        assertEquals(allowed,clean.route)
        assertFalse(clean.history.contains(route))
        assertFalse(clean.positions.containsKey(route))
        assertNull(clean.customTitle)
        assertEquals(SecurityPolicy.HOME,TabState(history=listOf(route)).withoutRoute(route).route)
    }
}

package com.adrianrb.webgptcustom

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProjectFilterTest {
    @Test fun multipleWholeWordProjectPrefixes() {
        val filter=ProjectFilter.validate(listOf(" TCG ","Forge","WebGPT"))!!
        listOf("TCG","tcg Card App","FORGE Development","WebGPT: Custom","tcg—Lab").forEach {
            assertTrue(it,filter.matchesProject(it))
        }
        listOf("TCGtesting","My TCG Project","TCG2","forgework","Other","TCG\u0301rest").forEach {
            assertFalse(it,filter.matchesProject(it))
        }
    }
    @Test fun unicodeAndValidation() {
        val filter=ProjectFilter.validate(listOf("ＦＯＲＧＥ","École","𐐀"))!!
        assertTrue(filter.matchesProject("forge Projects"))
        assertTrue(filter.matchesProject("E\u0301COLE: Research"))
        assertTrue(filter.matchesProject("𐐨 Lab"))
        assertNull(ProjectFilter.validate(emptyList()))
        assertNull(ProjectFilter.validate(listOf("TCG","tcg")))
        assertNull(ProjectFilter.validate(listOf("a b")))
        assertNull(ProjectFilter.validate(listOf(" ")))
        assertNull(ProjectFilter.validate(listOf("-")))
    }
    @Test fun projectRouteRequiresProjectIdAndExplicitMembershipRoute() {
        val root="https://chatgpt.com/g/g-p-abc123/project"
        val chat="https://chatgpt.com/g/g-p-abc123/c/chat123"
        assertEquals(root,SecurityPolicy.route(root))
        assertEquals(chat,SecurityPolicy.route(chat))
        assertEquals("g-p-abc123",ProjectAccess.projectIdForRoute(root))
        assertEquals("g-p-abc123",ProjectAccess.projectIdForRoute(chat))
        assertTrue(ProjectAccess.isProjectRoot(root))
        assertFalse(ProjectAccess.isProjectRoot(chat))
        assertNull(ProjectAccess.projectIdForRoute("https://chatgpt.com/c/chat123"))
        assertTrue(ProjectAccess.isConversationRoute("https://chatgpt.com/c/chat123"))
        assertFalse(ProjectAccess.isConversationRoute(root))
        assertNull(ProjectAccess.projectIdForRoute("https://chatgpt.com/g/g-custom/c/chat123"))
        assertNull(ProjectAccess.projectIdForRoute("https://chatgpt.com/g/g-p-abc123"))
    }
    @Test fun onlyMatchingVerifiedProjectsAreOfferedToNativePicker() {
        val filter=ProjectFilter.validate(listOf("tcg","webgpt"))!!
        val json=JSONObject().put("projects",JSONArray()
            .put(JSONObject().put("id","g-p-a").put("name","TCG Card App").put("route","https://chatgpt.com/g/g-p-a/project"))
            .put(JSONObject().put("id","g-p-b").put("name","Personal").put("route","https://chatgpt.com/g/g-p-b/project"))
            .put(JSONObject().put("id","g-p-c").put("name","WebGPT Custom").put("route","https://chatgpt.com/g/g-p-c/project"))
            .put(JSONObject().put("id","g-custom").put("name","TCG GPT").put("route","https://chatgpt.com/g/g-custom/project"))
            .put(JSONObject().put("id","g-p-d").put("name","TCG Card App").put("route","https://evil.test/g/g-p-d/project")))
        val projects=ProjectAccess.projectsFrom(json,filter)
        assertEquals(listOf("g-p-a","g-p-c"),projects.map { it.id })
        assertEquals(listOf("TCG Card App","WebGPT Custom"),projects.map { it.name })
    }
    @Test fun policyV2RoundTripAndLegacyWordsMigration() {
        val policy=ProjectFilter.validate(listOf("tcg","webgpt"))!!
        assertEquals(policy,FilterStorage.decode(FilterStorage.encode(policy)))
        val legacy="""{"version":1,"locked":true,"words":["tcg","webgpt"]}"""
        assertEquals(policy,FilterStorage.decodeLegacy(legacy))
        listOf("{}", "{", """{"version":1,"locked":false,"words":["tcg"]}""",
            """{"version":1,"locked":true,"words":["tcg","TCG"]}""",
            """{"version":1,"locked":true,"words":[17]}""",
            """{"version":1,"locked":true,"words":["TCG"]}""",
            """{"version":2,"mode":"conversation-title-prefix","locked":true,"words":["tcg"]}""")
            .forEach { assertSame(ProjectFilter.Damaged,FilterStorage.decodeLegacy(it)) }
        listOf("{}", "{", """{"version":2,"mode":"project-name-prefix","locked":false,"words":["tcg"]}""",
            """{"version":2,"mode":"conversation-title-prefix","locked":true,"words":["tcg"]}""",
            """{"version":2,"mode":"project-name-prefix","locked":true,"words":["TCG"]}""")
            .forEach { assertSame(ProjectFilter.Damaged,FilterStorage.decode(it)) }
    }
    @Test fun projectEvidenceMustBeStableAndBoundToRouteEpochAndName() {
        val gate=ProjectEvidenceGate()
        val route="https://chatgpt.com/g/g-p-123/project"
        assertFalse(gate.observe(route,"g-p-123","TCG Card App",1,100))
        assertFalse(gate.observe(route,"g-p-123","TCG Card App",1,150))
        assertTrue(gate.observe(route,"g-p-123","TCG Card App",1,300))
        assertFalse(gate.observe(route,"g-p-456","TCG Card App",1,400))
        assertFalse(gate.observe(route,"g-p-456","TCG Card App",2,700))
        assertFalse(gate.observe(route,"g-p-456","Personal",2,1000))
        assertTrue(gate.observe(route,"g-p-456","Personal",2,1250))
        gate.reset()
        assertFalse(gate.observe(route,"g-p-456","Personal",2,1500))
    }
}

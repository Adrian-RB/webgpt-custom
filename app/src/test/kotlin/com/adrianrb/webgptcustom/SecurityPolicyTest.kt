package com.adrianrb.webgptcustom

import org.junit.Test
import org.junit.Assert.*

class SecurityPolicyTest {
    @Test fun trustedOriginsAndRouteCanonicalization() {
        assertTrue(SecurityPolicy.internal("https://auth.openai.com/login?code=secret"))
        assertTrue(SecurityPolicy.internal("https://sub.chatgpt.com/"))
        assertEquals("https://chatgpt.com/c/example",SecurityPolicy.route("https://www.chatgpt.com/c/example/?token=secret#fragment"))
        assertEquals(SecurityPolicy.HOME,SecurityPolicy.route("https://chatgpt.com?q=private"))
        assertEquals("https://chatgpt.com/g/g-p-123/project",SecurityPolicy.route("https://chatgpt.com/g/g-p-123/project"))
        assertNull(ProjectAccess.projectIdForRoute("https://chatgpt.com/g/g-custom/project"))
        assertNull(SecurityPolicy.route("https://auth.openai.com/login?code=secret"))
        assertNull(SecurityPolicy.route("https://chatgpt.com/api/auth/session"))
    }
    @Test fun rejectsSpoofingAndUnsafeSchemes() {
        listOf("http://chatgpt.com","https://chatgpt.com.evil.test","https://evil.test@chatgpt.com",
            "https://chatgpt.com@evil.test","https://chatgpt.com:8443","https://chatgpt.com.",
            "https://chatgpt.com\\@evil.test","https://%63hatgpt.com","javascript:alert(1)",
            "file:///data/local","content://test/item","intent://chatgpt.com").forEach {
            assertFalse(it,SecurityPolicy.internal(it))
        }
        assertFalse(SecurityPolicy.download("https://openai.com.evil.test/file"))
        assertTrue(SecurityPolicy.download("https://files.oaiusercontent.com/file"))
        assertEquals("secret",SecurityPolicy.safeFilename("..secret"))
    }
}

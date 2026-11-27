package com.adrianrb.webgptcustom
import org.junit.Test
import org.junit.Assert.*

class SecureDownloadTest {
    @Test fun redirectsMustStayOnAllowedHttpsOrigins() {
        val base="https://files.oaiusercontent.com/a"
        assertEquals("https://files.oaiusercontent.com/b",SecureDownload.redirect(base,"/b"))
        assertEquals("https://chatgpt.com/c/file",SecureDownload.redirect(base,"https://chatgpt.com/c/file"))
        listOf("http://files.oaiusercontent.com/b","https://evil.test/b","//evil.test/b",
            "https://files.oaiusercontent.com@evil.test/b","https://files.oaiusercontent.com:8443/b",
            "file:///tmp/a","",null).forEach { assertNull(it,SecureDownload.redirect(base,it)) }
    }
}

package com.adrianrb.webgptcustom

import org.junit.Test
import org.junit.Assert.*

class DocumentRequestTest {
    @Test fun onlyInitiatingRequestAndDocumentCanReceiveResult() {
        val route="https://chatgpt.com/c/a"
        val r=DocumentRequest(101,route,3)
        assertTrue(r.matches(101,route,3))
        assertFalse(r.matches(102,route,3))
        assertFalse(r.matches(101,"https://chatgpt.com/c/b",3))
        assertFalse(r.matches(101,route,4))
        assertFalse(r.matches(101,null,3))
    }
}

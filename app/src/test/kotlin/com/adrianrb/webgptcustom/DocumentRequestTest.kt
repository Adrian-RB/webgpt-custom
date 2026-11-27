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
    @Test fun rejectMalformedOrExcessSelection() {
        val allow: (String)->Boolean = { it.startsWith("content:") }
        assertEquals(listOf("content:a"),validateSelection(listOf("content:a"),false,allow))
        assertNull(validateSelection(listOf("content:a","content:b"),false,allow))
        assertNull(validateSelection(listOf("content:a",null),true,allow))
        assertNull(validateSelection(listOf("content:a","file:b"),true,allow))
        assertEquals(listOf("content:a","content:b"),validateSelection(listOf("content:a","content:b"),true,allow))
    }
}

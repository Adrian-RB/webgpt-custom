package com.adrianrb.webgptcustom

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DiscoveryDiagnosticsTest {
    @Test fun onlyAllowlistedNumericCountersSurvive() {
        val raw=JSONObject().put("anchors",7).put("elements",999999).put("errorCode",-4)
            .put("projectRootLinks","private-project-name").put("matches",JSONObject().put("secret","token"))
            .put("html","private message").put("url","https://chatgpt.com/c/private")
        val result=DiscoveryDiagnostics.sanitize(raw)
        assertEquals(3,result.length())
        assertEquals(7,result.getInt("anchors"))
        assertEquals(100000,result.getInt("elements"))
        assertEquals(0,result.getInt("errorCode"))
        assertFalse(result.toString().contains("private"))
    }
    @Test fun authenticationRoutesAreClassifiedWithoutIdentity() {
        assertEquals(DiscoveryDiagnostics.Route.AUTH,DiscoveryDiagnostics.route("https://auth.openai.com/u/login?secret=private"))
        assertEquals(DiscoveryDiagnostics.Route.AUTH,DiscoveryDiagnostics.route("https://chatgpt.com/auth/login?state=private"))
        assertEquals(DiscoveryDiagnostics.Route.HOME,DiscoveryDiagnostics.route("https://chatgpt.com/"))
        assertEquals(DiscoveryDiagnostics.Route.CHAT,DiscoveryDiagnostics.route("https://chatgpt.com/c/private"))
        assertEquals(DiscoveryDiagnostics.Route.OTHER,DiscoveryDiagnostics.route("https://evil.example/auth/login"))
    }
}

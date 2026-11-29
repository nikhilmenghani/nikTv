package com.nikhil.niktv.data

import org.junit.Assert.*
import org.junit.Test

class PortalAuthorizationClassificationTest {
    @Test fun onlyExplicitTokenRejectionIsAnAuthenticationSignal() {
        assertTrue(portalAuthorizationRejected("Authorization failed."))
        assertTrue(portalAuthorizationRejected("""{"js":{"error":"Token expired"}}"""))
        assertTrue(portalAuthorizationRejected("""{"js":"Invalid token"}"""))
        assertFalse(portalAuthorizationRejected("<html>403 Forbidden Cloudflare</html>"))
        assertFalse(portalAuthorizationRejected("""{"js":{"data":[{"name":"Authorization failed"}]}}"""))
        assertFalse(portalAuthorizationRejected("""{"js":{"error":"Too many requests"}}"""))
    }
}

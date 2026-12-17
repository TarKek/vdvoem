package app.vdvoem.core.domain.model

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WebLinkTest {
    @Test
    fun explicitPortsMustBeUsableTcpPorts() {
        for (port in listOf("1", "443", "8443", "65535")) {
            assertTrue(isWebLink("https://example.org:$port/path"), port)
        }
        for (port in listOf("", "0", "65536", "99999", "123456", "-1", "abc")) {
            assertFalse(isWebLink("https://example.org:$port/path"), port)
        }
        assertTrue(isWebLink("HTTPS://пример.рф:8443/ужин?день=1"))
        assertTrue(isWebLink("https://example.org/path"))
    }
}

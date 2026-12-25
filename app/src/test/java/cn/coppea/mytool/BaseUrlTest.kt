package cn.coppea.mytool.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BaseUrlTest {

    @Test
    fun acceptsHttpsAndPrependsSchemeWhenMissing() {
        assertEquals("https://example.com", BaseUrl.normalize("https://example.com/api/links?x=1"))
        assertEquals("https://example.com", BaseUrl.normalize("example.com"))
        assertEquals("https://example.com", BaseUrl.normalize("https://example.com:443/"))
        assertEquals("https://example.com:8443", BaseUrl.normalize("https://example.com:8443/foo"))
    }

    @Test
    fun strictModeRejectsPathsAndQueryStrings() {
        assertEquals(BaseUrlErrorCode.INVALID, BaseUrl.parse("https://example.com/api", strict = true).code)
        assertEquals(BaseUrlErrorCode.INVALID, BaseUrl.parse("https://example.com?a=1", strict = true).code)
        assertEquals(BaseUrlErrorCode.NONE, BaseUrl.parse("https://example.com/", strict = true).code)
    }

    @Test
    fun allowsHttpOnlyForLoopbackAndPrivateIpv4() {
        assertEquals("http://192.168.1.8:8787", BaseUrl.normalize("http://192.168.1.8:8787"))
        assertEquals("http://10.0.0.2:8080", BaseUrl.normalize("http://10.0.0.2:8080"))
        assertEquals("http://172.16.0.1", BaseUrl.normalize("http://172.16.0.1"))
        assertEquals("http://127.0.0.1:3000", BaseUrl.normalize("http://127.0.0.1:3000"))
        assertEquals("http://localhost:8080", BaseUrl.normalize("http://localhost:8080"))
        assertEquals("http://[::1]:8080", BaseUrl.normalize("http://[::1]:8080"))

        assertEquals(BaseUrlErrorCode.INSECURE, BaseUrl.parse("http://example.com").code)
        assertEquals(BaseUrlErrorCode.INSECURE, BaseUrl.parse("http://10.evil.com").code)
        assertEquals(BaseUrlErrorCode.INSECURE, BaseUrl.parse("http://192.168.example.com").code)
        assertEquals(BaseUrlErrorCode.INSECURE, BaseUrl.parse("ftp://example.com").code)

        assertFalse(BaseUrl.isLocalHost("172.32.0.1"))
        assertTrue(BaseUrl.isLocalHost("169.254.1.2"))
    }

    @Test
    fun errorTextReturnsEmptyForBlankOrValid() {
        assertEquals("", BaseUrl.errorText(""))
        assertEquals("", BaseUrl.errorText("https://example.com"))
        assertTrue(BaseUrl.errorText("http://example.com").contains("https"))
    }
}

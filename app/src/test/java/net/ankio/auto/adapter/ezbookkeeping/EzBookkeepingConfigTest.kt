package net.ankio.auto.adapter.ezbookkeeping

import org.junit.Assert.*
import org.junit.Test

class EzBookkeepingConfigTest {
    @Test fun normalizesAndRejectsUnsafeUrls() {
        assertEquals("https://books.example.com/sub", EzBookkeepingConfig.normalizeServerUrl(" https://BOOKS.example.com/sub/api/v1/// "))
        assertEquals("http://[::1]:8080", EzBookkeepingConfig.normalizeServerUrl("http://[::1]:8080/api"))
        listOf("books.example.com", "ftp://books.example.com", "http:///books.example.com",
            "https://user:secret@books.example.com", "https://example.com/?secret=1",
            "https://example.com/#fragment", "http://bad_host").forEach { url ->
            assertThrows(EzBookkeepingException.ConfigError::class.java) { EzBookkeepingConfig.normalizeServerUrl(url) }
        }
    }

    @Test fun classifiesCleartextAndMasksCredentials() {
        listOf("localhost", "127.4.5.6", "10.0.0.1", "192.168.7.8", "172.31.0.1",
            "100.127.1.1", "books.local", "books.lan", "[::1]").forEach {
            assertFalse(it, EzBookkeepingConfig.isCleartextPublicHost("http://$it"))
        }
        listOf("example.com", "127.example.com", "172.32.0.1", "100.128.1.1").forEach {
            assertTrue(it, EzBookkeepingConfig.isCleartextPublicHost("http://$it"))
        }
        assertFalse(EzBookkeepingConfig.isCleartextPublicHost("https://example.com"))
        assertEquals("", EzBookkeepingConfig.maskToken(" "))
        assertEquals("••••", EzBookkeepingConfig.maskToken("12345678"))
        assertEquals("••••6789", EzBookkeepingConfig.maskToken("123456789"))
        assertFalse(EzBookkeepingConfig("https://example.com", "123456789").toString().contains("123456789"))
    }
}

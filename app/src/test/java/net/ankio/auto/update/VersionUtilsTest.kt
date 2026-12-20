package net.ankio.auto.update

import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class VersionUtilsTest {
    private val version = JsonObject().apply {
        addProperty("version", "4.0.2")
        addProperty("date", "2026-01-01")
        addProperty("downloadUrl", "https://example.invalid/app.apk")
    }

    @Test
    fun appMetadataNeedsNoReleaseNotesAndIgnoresCachedOnes() {
        val app = requireNotNull(VersionUtils.fromJSON(version, includeLog = false))
        assertEquals("4.0.2", app.version)
        assertEquals("2026-01-01", app.date)
        assertEquals("https://example.invalid/app.apk", app.downloadUrl)
        assertEquals("", app.log)
        version.addProperty("log", "cached release notes")
        assertEquals(app, VersionUtils.fromJSON(version, includeLog = false))
    }

    @Test
    fun ruleUpdatesKeepTheirDescription() {
        version.addProperty("log", "Rule change")
        assertEquals("Rule change", VersionUtils.fromJSON(version)?.log)
    }
}

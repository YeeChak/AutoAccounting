package net.ankio.auto.service

import net.ankio.auto.ui.fragment.settings.aiOrigin
import org.ezbook.server.ai.AiConnection
import org.ezbook.server.ai.AiEndpoint
import org.ezbook.server.ai.AiFeature
import org.ezbook.server.ai.AiProfiles
import org.ezbook.server.ai.AiProtocol
import org.ezbook.server.constant.Setting
import org.junit.Assert.*
import org.junit.Test

class AiProfilesTest {
    private fun connection(model: String, base: String = "https://example.org/v1") =
        AiConnection(AiEndpoint(AiProtocol.RESPONSES, base, model), "test-" + model)

    private val bookkeeping = AiProfiles.changes(AiFeature.BOOKKEEPING, connection("receipts"))

    private fun resolve(values: Map<String, String>, feature: AiFeature) =
        AiConnection.saved(values, emptyMap(), feature)

    @Test fun oldInstallsAndExplicitResetFollowCurrentBookkeepingService() {
        val legacy = mapOf(Setting.API_PROVIDER to "通义千问", Setting.API_KEY to "fixture")
        for (role in AiFeature.entries) {
            assertEquals("qwen-turbo", resolve(legacy, role).endpoint.model)
        }
        val role = AiFeature.ANALYSIS
        val configured = bookkeeping + AiProfiles.changes(role, connection("reports"))
        val updated = configured + AiProfiles.changes(AiFeature.BOOKKEEPING, connection("new"))
        assertEquals("reports", resolve(updated, role).endpoint.model)
        val reset = updated + AiProfiles.changes(role, null)
        assertEquals("new", resolve(reset, role).endpoint.model)
        assertEquals("test-new", resolve(reset, role).apiKey)
        assertTrue(runCatching { AiProfiles.changes(AiFeature.BOOKKEEPING, null) }.isFailure)
    }

    @Test fun overridesAreIsolatedIncludingVisionAndText() {
        val independent = AiFeature.entries.filterNot { it == AiFeature.BOOKKEEPING }
        val values = independent.fold(bookkeeping) { saved, feature ->
            saved + AiProfiles.changes(feature, connection(feature.name))
        }
        assertEquals(AiFeature.BOOKKEEPING, AiFeature.recognition(""))
        assertEquals(AiFeature.VISION, AiFeature.recognition("image"))
        assertEquals(AiFeature.BOOKKEEPING, AiFeature.forRequest(emptyMap()))
        assertEquals(AiFeature.RULE, AiFeature.forRequest(mapOf("purpose" to "rule")))
        assertEquals(AiFeature.VISION, AiFeature.forRequest(mapOf("image" to "fixture")))
        for (role in AiFeature.entries) {
            val selected = resolve(values.filterKeys { it in role.readKeys }, role)
            val model = if (role == AiFeature.BOOKKEEPING) "receipts" else role.name
            assertEquals(model, selected.endpoint.model)
            assertEquals("test-" + model, selected.apiKey)
            assertFalse(selected.toString().contains(selected.apiKey))
        }
    }

    @Test fun invalidIndependentSettingsNeverFallBackOrExposeTheirContents() {
        val key = requireNotNull(AiFeature.ANALYSIS.profileKey)
        for (value in listOf("broken", " ", "null", "{}", """{"apiKey":"secret-sample"}""")) {
            val failure = runCatching { resolve(bookkeeping + (key to value), AiFeature.ANALYSIS) }
            assertTrue(failure.isFailure)
            assertFalse(failure.exceptionOrNull().toString().contains("secret-sample"))
            assertFalse(AiProfiles.validUpdate(mapOf(key to value)))
        }
        val custom = AiProfiles.changes(AiFeature.ANALYSIS, connection("reports"))
        assertTrue(AiProfiles.validUpdate(custom))
        assertTrue(AiProfiles.validUpdate(bookkeeping))
        assertTrue(AiProfiles.validUpdate(AiFeature.profileKeys.associateWith { "" }))
        assertFalse(AiProfiles.validUpdate(custom + ("other" to "")))
        assertFalse(AiProfiles.validUpdate(mapOf(Setting.API_KEY to "only-key")))
        assertFalse(AiProfiles.validUpdate(emptyMap()))
        assertTrue(runCatching {
            AiConnection.saved(custom, mapOf("apiUri" to "https://elsewhere.example"), AiFeature.ANALYSIS)
        }.isFailure)
        assertEquals("reports", resolve(custom, AiFeature.ANALYSIS).endpoint.model)
    }


    @Test fun changingAnalysisOnTheSameServiceKeepsItsOwnTokenAndModel() {
        val reports = AiConnection(AiEndpoint(AiProtocol.CHAT, "https://example.org/v1", "reasoning"), "other")
        val settings = bookkeeping + AiProfiles.changes(AiFeature.ANALYSIS, reports)
        val report = resolve(settings, AiFeature.ANALYSIS)
        assertEquals("other", report.apiKey)
        assertEquals("reasoning", report.endpoint.model)
        assertEquals(AiProtocol.CHAT, report.endpoint.protocol)
        assertEquals("test-receipts", resolve(settings, AiFeature.BOOKKEEPING).apiKey)
        assertEquals("test-receipts", resolve(settings, AiFeature.VISION).apiKey)
        assertFalse(AiFeature.BOOKKEEPING.readKeys.contains(AiFeature.ANALYSIS.profileKey))
    }

    @Test fun sourceLabelDescribesTheSelectedConnectionEvenAfterReconfiguration() {
        val legacy = mapOf(Setting.API_PROVIDER to "通义千问", Setting.API_KEY to "fixture")
        val vision = AiProfiles.changes(AiFeature.VISION,
            connection("image", "https://cn-beijing.maas.qianwenaiapi.com/compatible-mode/v1"))
        val original = resolve(legacy + vision, AiFeature.VISION)
        assertEquals("通义千问", resolve(legacy + vision, AiFeature.BOOKKEEPING).sourceName())
        assertEquals("自定义 AI", resolve(bookkeeping, AiFeature.VISION).sourceName())
        assertEquals("千问AI平台", original.sourceName())
    }

    @Test fun prefilledTokenIsScopedToSchemeHostAndPortNotProtocolPath() {
        val initial = aiOrigin("https://example.org/v1")
        assertNotNull(initial)
        assertEquals(initial, aiOrigin("https://EXAMPLE.ORG:443/apps/anthropic/v1"))
        assertNotEquals(initial, aiOrigin("https://example.org:8443/v1"))
        assertNotEquals(initial, aiOrigin("http://example.org/v1"))
        assertNotEquals(initial, aiOrigin("https://example.org.other.test/v1"))
        assertNull(aiOrigin("incomplete"))
    }
}

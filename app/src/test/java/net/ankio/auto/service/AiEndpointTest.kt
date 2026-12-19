package net.ankio.auto.service

import org.ezbook.server.ai.AiConnection
import org.ezbook.server.ai.AiEndpoint
import org.ezbook.server.ai.AiPreset
import org.ezbook.server.ai.AiProtocol
import org.ezbook.server.constant.Setting
import org.junit.Assert.*
import org.junit.Test

class AiEndpointTest {
    private val base = "https://maas.qianwenaiapi.com/compatible-mode"
    private val model = "qwen4-35b-a3b"

    @Test fun qwenMigrationKeepsHostModelAndOriginalChatUntilSelected() {
        val original = AiEndpoint.resolve("通义千问", base, model)
        assertEquals(AiPreset.QWEN, original.preset)
        assertEquals("$base/v1/chat/completions", original.url())
        val responses = original.switchTo(AiProtocol.RESPONSES)
        assertEquals("$base/v1/responses", responses.url())
        assertEquals(model, responses.model)
        assertEquals(original, responses.switchTo(AiProtocol.CHAT))
        val messages = responses.switchTo(AiProtocol.MESSAGES)
        assertEquals("https://maas.qianwenaiapi.com/apps/anthropic/v1/messages", messages.url())
        assertEquals(responses, messages.switchTo(AiProtocol.RESPONSES))
    }

    @Test fun acceptsBasesAndFullEndpointsWithoutDuplicatingSuffixes() {
        for (suffix in listOf("", "/", "/v1", "/v1/", "/v1/chat/completions", "/v1/responses/", "/v1/models")) {
            val spec = AiEndpoint.resolve(AiProtocol.RESPONSES.id, base + suffix, model)
            assertEquals("$base/v1/responses", spec.url())
            assertEquals("$base/v1/models", spec.url("models"))
        }
        val proxy = AiEndpoint.resolve("OpenAI Responses", "https://example.org/proxy/responses?rev=2", "m")
        assertEquals("https://example.org/proxy/responses?rev=2", proxy.url())
        assertEquals("https://example.org/proxy/models?rev=2", proxy.url("models"))
        assertEquals(AiPreset.CUSTOM, proxy.preset)
    }

    @Test fun distinctBailianWorkspacesAndOldDashscopeAreNotChangedToQwen() {
        val host = "demo.cn-beijing.maas.aliyuncs.com"
        val spec = AiEndpoint.resolve("通义千问", "https://$host/compatible-mode/v1/", model)
        assertEquals(AiPreset.BAILIAN, spec.preset)
        assertEquals("https://$host/apps/anthropic/v1/messages", spec.switchTo(AiProtocol.MESSAGES).url())
        val old = AiEndpoint.resolve("通义千问", "", "existing")
        assertEquals(AiPreset.BAILIAN, old.preset)
        assertEquals("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", old.url())
        assertTrue(runCatching { AiEndpoint.resolve("OpenAI Responses", AiPreset.BAILIAN.base, "m") }.isFailure)
    }

    @Test fun legacyGatewaysKeepTheirOwnRoutes() {
        val roots = mapOf(
            "ChatGPT" to "api.openai.com/v1", "Kimi" to "api.moonshot.cn/v1",
            "OpenRouter" to "openrouter.ai/api/v1", "小米MiMo" to "api.xiaomimimo.com/v1",
            "硅基流动" to "api.siliconflow.cn/v1", "DeepSeek" to "api.deepseek.com/v1",
            "智谱清言" to "open.bigmodel.cn/api/paas/v4"
        )
        for ((name, root) in roots) {
            val endpoint = AiEndpoint.resolve(name, "", "my-model")
            assertEquals("https://$root/chat/completions", endpoint.url())
            assertEquals("my-model", endpoint.model)
        }
        assertEquals("https://example.org/proxy/v1/chat/completions",
            AiEndpoint.resolve("Kimi", "https://example.org/proxy", "my-model").url())
        assertEquals("https://example.org/api/paas/v4/chat/completions",
            AiEndpoint.resolve("智谱清言", "https://example.org/api", "my-model").url())
        assertEquals(AiProtocol.GEMINI, AiEndpoint.resolve("Gemini", "", "").protocol)
    }

    @Test fun draftCannotRedirectSavedKeyOrMutateTheLiveSettings() {
        val settings = mapOf(
            Setting.API_PROVIDER to "通义千问", Setting.API_MODEL to model,
            Setting.API_URI to base, Setting.API_KEY to "local-fixture"
        )
        val trial = AiConnection.saved(settings, mapOf("provider" to AiProtocol.RESPONSES.id))
        assertEquals("$base/v1/responses", trial.endpoint.url())
        val bad = mapOf("apiUri" to "https://example.org/v1", "provider" to AiProtocol.RESPONSES.id)
        assertTrue(runCatching { AiConnection.saved(settings, bad) }.isFailure)
        assertEquals(AiPreset.CUSTOM, AiConnection.draft(bad + ("apiKey" to "fixture")).endpoint.preset)
        assertEquals("$base/v1/chat/completions", AiConnection.saved(settings, emptyMap()).endpoint.url())
    }

    @Test fun unrecognizedHostsNeverAcquireAPresetOrCredential() {
        for (host in listOf("maas.qianwenaiapi.com.example.org", "testmaas.qianwenaiapi.com")) {
            assertEquals(AiPreset.CUSTOM, AiEndpoint.resolve("通义千问", "https://$host", model).preset)
        }
        for (bad in listOf("not a URL", "file:///tmp/test", "https://user:pwd@example.org", "https://example.org/#bad")) {
            assertTrue(runCatching { AiEndpoint.resolve("Custom", bad, "m") }.isFailure)
        }
    }
}

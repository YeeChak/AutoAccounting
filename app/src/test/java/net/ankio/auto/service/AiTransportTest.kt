package net.ankio.auto.service

import org.ezbook.server.ai.providers.BaseAIProvider
import org.junit.Assert.*
import org.junit.Test

class AiTransportTest {
    private class Provider : BaseAIProvider() {
        override val name = "test"
        override val apiUri = ""
        override val createKeyUri = ""
        override var model = "test"
        override suspend fun getAvailableModels() = emptyList<String>()
        override suspend fun request(system: String, user: String, image: String, onChunk: ((String) -> Unit)?) =
            error("no network")
        fun transport(image: String) = recognitionClient(image)
    }

    @Test fun reusesPoolWithSeparateVisionDeadline() {
        val text = Provider().transport("")
        val vision = Provider().transport("image")
        assertSame(text, Provider().transport(""))
        assertSame(vision, Provider().transport("another"))
        assertSame(text.connectionPool, vision.connectionPool)
        assertEquals(15_000, text.connectTimeoutMillis)
        assertEquals(300_000, text.readTimeoutMillis)
        assertEquals(5_000, vision.connectTimeoutMillis)
        assertEquals(30_000, vision.callTimeoutMillis)
    }
}

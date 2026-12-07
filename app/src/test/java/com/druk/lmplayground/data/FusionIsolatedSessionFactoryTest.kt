package com.druk.lmplayground.data

import com.druk.llamacpp.GenerationBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFailsWith
import org.junit.Test

class FusionIsolatedSessionFactoryTest {
    private class FakeProvider(override val fusionProviderIsRemote: Boolean) : FusionIsolatedSessionProvider {
        var calls = 0
        override fun createFusionSession(
            contextSize: Int, temperature: Float, topP: Float, repetitionPenalty: Float,
            topK: Int, minP: Float, seed: Int, thinkingBudget: Int,
            systemPrompt: String, kvCacheType: Int,
        ): GenerationBackend? {
            calls++
            return null
        }
    }

    @Test fun remoteProviderIsBlockedByDefaultBeforeCreatingSession() {
        val provider = FakeProvider(fusionProviderIsRemote = true)
        assertFailsWith<IllegalArgumentException> {
            FusionIsolatedSessionFactory().create(provider, "specialist")
        }
        assertEquals(0, provider.calls)
    }

    @Test fun remoteProviderRequiresExplicitEnablement() {
        val provider = FakeProvider(fusionProviderIsRemote = true)
        assertFailsWith<IllegalStateException> {
            FusionIsolatedSessionFactory(allowRemote = true).create(provider, "specialist")
        }
        assertEquals(1, provider.calls)
    }

    @Test fun blankSpecialistPromptIsRejected() {
        val provider = FakeProvider(fusionProviderIsRemote = false)
        assertFailsWith<IllegalArgumentException> {
            FusionIsolatedSessionFactory().create(provider, " ")
        }
        assertEquals(0, provider.calls)
    }

    @Test fun sessionSettingsRejectUnsafeContextAndThinkingBudgets() {
        assertFailsWith<IllegalArgumentException> { FusionSessionSettings(contextSize = 128) }
        assertFailsWith<IllegalArgumentException> {
            FusionSessionSettings(contextSize = 512, thinkingBudget = 513)
        }
    }
}

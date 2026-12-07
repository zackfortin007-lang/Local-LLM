package com.druk.lmplayground

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.druk.lmplayground.data.ConversationMetadata
import com.druk.lmplayground.data.FusionCampaignState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FusionConversationMetadataTest {

    @Test
    fun campaignStateRoundTripsWithoutLosingOtherFeatureMetadata() {
        val metadata = ConversationMetadata.parse("""{"webLinks":{"ref":"https://example.com"},"other":"keep"}""")
        val state = FusionCampaignState(campaignId = "campaign-42")

        val restored = ConversationMetadata.parse(
            metadata.putFusionCampaignState(state).toJson()
        )

        assertEquals("https://example.com", restored.getStringMap(ConversationMetadata.KEY_WEB_LINKS)["ref"])
        assertEquals("keep", restored.getString("other"))
        assertNotNull(restored.getFusionCampaignState())
        assertEquals("campaign-42", restored.getFusionCampaignState()?.campaignId)
    }

    @Test
    fun malformedCampaignPayloadDoesNotBreakOtherMetadata() {
        val metadata = ConversationMetadata.parse("""{"fusionCampaignV1":"not-json","other":"still-here"}""")
        assertEquals(null, metadata.getFusionCampaignState())
        assertEquals("still-here", metadata.getString("other"))
    }
}

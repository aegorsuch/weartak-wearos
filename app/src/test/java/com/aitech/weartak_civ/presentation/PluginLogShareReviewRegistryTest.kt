package com.aitech.weartak_civ.presentation

import android.app.Application
import android.os.Handler
import android.os.Looper
import com.aitech.weartak_civ.integration.plugin.PluginLogShareSessions
import com.aitech.weartak_civ.integration.plugin.PluginLogShareStaging
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class PluginLogShareReviewRegistryTest {
    @Test fun reviewCapabilityCanBeClaimedOnlyOnceAndDoesNotSend() {
        val staging = PluginLogShareStaging({ true }, Handler(Looper.getMainLooper()))
        try {
            staging.sessions.reserve("request")
            staging.sessions.staged("request", byteArrayOf(1))
            val entry = PluginLogShareReviewRegistry.Entry(staging, "request")
            PluginLogShareReviewRegistry.put("token", entry)
            assertSame(entry, PluginLogShareReviewRegistry.claim("token"))
            assertNull(PluginLogShareReviewRegistry.claim("token"))
            assertEquals(PluginLogShareSessions.State.REVIEWING, staging.sessions.status("request"))
            assertEquals(PluginLogShareStaging.Result.ACCEPTED, staging.cancel("request"))
        } finally {
            staging.close()
            PluginLogShareReviewRegistry.remove("token")
        }
    }

    @Test fun inactiveBindingCannotClaimReview() {
        val staging = PluginLogShareStaging({ false }, Handler(Looper.getMainLooper()))
        try {
            staging.sessions.reserve("request")
            staging.sessions.staged("request", byteArrayOf(1))
            PluginLogShareReviewRegistry.put("token", PluginLogShareReviewRegistry.Entry(staging, "request"))
            assertNull(PluginLogShareReviewRegistry.claim("token"))
            assertEquals(PluginLogShareSessions.State.READY, staging.sessions.status("request"))
        } finally {
            staging.close()
            PluginLogShareReviewRegistry.remove("token")
        }
    }
}

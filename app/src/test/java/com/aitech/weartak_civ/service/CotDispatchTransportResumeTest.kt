package com.aitech.weartak_civ.service

import com.aitech.weartak_civ.cot.CotMessageKind
import com.aitech.weartak_civ.cot.CotCompanionPayload
import com.aitech.weartak_civ.cot.CotOutboundMessage
import com.aitech.weartak_civ.cot.CotTestDispatch
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.WearTakApplication
import com.aitech.weartak_civ.integration.plugin.MoppPluginAvailability
import com.aitech.weartak_civ.integration.plugin.TrustedCommunityPlugin
import com.aitech.weartak_civ.presentation.MainActivity
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CotDispatchTransportResumeTest {
    @Test
    fun pliCapturedBeforeMoppLeaseLossIsRejectedBeforeTransportDispatch() = kotlinx.coroutines.runBlocking {
        val lease = Any()
        MoppPluginAvailability.acquire(lease)
        MoppPluginAvailability.activate(lease)
        try {
            val generation = MoppPluginAvailability.generation()
            val snapshot = mockk<DataRepository.PliSnapshot>()
            every { snapshot.moppGeneration } returns generation
            every { snapshot.reportingGeneration } returns 0L
            val repository = mockk<DataRepository>()
            every { repository.selfPliReportingState } returns kotlinx.coroutines.flow.flowOf(
                DataRepository.SelfPliReportingState(enabled = true, generation = 0L),
            )
            val service = CotDispatchService()
            CotDispatchService::class.java.getDeclaredField("dataRepository").apply {
                isAccessible = true
                set(service, repository)
            }
            val message = CotOutboundMessage("<event/>", CotMessageKind.PLI, CotCompanionPayload.Pli(snapshot))
            MoppPluginAvailability.release(lease)
            val method = CotDispatchService::class.java.getDeclaredMethod(
                "dispatch", CotOutboundMessage::class.java, CotTestDispatch::class.java,
                kotlin.coroutines.Continuation::class.java,
            ).apply { isAccessible = true }
            val accepted = kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn<Boolean> {
                method.invoke(service, message, null, it)
            }
            assertFalse(accepted)
        } finally {
            MoppPluginAvailability.release(lease)
        }
    }

    @Before
    fun setUp() {
        MainActivity.mainActivity = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        io.mockk.unmockkAll()
    }

    @Test
    fun routineTrafficDoesNotResumeDittoButEmergencyStillDoes() {
        val repository = mockk<DataRepository>(relaxed = true)
        every { repository.isCompanionConnected } returns kotlinx.coroutines.flow.MutableStateFlow(false)
        val app = mockk<WearTakApplication>(relaxed = true)
        every { app.pluginManager.connectionFor(TrustedCommunityPlugin.PACKAGE) } returns null
        val service = spyk(CotDispatchService())
        every { service.applicationContext } returns app
        CotDispatchService::class.java.getDeclaredField("dataRepository").apply {
            isAccessible = true
            set(service, repository)
        }

        service.resumeWatchTransportsForDispatch(CotMessageKind.PLI)
        verify(exactly = 0) { app.pluginManager.connectionFor(any()) }

        service.resumeWatchTransportsForDispatch(CotMessageKind.CHAT)
        service.resumeWatchTransportsForDispatch(CotMessageKind.EMERGENCY)
        verify(exactly = 1) { app.pluginManager.connectionFor(TrustedCommunityPlugin.PACKAGE) }
        service.resumeWatchTransportsForDispatch(CotMessageKind.MARKER)
    }

}

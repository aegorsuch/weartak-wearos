package com.aitech.weartak_civ.integration.plugin

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.aitech.weartak_civ.WearTakApplication
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class PluginPackageChangedReceiverTest {
    @Test fun lacePackageStateChangeInvalidatesAndRescansWithoutUnhiding() {
        val context = mockk<Context>()
        val app = mockk<WearTakApplication>()
        val manager = mockk<PluginManager>(relaxed = true)
        val repository = mockk<HostPluginRepository>(relaxed = true)
        every { context.applicationContext } returns app
        every { app.packageName } returns LacePluginPolicy.PRODUCTION_HOST
        every { app.pluginManager } returns manager
        every { app.pluginRepository } returns repository
        val receiver = PluginPackageChangedReceiver()
        receiver.onReceive(context, Intent(Intent.ACTION_PACKAGE_CHANGED).apply {
            data = Uri.parse("package:${LacePluginPolicy.PRODUCTION_PACKAGE}")
        })
        verify(exactly = 1) { manager.detachPackage(LacePluginPolicy.PRODUCTION_PACKAGE) }
        verify(exactly = 1) { manager.refreshBindings() }
        verify(exactly = 1) { repository.refresh() }
        verify(exactly = 0) { repository.onPackageChanged(any()) }
        receiver.onReceive(context, Intent(Intent.ACTION_PACKAGE_CHANGED).apply {
            data = Uri.parse("package:unrelated.plugin")
        })
        verify(exactly = 1) { manager.refreshBindings() }
    }
}

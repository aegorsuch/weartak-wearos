package com.aitech.weartak_civ.debug

import android.app.Application
import android.content.pm.PackageManager
import com.weartak.plugin.sdk.WearTakPluginContract
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DevPluginPermissionTest {
    @Test
    fun devDoesNotDeclareOrRequestPluginBindingPermission() {
        val context = RuntimeEnvironment.getApplication()
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
        )
        val permission = WearTakPluginContract.PERMISSION_BIND_PLUGIN
        assertFalse(info.permissions.orEmpty().any { it.name == permission })
        assertFalse(info.requestedPermissions.orEmpty().contains(permission))
    }
}

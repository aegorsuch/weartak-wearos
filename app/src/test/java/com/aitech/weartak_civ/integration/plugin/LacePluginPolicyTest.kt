package com.aitech.weartak_civ.integration.plugin

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LacePluginPolicyTest {
    private val signer = "a3ed63aa088d53fcd0b5e3f2dabeda4cf06775bbaa0b5d29e4d4a286a16d4830"

    @Test fun devRequiresExactHostPackageAndSigner() {
        fun allowed(host: String, plugin: String, matches: Boolean, digest: String) =
            LacePluginPolicy.approvedDevIdentity(host, plugin, matches, digest)
        assertTrue(allowed(LacePluginPolicy.DEV_HOST, LacePluginPolicy.DEV_PACKAGE, true, signer))
        assertFalse(allowed("com.weartak.wearos", LacePluginPolicy.DEV_PACKAGE, true, signer))
        assertFalse(allowed(LacePluginPolicy.DEV_HOST, LacePluginPolicy.PRODUCTION_PACKAGE, true, signer))
        assertFalse(allowed(LacePluginPolicy.DEV_HOST, LacePluginPolicy.DEV_PACKAGE, false, signer))
        assertFalse(allowed(LacePluginPolicy.DEV_HOST, LacePluginPolicy.DEV_PACKAGE, true, "wrong"))
    }

    @Test fun eachHostVariantSelectsExactlyOneLaceOwner() {
        assertTrue(LacePluginPolicy.isSelected("com.weartak.wearos", LacePluginPolicy.PRODUCTION_PACKAGE))
        assertFalse(LacePluginPolicy.isSelected("com.weartak.wearos", LacePluginPolicy.DEV_PACKAGE))
        assertTrue(LacePluginPolicy.isSelected(LacePluginPolicy.DEV_HOST, LacePluginPolicy.DEV_PACKAGE))
        assertFalse(LacePluginPolicy.isSelected(LacePluginPolicy.DEV_HOST, LacePluginPolicy.PRODUCTION_PACKAGE))
        assertFalse(LacePluginPolicy.isSelected("com.example.fixture", LacePluginPolicy.PRODUCTION_PACKAGE))
    }

    @Test fun installedDevPackageMustMatchHostAndPinnedCertificate() {
        val cert = requireNotNull(javaClass.classLoader!!.getResourceAsStream("weartak-dev-public-cert.der"))
            .use { it.readBytes() }
        val signatures = mockk<SigningInfo>()
        every { signatures.apkContentsSigners } returns arrayOf(Signature(cert))
        val info = PackageInfo().apply { signingInfo = signatures }
        val pm = mockk<PackageManager>()
        every { pm.checkSignatures(LacePluginPolicy.DEV_HOST, LacePluginPolicy.DEV_PACKAGE) } returns
            PackageManager.SIGNATURE_MATCH
        every { pm.getPackageInfo(LacePluginPolicy.DEV_PACKAGE, any<PackageManager.PackageInfoFlags>()) } returns info
        assertTrue(LacePluginPolicy.approvedDevPlugin(pm, LacePluginPolicy.DEV_HOST, LacePluginPolicy.DEV_PACKAGE))
        every { pm.checkSignatures(LacePluginPolicy.DEV_HOST, LacePluginPolicy.DEV_PACKAGE) } returns
            PackageManager.SIGNATURE_NO_MATCH
        assertFalse(LacePluginPolicy.approvedDevPlugin(pm, LacePluginPolicy.DEV_HOST, LacePluginPolicy.DEV_PACKAGE))
        every { pm.checkSignatures(LacePluginPolicy.DEV_HOST, LacePluginPolicy.DEV_PACKAGE) } returns
            PackageManager.SIGNATURE_MATCH
        every { signatures.apkContentsSigners } returns arrayOf(Signature(byteArrayOf(1, 2, 3)))
        assertFalse(LacePluginPolicy.approvedDevPlugin(pm, LacePluginPolicy.DEV_HOST, LacePluginPolicy.DEV_PACKAGE))
        every { signatures.apkContentsSigners } returns arrayOf(Signature(cert), Signature(cert))
        assertFalse(LacePluginPolicy.approvedDevPlugin(pm, LacePluginPolicy.DEV_HOST, LacePluginPolicy.DEV_PACKAGE))
    }
}

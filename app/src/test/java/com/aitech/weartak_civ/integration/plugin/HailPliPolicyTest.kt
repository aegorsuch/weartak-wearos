package com.aitech.weartak_civ.integration.plugin

import android.os.Bundle
import com.aitech.weartak_civ.data.DataRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HailPliPolicyTest {
    @Test fun onlyMatchingHostAndPluginChannelIsSelected() {
        assertEquals(HailPliPolicy.PACKAGE, HailPliPolicy.packageForHost("com.weartak.wearos"))
        assertEquals(HailPliPolicy.DEV_PACKAGE, HailPliPolicy.packageForHost(DevPluginPolicy.HOST))
        assertEquals(null, HailPliPolicy.packageForHost("org.example.host"))
        assertFalse(HailPliPolicy.isSelected(DevPluginPolicy.HOST, HailPliPolicy.PACKAGE))
        assertFalse(HailPliPolicy.isSelected("com.weartak.wearos", HailPliPolicy.DEV_PACKAGE))
        val signer = "a3ed63aa088d53fcd0b5e3f2dabeda4cf06775bbaa0b5d29e4d4a286a16d4830"
        assertTrue(DevPluginPolicy.approvedIdentity(DevPluginPolicy.HOST, HailPliPolicy.DEV_PACKAGE, true, signer))
        assertFalse(DevPluginPolicy.approvedIdentity(DevPluginPolicy.HOST, HailPliPolicy.DEV_PACKAGE, false, signer))
        assertFalse(DevPluginPolicy.approvedIdentity(DevPluginPolicy.HOST, HailPliPolicy.DEV_PACKAGE, true, "wrong"))
    }

    @Test fun policyMustMatchBothCurrentRestrictionsAndSnapshot() {
        val restrictions = Bundle()
        val unmanaged = DataRepository.ManagedHailServicePolicy(true, null)
        val enabled = DataRepository.ManagedHailServicePolicy(true, true)
        val disabled = DataRepository.ManagedHailServicePolicy(true, false)
        assertEquals(true, HailPliPolicy.policyMatches(restrictions, unmanaged, 0))
        assertFalse(HailPliPolicy.policyMatches(restrictions, enabled, 1))
        assertFalse(HailPliPolicy.policyMatches(restrictions, unmanaged, 1))
        assertFalse(HailPliPolicy.policyMatches(
            restrictions, DataRepository.ManagedHailServicePolicy(false, null), -1))
        restrictions.putBoolean("hail_service_enabled", false)
        assertEquals(true, HailPliPolicy.policyMatches(restrictions, disabled, 2))
        assertFalse(HailPliPolicy.policyMatches(restrictions, enabled, 1))
        assertFalse(HailPliPolicy.policyMatches(restrictions, unmanaged, 0))
        restrictions.putString("hail_service_enabled", "false")
        assertFalse(HailPliPolicy.policyMatches(restrictions, disabled, 2))
    }
}

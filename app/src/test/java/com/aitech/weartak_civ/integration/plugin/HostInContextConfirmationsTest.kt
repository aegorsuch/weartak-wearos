package com.aitech.weartak_civ.integration.plugin

import android.app.AlertDialog
import android.content.DialogInterface
import android.os.Looper
import android.os.SystemClock
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class HostInContextConfirmationsTest {
    @Test fun capabilityIsBoundToOwnerAndRequestAndCannotBeReminted() {
        val context = RuntimeEnvironment.getApplication()
        val owner = Any()
        try {
            assertTrue(HostInContextConfirmations.stage(context, owner, "request", "Delete", "Point",
                { true }, { HostCommandResult.Completed }))
            val first = HostInContextConfirmations.lookup(owner, "request") as HostInContextConfirmations.Lookup.Ready
            val second = HostInContextConfirmations.lookup(owner, "request") as HostInContextConfirmations.Lookup.Ready
            assertEquals(first, second)
            assertTrue(first.intent.isActivity)
            assertTrue(first.intent.isImmutable)
            assertTrue(first.expiresAt > SystemClock.elapsedRealtime())
            assertEquals(HostInContextConfirmations.Lookup.NotFound, HostInContextConfirmations.lookup(Any(), "request"))
            assertFalse(HostInContextConfirmations.stage(context, owner, "request", "Other", "Other",
                { true }, { HostCommandResult.Completed }))
            ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
            assertEquals(HostInContextConfirmations.Lookup.Expired, HostInContextConfirmations.lookup(owner, "request"))
        } finally {
            HostInContextConfirmations.cancelOwner(owner)
        }
        assertEquals(HostInContextConfirmations.Lookup.NotFound, HostInContextConfirmations.lookup(owner, "request"))
    }

    @Test fun closingOwnerRevokesOnlyItsOwnCapabilities() {
        val context = RuntimeEnvironment.getApplication()
        val owner = Any()
        val other = Any()
        try {
            assertTrue(HostInContextConfirmations.stage(context, owner, "same", "Alert", "Details",
                { true }, { HostCommandResult.Completed }))
            assertTrue(HostInContextConfirmations.stage(context, other, "same", "Alert", "Details",
                { true }, { HostCommandResult.Completed }))
            val first = HostInContextConfirmations.lookup(owner, "same") as HostInContextConfirmations.Lookup.Ready
            val second = HostInContextConfirmations.lookup(other, "same") as HostInContextConfirmations.Lookup.Ready
            assertNotEquals(first.intent, second.intent)
            HostInContextConfirmations.cancelOwner(owner)
            assertEquals(HostInContextConfirmations.Lookup.NotFound, HostInContextConfirmations.lookup(owner, "same"))
            assertEquals(second, HostInContextConfirmations.lookup(other, "same"))
        } finally {
            HostInContextConfirmations.cancelOwner(owner)
            HostInContextConfirmations.cancelOwner(other)
        }
    }

    @Test fun onlyHostDialogApprovalExecutesAndConsumesRequest() {
        val context = RuntimeEnvironment.getApplication()
        val owner = Any()
        val executed = CountDownLatch(1)
        try {
            assertTrue(HostInContextConfirmations.stage(context, owner, "approve", "Delete", "Point",
                { true }, { executed.countDown(); HostCommandResult.Completed }))
            val ready = HostInContextConfirmations.lookup(owner, "approve") as HostInContextConfirmations.Lookup.Ready
            val intent = shadowOf(ready.intent).savedIntent
            val activity = Robolectric.buildActivity(HostInContextConfirmationActivity::class.java, intent)
                .setup().get()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            var dialog: AlertDialog? = null
            while (dialog == null && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                dialog = ShadowAlertDialog.getLatestAlertDialog()
                if (dialog == null) Thread.sleep(10)
            }
            assertNotNull(dialog)
            assertEquals(1L, executed.count)
            assertEquals(HostInContextConfirmations.Lookup.Consumed, HostInContextConfirmations.lookup(owner, "approve"))
            requireNotNull(dialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(executed.await(5, TimeUnit.SECONDS))
            assertTrue(activity.isFinishing)
            assertEquals(HostInContextConfirmations.Lookup.Consumed, HostInContextConfirmations.lookup(owner, "approve"))
        } finally {
            HostInContextConfirmations.cancelOwner(owner)
        }
    }

    @Test fun staleRequestCannotOpenConfirmationOrExecute() {
        val context = RuntimeEnvironment.getApplication()
        val owner = Any()
        var executed = false
        try {
            assertTrue(HostInContextConfirmations.stage(context, owner, "stale", "Delete", "Point",
                { false }, { executed = true; HostCommandResult.Completed }))
            val ready = HostInContextConfirmations.lookup(owner, "stale") as HostInContextConfirmations.Lookup.Ready
            val activity = Robolectric.buildActivity(HostInContextConfirmationActivity::class.java,
                shadowOf(ready.intent).savedIntent).setup().get()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!activity.isFinishing && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                if (!activity.isFinishing) Thread.sleep(10)
            }
            assertTrue(activity.isFinishing)
            assertFalse(executed)
            assertEquals(HostInContextConfirmations.Lookup.Consumed, HostInContextConfirmations.lookup(owner, "stale"))
        } finally {
            HostInContextConfirmations.cancelOwner(owner)
        }
    }
}

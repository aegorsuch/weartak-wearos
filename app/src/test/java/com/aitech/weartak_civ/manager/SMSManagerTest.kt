package com.aitech.weartak_civ.manager

import com.aitech.weartak_civ.data.DataRepository.SmsNumber
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SMSManagerTest {
    @Test fun reportsSubmittedAndFailedRecipients() {
        val attempted = mutableListOf<String>()
        val failures = mutableListOf<String>()
        val result = SMSManager.submitToRecipients(
            listOf(SmsNumber(" one "), SmsNumber(" "), SmsNumber("two"), SmsNumber("three")),
            eligible = { true },
            send = {
                attempted.add(it)
                if (it == "two") throw IllegalStateException()
                true
            },
            onFailure = { number, _ -> failures.add(number) },
        )
        assertEquals(listOf("one", "two", "three"), attempted)
        assertEquals(listOf("two"), failures)
        assertEquals(SMSManager.Companion.SubmissionResult(2, 1, false), result)
    }

    @Test fun stopsWhenDisabledBetweenRecipients() {
        var active = true
        val attempted = mutableListOf<String>()
        val result = SMSManager.submitToRecipients(
            listOf(SmsNumber("one"), SmsNumber("two")),
            eligible = { active },
            send = {
                attempted.add(it)
                active = false
                true
            },
            onFailure = { _, error -> throw error },
        )
        assertEquals(listOf("one"), attempted)
        assertEquals(SMSManager.Companion.SubmissionResult(1, 0, true), result)
    }

    @Test fun stopsIfDisabledDuringPreparation() {
        var active = true
        val result = SMSManager.submitToRecipients(
            listOf(SmsNumber("one"), SmsNumber("two")),
            eligible = { active },
            send = {
                active = false
                false
            },
            onFailure = { _, error -> throw error },
        )
        assertEquals(SMSManager.Companion.SubmissionResult(0, 0, true), result)
    }
}

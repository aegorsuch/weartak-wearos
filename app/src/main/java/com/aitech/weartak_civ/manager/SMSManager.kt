/*
 * Copyright (C) 2024-2025, Ascent Integrated Tech.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * Licensed under the GNU General Public License, version 3 only.
 * See the LICENSE file in the repository root for the full license text.
 */

package com.aitech.weartak_civ.manager

import android.telephony.SmsManager
import android.util.Log
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.presentation.MainActivity.Constants.callsign
import com.aitech.weartak_civ.presentation.MainActivity.Constants.dataRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SMSManager {

    companion object {
        internal data class SubmissionResult(val submitted: Int, val failed: Int, val interrupted: Boolean)

        val TAG = "WearTAK-" + SMSManager::class.java.simpleName
        private val ioScope = CoroutineScope(Dispatchers.IO)
        val smsManager = SmsManager.getDefault()

        fun sendSMSMessage(
            numbers: List<DataRepository.SmsNumber>,
            description: String,
            eligible: () -> Boolean = { true },
            redactLogs: Boolean = false,
        ) {
            ioScope.launch(Dispatchers.IO) {
                sendNow(numbers, description, eligible, redactLogs)
            }
        }

        internal suspend fun sendTestSMSMessage(
            numbers: List<DataRepository.SmsNumber>,
            description: String,
            eligible: () -> Boolean,
        ): SubmissionResult = withContext(Dispatchers.IO) {
            sendNow(numbers, description, eligible, redactLogs = true)
        }

        private fun sendNow(
            numbers: List<DataRepository.SmsNumber>,
            description: String,
            eligible: () -> Boolean,
            redactLogs: Boolean,
        ): SubmissionResult {
            if (!eligible()) return SubmissionResult(0, 0, true)
            val loc = dataRepository.latestLocation.value
            val locMsg = if (loc == null) "Location: Not Available"
                else "Location: https://maps.google.com/?q=${loc.latitude},${loc.longitude}"
            val altMsg = if (loc == null) "Altitude: Not Available" else "Altitude: ${loc.altitude}"
            val messageBody = buildString {
                appendLine("Emergency Alert!")
                appendLine("Description: $description")
                appendLine("Callsign: $callsign")
                appendLine(locMsg)
                append(altMsg)
            }
            if (!redactLogs) Log.d(TAG, "Sending alert: $messageBody")
            return submitToRecipients(numbers, eligible, send = { number ->
                val messageParts = smsManager.divideMessage(messageBody)
                Log.d(TAG, "messageParts.size: ${messageParts.size}")
                if (!eligible()) false else {
                    if (!redactLogs) Log.d(TAG, "Message sent to: $number")
                    smsManager.sendMultipartTextMessage(number, null, messageParts, null, null)
                    true
                }
            }, onFailure = { number, error ->
                if (redactLogs) Log.e(TAG, "Failed to send test alert SMS: ${error.javaClass.simpleName}")
                else Log.e(TAG, "ERROR: Failed to send message to: $number w/ error: ${error.message}", error)
            })
        }

        internal fun submitToRecipients(
            numbers: List<DataRepository.SmsNumber>,
            eligible: () -> Boolean,
            send: (String) -> Boolean,
            onFailure: (String, Exception) -> Unit,
        ): SubmissionResult {
            var submitted = 0
            var failed = 0
            for (number in numbers.map { it.telephoneNumber.trim() }.filter { it.isNotEmpty() }) {
                if (!eligible()) return SubmissionResult(submitted, failed, true)
                try {
                    if (!send(number)) return SubmissionResult(submitted, failed, true)
                    submitted++
                } catch (error: Exception) {
                    failed++
                    onFailure(number, error)
                }
            }
            return SubmissionResult(submitted, failed, false)
        }
    }
}
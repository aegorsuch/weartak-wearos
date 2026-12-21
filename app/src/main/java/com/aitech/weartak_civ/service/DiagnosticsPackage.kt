package com.aitech.weartak_civ.service

import java.io.OutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal object DiagnosticsPackage {
    fun pluginLogBytes(log: ByteArray): ByteArray {
        val output = LimitedPackageBuffer()
        val manifest = """
            <MissionPackageManifest version="2">
              <Configuration>
                <Parameter name="uid" value="${UUID.randomUUID()}"/>
                <Parameter name="name" value="WearTAK plugin diagnostics"/>
                <Parameter name="onReceiveImport" value="false"/>
                <Parameter name="onReceiveDelete" value="false"/>
              </Configuration>
              <Contents>
                <Content zipEntry="FILES/plugin-log.txt" ignore="false"><Parameter name="isCOT" value="false"/></Content>
              </Contents>
            </MissionPackageManifest>
        """.trimIndent()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("MANIFEST/manifest.xml"))
            zip.write(manifest.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("FILES/plugin-log.txt"))
            zip.write(log)
            zip.closeEntry()
        }
        return output.toByteArray()
    }

    suspend fun bytes(
        positionLog: PositionLog,
        diagnostics: AppDiagnostics,
        bonded: BondedLocationDiagnostics? = null,
    ): ByteArray {
        val output = LimitedPackageBuffer()
        write(output, positionLog, diagnostics, bonded)
        return output.toByteArray()
    }

    suspend fun write(
        output: OutputStream,
        positionLog: PositionLog,
        diagnostics: AppDiagnostics,
        bonded: BondedLocationDiagnostics? = null,
    ) {
        val events = if (bonded == null) diagnostics.exportJson() else null
        val packageId = UUID.randomUUID().toString()
        val contents = if (bonded == null) """
                <Content zipEntry="FILES/positions.csv" ignore="false"><Parameter name="isCOT" value="false"/></Content>
                <Content zipEntry="FILES/diagnostics.json" ignore="false"><Parameter name="isCOT" value="false"/></Content>
        """.trimIndent() else """
                <Content zipEntry="FILES/log.json" ignore="false"><Parameter name="isCOT" value="false"/></Content>
        """.trimIndent()
        val manifest = """
            <MissionPackageManifest version="2">
              <Configuration>
                <Parameter name="uid" value="$packageId"/>
                <Parameter name="name" value="WearTAK diagnostics"/>
                <Parameter name="onReceiveImport" value="false"/>
                <Parameter name="onReceiveDelete" value="false"/>
              </Configuration>
              <Contents>
                $contents
                <Content zipEntry="FILES/README.txt" ignore="false"><Parameter name="isCOT" value="false"/></Content>
              </Contents>
            </MissionPackageManifest>
        """.trimIndent()
        ZipOutputStream(output).use { zip ->
            fun writeEntry(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            writeEntry("MANIFEST/manifest.xml", manifest)
            if (bonded == null) {
                zip.putNextEntry(ZipEntry("FILES/positions.csv"))
                positionLog.export(zip.writer(Charsets.UTF_8))
                zip.closeEntry()
                writeEntry("FILES/diagnostics.json", requireNotNull(events))
            } else {
                zip.putNextEntry(ZipEntry("FILES/log.json"))
                CombinedDiagnosticsLog.write(zip, positionLog, diagnostics, bonded)
                zip.closeEntry()
            }
            writeEntry("FILES/README.txt", """
                Sensitive location history. Limit distribution.
                device_id is the resource callsign captured with the fix; unavailable means it was not known.
                device_uid is the stable WearTAK CoT UID and is retained for technical correlation.
                Accuracy is Android Location.accuracy: estimated 68% horizontal radius in metres.
                Empty accuracy means unavailable. bearer is unknown unless a handoff was observed,
                or none when a newly generated fix is known never to have been selected or sent.
                Disposition describes observed handoffs, not receipt; untracked routes remain unknown.
                never_sent is limited to newly generated fixes rejected before selection for reporting.
                sent_immediately means a first-attempt handoff within one reporting interval of the fix and before another PLI.
                buffered_sent_later means a later attempt or a handoff after that interval or another PLI.
                These classifications do not prove how long a transport buffered a message.
                untracked_offers lists plugin/companion offers, not successful transmission.
                A blank route status means no result was observed. Relay status is unknown because
                the app has no telemetry that proves a position traversed another node.
                TAK_SERVER and MULTICAST socket_written mean a socket write succeeded.
                write_unconfirmed means no successful write was observed; partial writes are possible.
                SITX api_accepted means its WebSocket accepted the message into its queue.
                Route attempt counts are observed submissions; pending means no completion was observed,
                not necessarily that work is still in flight. Pre-accounting attempts are not counted.
                These handoffs do not confirm receipt. Plugin and companion routes are not tracked.
                Only active Android location callbacks are recorded; abrupt termination can lose queued fixes.
                Position log incomplete: ${positionLog.storageFailed.value}.
                Incomplete logs suppress never_sent because missing events may change the result.
                Position logging is opt-in and retention is bounded.
            """.trimIndent())
        }
    }

    private class LimitedPackageBuffer : ByteArrayOutputStream() {
        override fun write(value: Int) {
            checkCapacity(1)
            super.write(value)
        }

        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            checkCapacity(length)
            super.write(bytes, offset, length)
        }

        private fun checkCapacity(length: Int) {
            if (length > com.aitech.weartak_civ.data.takserver.MAX_DATA_PACKAGE_BYTES - size())
                throw IOException("Diagnostics package exceeds upload size limit")
        }
    }
}

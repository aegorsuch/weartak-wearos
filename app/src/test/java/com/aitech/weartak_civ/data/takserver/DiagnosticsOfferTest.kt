package com.aitech.weartak_civ.data.takserver

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

@RunWith(RobolectricTestRunner::class)
class DiagnosticsOfferTest {
    private val hash = "a".repeat(64)

    @Test fun serverOfferTargetsRecipientAndCorrelatesReceipt() {
        val url = "https://tak.example:8443/Marti/sync/content?hash=$hash".toHttpUrl()
        val xml = TakDataPackageRequest.buildDiagnosticsOffer(
            "recipient<&", "sender", "test", url, hash, 42, "request", 1_700_000_000_000,
        )
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))
        assertEquals("recipient<&", document.getElementsByTagName("dest").item(0)
            .attributes.getNamedItem("uid").nodeValue)
        val offer = TakDataPackageRequest.parse(xml)
        assertEquals("sender", offer.senderUid)
        assertEquals("request", offer.ackUid)
        assertEquals(hash, offer.sha256)
        val acknowledgement = TakDataPackageRequest.PackageAcknowledgement.parse(
            requireNotNull(offer.acknowledgement("recipient", 1_700_000_000_000, true)),
        )
        assertEquals("request", acknowledgement.uid)
        assertEquals("recipient", acknowledgement.senderUid)
        assertEquals(hash, acknowledgement.sha256)
        assertEquals(true, acknowledgement.success)
    }

    @Test fun localOfferIncludesOnlySelectedRecipientAndValidTransferUrl() {
        val url = "http://192.168.10.8:45678/getfile?file=synthetic-token".toHttpUrl()
        val xml = TakDataPackageRequest.buildDiagnosticsOffer(
            "recipient", "sender", "test", url, hash, 42, "request", 1_700_000_000_000,
        )
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))
        assertEquals(1, document.getElementsByTagName("dest").length)
        assertEquals("recipient", document.getElementsByTagName("dest").item(0)
            .attributes.getNamedItem("uid").nodeValue)
        assertEquals(url.toString(), document.getElementsByTagName("fileshare").item(0)
            .attributes.getNamedItem("senderUrl").nodeValue)
        assertThrows(IllegalArgumentException::class.java) {
            TakDataPackageRequest.buildDiagnosticsOffer(
                "recipient", "sender", "test", "http://192.168.10.8/other".toHttpUrl(),
                hash, 42, "request", 1_700_000_000_000,
            )
        }
    }
}

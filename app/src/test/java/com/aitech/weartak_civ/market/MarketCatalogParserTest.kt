package com.aitech.weartak_civ.market

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Key
import java.security.KeyFactorySpi
import java.security.PrivateKey
import java.security.Provider
import java.security.PublicKey
import java.security.Security
import java.security.Signature
import java.security.SignatureSpi
import java.security.spec.KeySpec

@RunWith(RobolectricTestRunner::class)
class MarketCatalogParserTest {
    private val hostPackage = "com.aitech.weartak_civ"

    @Test
    fun acceptsSignedCommunityReleaseAndNormalizesHashes() {
        val keys = newKeyPair()
        val catalog = parse(signedPluginCatalog(pluginRecord(), keys), keys)

        assertEquals(1, catalog.plugins.size)
        assertEquals(MarketPublisherType.COMMUNITY, catalog.plugins.single().publisherType)
        assertTrue(catalog.plugins.single().apkSha256.matches(Regex("[0-9a-f]{64}")))
    }

    @Test
    fun acceptsSchemaV2ForWearTakCivUsingItsTargetRange() {
        val keys = newKeyPair()
        val record = pluginRecordV2(
            JSONArray()
                .put(target("weartak-wearos", JSONArray().put("civ"), 10, 20))
                .put(target("weartak-tracker", JSONArray().put("mil"), 900, 1000)),
        )

        val plugin = parse(signedV2PluginCatalog(record, keys), keys).plugins.single()

        assertEquals(10L, plugin.minHostVersionCode)
        assertEquals(20L, plugin.maxHostVersionCode)
        assertEquals(
            MarketInstallState.INCOMPATIBLE,
            MarketSecurityPolicy.installState(plugin, hostPackage, 9, null, null, false),
        )
        assertEquals(
            MarketInstallState.INSTALL,
            MarketSecurityPolicy.installState(plugin, hostPackage, 10, null, null, false),
        )
        assertEquals(
            MarketInstallState.INCOMPATIBLE,
            MarketSecurityPolicy.installState(plugin, hostPackage, 21, null, null, false),
        )
    }

    @Test
    fun acceptsUnboundedSchemaV2TargetOnNewerHostVersions() {
        val keys = newKeyPair()
        val record = pluginRecordV2(
            JSONArray().put(target("weartak-wearos", JSONArray().put("civ"), 590)),
        )
        val plugin = parse(signedV2PluginCatalog(record, keys), keys).plugins.single()

        assertEquals(null, plugin.maxHostVersionCode)
        assertEquals(
            MarketInstallState.INCOMPATIBLE,
            MarketSecurityPolicy.installState(plugin, hostPackage, 589, null, null, false),
        )
        listOf(590L, 592L, 5901247L).forEach { hostVersion ->
            assertEquals(
                MarketInstallState.INSTALL,
                MarketSecurityPolicy.installState(plugin, hostPackage, hostVersion, null, null, false),
            )
        }
    }

    @Test
    fun filtersOtherProductsAndUnsupportedEditions() {
        val keys = newKeyPair()
        val trackerOnly = pluginRecordV2(
            JSONArray().put(target("weartak-tracker", JSONArray().put("civ"))),
        )
        val milOnly = pluginRecordV2(
            JSONArray().put(target("weartak-wearos", JSONArray().put("mil"))),
        )

        assertTrue(parse(signedV2PluginCatalog(trackerOnly, keys), keys).plugins.isEmpty())
        assertTrue(parse(signedV2PluginCatalog(milOnly, keys), keys).plugins.isEmpty())
    }

    @Test
    fun rejectsMalformedSchemaV2Targets() {
        val keys = newKeyPair()
        val missingTargets = pluginRecordV2(JSONArray()).apply { remove("targets") }
        val duplicateProduct = pluginRecordV2(
            JSONArray()
                .put(target("weartak-wearos", JSONArray().put("civ")))
                .put(target("weartak-wearos", JSONArray().put("mil"))),
        )
        val unknownProduct = pluginRecordV2(
            JSONArray().put(target("weartak-companion", JSONArray().put("civ"))),
        )
        val missingProduct = target("weartak-wearos", JSONArray().put("civ")).apply {
            remove("productId")
        }
        val missingProductId = pluginRecordV2(JSONArray().put(missingProduct))
        val unknownEdition = pluginRecordV2(
            JSONArray().put(target("weartak-wearos", JSONArray().put("civilian"))),
        )
        val invalidRange = pluginRecordV2(
            JSONArray().put(target("weartak-wearos", JSONArray().put("civ"), 20, 10)),
        )
        val missingMax = target("weartak-wearos", JSONArray().put("civ")).apply {
            remove("maxHostVersionCode")
        }
        val incompleteRange = pluginRecordV2(JSONArray().put(missingMax))
        val emptyEditions = pluginRecordV2(
            JSONArray().put(target("weartak-wearos", JSONArray())),
        )
        val unknownTargetField = pluginRecordV2(
            JSONArray().put(target("weartak-wearos", JSONArray().put("civ")).put("extra", true)),
        )
        val legacyMinOnly = pluginRecordV2(
            JSONArray().put(target("weartak-wearos", JSONArray().put("civ"))),
        ).put("minHostVersionCode", 10)
        val legacyMaxOnly = pluginRecordV2(
            JSONArray().put(target("weartak-wearos", JSONArray().put("civ"))),
        ).put("maxHostVersionCode", JSONObject.NULL)
        val legacyRange = pluginRecordV2(
            JSONArray().put(target("weartak-wearos", JSONArray().put("civ"))),
        ).put("minHostVersionCode", 10).put("maxHostVersionCode", JSONObject.NULL)

        listOf(
            missingTargets,
            duplicateProduct,
            unknownProduct,
            missingProductId,
            unknownEdition,
            invalidRange,
            incompleteRange,
            emptyEditions,
            unknownTargetField,
            legacyMinOnly,
            legacyMaxOnly,
            legacyRange,
        ).forEach { record ->
            assertThrows(MarketCatalogException::class.java) {
                parse(signedV2PluginCatalog(record, keys), keys)
            }
        }
    }

    @Test
    fun rejectsCatalogSignedByUnexpectedKey() {
        val keys = newKeyPair()
        assertThrows(MarketCatalogException::class.java) {
            parse(signedPluginCatalog(pluginRecord(), keys), newKeyPair())
        }
    }

    @Test
    fun bypassesPlatformKeyFactoryEvenWhenItAdvertisesEdDsaFirst() =
        acceptsWithConflictingProvider("KeyFactory", RejectingKeyFactory::class.java.name, "Ed25519", "EdDSA")

    @Test
    fun bypassesPlatformSignatureEvenWhenItAdvertisesEdDsaFirst() =
        acceptsWithConflictingProvider("Signature", RejectingSignature::class.java.name, "Ed25519", "NONEwithEdDSA")

    private fun acceptsWithConflictingProvider(service: String, implementation: String, vararg algorithms: String) {
        val keys = newKeyPair()
        val envelope = signedPluginCatalog(pluginRecord(), keys)
        val provider = object : Provider("ConflictingMarketProvider", 1.0, "Rejects platform EdDSA lookup") {
            init {
                algorithms.forEach { put("$service.$it", implementation) }
            }
        }
        assertEquals(1, Security.insertProviderAt(provider, 1))
        try {
            assertEquals(1, parse(envelope, keys).plugins.size)
        } finally {
            Security.removeProvider(provider.name)
        }
    }

    class RejectingKeyFactory : KeyFactorySpi() {
        override fun engineGeneratePublic(keySpec: KeySpec): PublicKey =
            throw AssertionError("Platform key factory must not decode Market keys")
        override fun engineGeneratePrivate(keySpec: KeySpec): PrivateKey = throw AssertionError()
        override fun <T : KeySpec> engineGetKeySpec(key: Key, keySpec: Class<T>): T = throw AssertionError()
        override fun engineTranslateKey(key: Key): Key = throw AssertionError()
    }

    class RejectingSignature : SignatureSpi() {
        override fun engineInitVerify(publicKey: PublicKey) {
            throw AssertionError("Platform signature must not verify Market catalogs")
        }
        override fun engineInitSign(privateKey: PrivateKey) { throw AssertionError() }
        override fun engineUpdate(value: Byte) { throw AssertionError() }
        override fun engineUpdate(bytes: ByteArray, offset: Int, length: Int) { throw AssertionError() }
        override fun engineSign(): ByteArray = throw AssertionError()
        override fun engineVerify(signature: ByteArray): Boolean = throw AssertionError()
        override fun engineSetParameter(parameter: String, value: Any) { throw AssertionError() }
        override fun engineGetParameter(parameter: String): Any = throw AssertionError()
    }

    @Test
    fun rejectsCommunityEntryTargetingWearTakHost() {
        val keys = newKeyPair()
        val record = pluginRecord().apply {
            put("packageName", hostPackage)
            put("hostUpdate", true)
        }
        assertThrows(MarketCatalogException::class.java) {
            parse(signedPluginCatalog(record, keys), keys)
        }
    }

    @Test
    fun acceptsOfficialHostUpdateEntry() {
        val keys = newKeyPair()
        val record = pluginRecord().apply {
            put("publisherType", "official")
            put("packageName", hostPackage)
            put("hostUpdate", true)
        }
        val catalog = parse(signedPluginCatalog(record, keys), keys)

        assertEquals(hostPackage, catalog.plugins.single().packageName)
        assertTrue(catalog.plugins.single().hostUpdate)
    }

    @Test
    fun renamedHostIgnoresLegacyV1HostUpdateButKeepsPlugins() {
        val keys = newKeyPair()
        val host = legacyHostRecord()
        val plugin = pluginRecord()
        val envelope = signedEnvelope(
            JSONObject().put("schemaVersion", 1).put("plugins", JSONArray().put(host).put(plugin)),
            keys,
        )

        for (renamed in listOf("com.weartak.wearos", "com.weartak.wearos.dev")) {
            val catalog = parse(envelope, keys, renamed)
            assertEquals(listOf("org.example.weartak.weather"), catalog.plugins.map { it.packageName })
            assertFalse(catalog.plugins.single().hostUpdate)
        }
        val legacyCatalog = parse(envelope, keys)
        assertEquals(2, legacyCatalog.plugins.size)
        assertTrue(legacyCatalog.plugins.single { it.packageName == hostPackage }.hostUpdate)
    }

    @Test
    fun renamedHostRejectsInvalidOrDisguisedLegacyHostRecords() {
        val keys = newKeyPair()
        val invalid = listOf(
            legacyHostRecord().put("publisherType", "community"),
            legacyHostRecord().put("hostUpdate", false),
            legacyHostRecord().put("apkUrl", "http://example.org/host.apk"),
            legacyHostRecord().put("signerSha256", "invalid"),
            legacyHostRecord().put("versionCode", 0),
        )
        for (record in invalid) {
            assertThrows(MarketCatalogException::class.java) {
                parse(signedPluginCatalog(record, keys), keys, "com.weartak.wearos")
            }
        }
        assertThrows(MarketCatalogException::class.java) {
            parse(signedPluginCatalog(legacyHostRecord(), keys), newKeyPair(), "com.weartak.wearos")
        }
        assertThrows(MarketCatalogException::class.java) {
            parse(signedPluginCatalog(legacyHostRecord(), keys), keys, "org.example.other")
        }
    }

    @Test
    fun renamedHostRejectsDuplicateIdentifiersIncludingIgnoredHost() {
        val keys = newKeyPair()
        for (duplicate in listOf(
            pluginRecord().put("id", "weartak"),
            legacyHostRecord().put("id", "second-host"),
        )) {
            val payload = JSONObject().put("schemaVersion", 1)
                .put("plugins", JSONArray().put(legacyHostRecord()).put(duplicate))
            assertThrows(MarketCatalogException::class.java) {
                parse(signedEnvelope(payload, keys), keys, "com.weartak.wearos")
            }
        }
    }

    @Test
    fun renamedHostRejectsUnknownOrV2MismatchedHostUpdates() {
        val keys = newKeyPair()
        assertThrows(MarketCatalogException::class.java) {
            parse(signedPluginCatalog(
                legacyHostRecord().put("packageName", "org.example.other"),
                keys,
            ), keys, "com.weartak.wearos")
        }
        val v2 = pluginRecordV2(JSONArray().put(target("weartak-wearos", JSONArray().put("civ"))))
            .put("publisherType", "official").put("packageName", hostPackage).put("hostUpdate", true)
        assertThrows(MarketCatalogException::class.java) {
            parse(signedV2PluginCatalog(v2, keys), keys, "com.weartak.wearos")
        }
    }

    @Test
    fun renamedHostAcceptsItsOwnOfficialHostUpdate() {
        val keys = newKeyPair()
        val record = legacyHostRecord().put("packageName", "com.weartak.wearos")
        val catalog = parse(signedPluginCatalog(record, keys), keys, "com.weartak.wearos")
        assertEquals("com.weartak.wearos", catalog.plugins.single().packageName)
        assertTrue(catalog.plugins.single().hostUpdate)
    }

    @Test
    fun rejectsDuplicateDevHostPackages() {
        val keys = newKeyPair()
        val first = devHostRecord()
        val duplicate = devHostRecord().put("id", "another-host")
        assertThrows(MarketCatalogException::class.java) {
            parse(catalogOf(keys, first, duplicate), keys, devHost)
        }
    }

    @Test
    fun legacyAndOtherHostUpdatesCoexistWithoutBecomingInstallable() {
        val keys = newKeyPair()
        val legacy = legacyHostRecord()
        val dev = devHostRecord().put("id", "weartak-dev")
        val release = legacyHostRecord().put("packageName", "com.weartak.wearos").put("id", "weartak-release")
        val envelope = catalogOf(keys, legacy, dev, release, pluginRecord())

        assertEquals(listOf(devHost, "org.example.weartak.weather"),
            parse(envelope, keys, devHost).plugins.map { it.packageName })
        assertEquals(listOf(hostPackage, "org.example.weartak.weather"),
            parse(envelope, keys, hostPackage).plugins.map { it.packageName })
        assertEquals(listOf("com.weartak.wearos", "org.example.weartak.weather"),
            parse(envelope, keys, "com.weartak.wearos").plugins.map { it.packageName })
    }

    @Test
    fun rejectsUnofficialOtherHost() {
        val keys = newKeyPair()
        assertThrows(MarketCatalogException::class.java) {
            parse(catalogOf(keys, devHostRecord().put("publisherType", "community")),
                keys, "com.weartak.wearos")
        }
    }

    @Test
    fun rejectsOfficialHostUpdateForAnotherApplication() {
        val keys = newKeyPair()
        val record = pluginRecord().apply {
            put("publisherType", "official")
            put("hostUpdate", true)
        }
        assertThrows(MarketCatalogException::class.java) {
            parse(signedPluginCatalog(record, keys), keys)
        }
    }

    @Test
    fun rejectsHttpArtifactUrlsAndDuplicatePackages() {
        val keys = newKeyPair()
        val insecure = pluginRecord().put("apkUrl", "http://plugins.example/release.apk")
        assertThrows(MarketCatalogException::class.java) {
            parse(signedPluginCatalog(insecure, keys), keys)
        }

        val duplicate = JSONObject()
            .put("schemaVersion", 1)
            .put("plugins", JSONArray().put(pluginRecord()).put(pluginRecord().put("id", "other")))
        assertThrows(MarketCatalogException::class.java) {
            parse(signedEnvelope(duplicate, keys), keys)
        }
    }

    @Test
    fun buildConfigurationIsDisabledWithoutBothValues() {
        assertFalse(MarketConfiguration("", "").isConfigured)
        assertFalse(MarketConfiguration("https://catalog.example/index.json", "").isConfigured)
        assertTrue(MarketConfiguration("https://catalog.example/index.json", "public-key").isConfigured)
    }

    private fun parse(
        envelope: ByteArray,
        keys: KeyPair,
        host: String = hostPackage,
    ) =
        MarketCatalogParser.parse(
            envelopeBytes = envelope,
            publicKeyBase64 = Base64.encodeToString(keys.public.encoded, Base64.NO_WRAP),
            hostPackage = host,
        )

    private val devHost = "com.weartak.wearos.dev"

    private fun devHostRecord() = legacyHostRecord()
        .put("packageName", devHost)

    private fun catalogOf(keys: KeyPair, vararg records: JSONObject): ByteArray =
        signedEnvelope(JSONObject().put("schemaVersion", 1)
            .put("plugins", JSONArray().apply { records.forEach { put(it) } }), keys)

    private fun signedPluginCatalog(payload: JSONObject, keys: KeyPair): ByteArray =
        signedEnvelope(JSONObject().put("schemaVersion", 1).put("plugins", JSONArray().put(payload)), keys)

    private fun signedV2PluginCatalog(payload: JSONObject, keys: KeyPair): ByteArray =
        signedEnvelope(JSONObject().put("schemaVersion", 2).put("plugins", JSONArray().put(payload)), keys)

    private fun signedEnvelope(payload: JSONObject, keys: KeyPair): ByteArray {
        val bytes = payload.toString().toByteArray(Charsets.UTF_8)
        val signer = Signature.getInstance("Ed25519")
        signer.initSign(keys.private)
        signer.update(bytes)
        return JSONObject()
            .put("payload", Base64.encodeToString(bytes, Base64.NO_WRAP))
            .put("signature", Base64.encodeToString(signer.sign(), Base64.NO_WRAP))
            .toString()
            .toByteArray(Charsets.UTF_8)
    }

    private fun newKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    private fun pluginRecordV2(targets: JSONArray) = pluginRecord().apply {
        remove("minHostVersionCode")
        remove("maxHostVersionCode")
        put("targets", targets)
    }

    private fun legacyHostRecord() = pluginRecord()
        .put("id", "weartak")
        .put("packageName", hostPackage)
        .put("publisherType", "official")
        .put("hostUpdate", true)

    private fun target(
        productId: String,
        editionIds: JSONArray,
        minHostVersionCode: Long = 1,
        maxHostVersionCode: Any = JSONObject.NULL,
    ) = JSONObject()
        .put("productId", productId)
        .put("editionIds", editionIds)
        .put("minHostVersionCode", minHostVersionCode)
        .put("maxHostVersionCode", maxHostVersionCode)

    private fun pluginRecord() = JSONObject()
        .put("id", "community-weather")
        .put("name", "Weather")
        .put("description", "Field weather plugin")
        .put("publisher", "Community Maintainers")
        .put("publisherType", "community")
        .put("packageName", "org.example.weartak.weather")
        .put("versionName", "1.2.0")
        .put("versionCode", 12)
        .put("minHostVersionCode", 5840000)
        .put("maxHostVersionCode", JSONObject.NULL)
        .put("apkUrl", "https://releases.example/weather.apk")
        .put("apkSha256", "A".repeat(64))
        .put("signerSha256", "B".repeat(64))
        .put("sourceUrl", "https://github.com/example/weather")
        .put("hostUpdate", false)
}

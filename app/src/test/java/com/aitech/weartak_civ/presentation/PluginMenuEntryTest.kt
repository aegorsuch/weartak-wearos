package com.aitech.weartak_civ.presentation

import com.aitech.weartak_civ.integration.plugin.MoppPluginAvailability
import com.aitech.weartak_civ.integration.plugin.PluginLoadingStatus
import com.aitech.weartak_civ.integration.plugin.PluginUI
import com.aitech.weartak_civ.data.MoppStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PluginMenuEntryTest {
    @Test
    fun builtInTitlesUseDevSuffixOnlyForDevHost() {
        for (title in listOf("WearTAK Companion", "Commands", "TAKwerx Market", "Data Sync", "OpenVPN", "DART", "FALCON")) {
            assertEquals("$title Dev", builtInMenuTitle(title, "com.weartak.wearos.dev"))
            assertEquals(title, builtInMenuTitle(title, "com.weartak.wearos"))
            assertEquals("$title Dev", builtInMenuTitle("$title Dev", "com.weartak.wearos.dev"))
        }
    }

    @Test
    fun crmMenuTitlesDistinguishReleaseAndDev() {
        assertEquals("CRM", PluginMenuEntry.Installed(pluginUi("com.weartak.plugin.crm", "Ignored")).title)
        assertEquals("CRM Dev", PluginMenuEntry.Installed(pluginUi("com.weartak.plugin.crm.dev", "Ignored")).title)
    }

    @Test
    fun handlerMenuTitlesDistinguishReleaseAndDev() {
        assertEquals("Handler", PluginMenuEntry.Installed(pluginUi("com.weartak.plugin.handler", "Ignored")).title)
        assertEquals("Handler Dev", PluginMenuEntry.Installed(pluginUi("com.weartak.plugin.handler.dev", "Ignored")).title)
    }

    @Test
    fun pluginMenuShowsInstalledMatchingChannelAndKeepsThirdPartyPlugins() {
        val release = pluginUi("com.weartak.plugin.example", "Release")
        val dev = pluginUi("com.weartak.plugin.example.dev", "Dev")
        val thirdParty = pluginUi("org.example.telemetry", "Telemetry")
        val legacyRelease = pluginUi("com.aitech.weartak.openvpn", "OpenVPN")
        val legacyDev = pluginUi("com.aitech.weartak.openvpn.dev", "OpenVPN Dev")
        val notInstalled = pluginUi("org.example.absent", "Absent")
            .copy(loadingStatus = PluginLoadingStatus.NOT_INSTALLED)
        val plugins = listOf(release, dev, thirdParty, legacyRelease, legacyDev, notInstalled)

        assertEquals(listOf(dev, thirdParty, legacyDev), plugins.forPluginMenu("com.weartak.wearos.dev"))
        assertEquals(listOf(release, thirdParty, legacyRelease), plugins.forPluginMenu("com.weartak.wearos"))
    }

    @Test
    fun uninstalledPluginPlaceholdersAreHiddenButInstalledDetectorsRemain() {
        val entries = listOf(
            PluginMenuEntry.BuiltIn(BuiltInPlugin.DART, "DART"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.FALCON, "FALCON"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.EVERYWHERE_COMMS, "Everywhere"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.COMMANDS, "Commands"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.OPENVPN, "OpenVPN"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.SENSOR_MANAGER, "Sensor Manager"),
        )
        val installed = listOf(pluginUi("com.weartak.plugin.dart", "DART"),
            pluginUi("com.aitech.weartak.openvpn", "OpenVPN"))
        assertEquals(listOf(entries[0], entries[3], entries[4]), entries.withoutUninstalledPlaceholders(installed))
        assertEquals(listOf(entries[3]), entries.withoutUninstalledPlaceholders(emptyList()))
    }

    @Test
    fun openVpnMenuUsesOnlyPackageMatchingHostChannel() {
        val entry = PluginMenuEntry.BuiltIn(BuiltInPlugin.OPENVPN, "OpenVPN")
        val release = pluginUi("release-openvpn", "OpenVPN")
            .copy(packageName = "com.aitech.weartak.openvpn")
        val dev = pluginUi("dev-openvpn", "OpenVPN Dev")
            .copy(packageName = "com.aitech.weartak.openvpn.dev")

        assertEquals(listOf(entry), listOf(entry).withoutUninstalledPlaceholders(listOf(release), "com.weartak.wearos"))
        assertEquals(listOf(entry), listOf(entry).withoutUninstalledPlaceholders(listOf(dev), "com.weartak.wearos.dev"))
        assertEquals(emptyList<PluginMenuEntry>(),
            listOf(entry).withoutUninstalledPlaceholders(listOf(dev), "com.weartak.wearos"))
        assertEquals(emptyList<PluginMenuEntry>(),
            listOf(entry).withoutUninstalledPlaceholders(listOf(release), "com.weartak.wearos.dev"))
        assertEquals(emptyList<PluginMenuEntry>(),
            listOf(release).installedPluginMenuEntries("com.weartak.wearos"))
        assertEquals(emptyList<PluginMenuEntry>(),
            listOf(dev).installedPluginMenuEntries("com.weartak.wearos.dev"))
    }

    @Test
    fun devAudioDetectorsUseBuiltInMenuEntriesWithoutDuplicates() {
        val entries = listOf(
            PluginMenuEntry.BuiltIn(BuiltInPlugin.DART, "DART Dev"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.FALCON, "FALCON Dev"),
        )
        val plugins = listOf(
            pluginUi("dart", "Dart Dev").copy(packageName = "com.weartak.plugin.dart.dev"),
            pluginUi("falcon", "Falcon Dev").copy(packageName = "com.weartak.plugin.falcon.dev"),
        )
        assertEquals(entries, entries.withoutUninstalledPlaceholders(plugins, "com.weartak.wearos.dev"))
        assertEquals(emptyList<PluginMenuEntry>(), plugins.installedPluginMenuEntries("com.weartak.wearos.dev"))
        assertEquals(emptyList<PluginMenuEntry>(), entries.withoutUninstalledPlaceholders(plugins, "com.weartak.wearos"))
    }

    @Test
    fun sortsBuiltInsAndInstalledPluginsTogetherIgnoringCase() {
        val entries = listOf(
            PluginMenuEntry.BuiltIn(BuiltInPlugin.SOMEWEAR_LABS, "Somewear Labs"),
            installed("zulu", "zulu"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.DITTO, "Ditto"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.EVERYWHERE_COMMS, "Everywhere Comms"),
            installed("alpha", "alpha"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.SENSOR_MANAGER, "Sensor Manager"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.COMMANDS, "Commands"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.COMPANION, "Companion Plugin"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.FALCON, "FALCON"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.DART, "DART"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.DATA_SYNC, "Data Sync"),
            installed("com.weartak.plugin.crm", "CRM"),
            PluginMenuEntry.Market("TAKwerx Market"),
            installed("com.weartak.plugin.mopp", "MOPP"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.OPENVPN, "OpenVPN"),
        )

        assertEquals(
            listOf("alpha", "Commands", "Companion Plugin", "CRM", "DART", "Data Sync", "Ditto", "Everywhere Comms", "FALCON", "MOPP", "OpenVPN", "Sensor Manager", "Somewear Labs", "TAKwerx Market", "zulu"),
            entries.alphabetizedPluginEntries().map { it.title },
        )
        assertEquals("Somewear Labs", entries.first().title)
    }

    @Test
    fun duplicateNamesRetainDistinctKeysAndStableOrder() {
        val entries = listOf(
            PluginMenuEntry.BuiltIn(BuiltInPlugin.DITTO, "Ditto"),
            installed("DITTO", "DITTO"),
            installed("another-ditto", "ditto"),
        )

        val sorted = entries.alphabetizedPluginEntries()
        assertEquals(entries, sorted)
        assertEquals(3, sorted.map { it.key }.distinct().size)
    }

    @Test
    fun handlesEmptyList() {
        assertEquals(emptyList<PluginMenuEntry>(), emptyList<PluginMenuEntry>().alphabetizedPluginEntries())
    }

    @Test
    fun removesSomewearPlaceholderWhenPackageAbsent() {
        val entries = listOf(
            PluginMenuEntry.BuiltIn(BuiltInPlugin.SOMEWEAR_LABS, "Somewear Labs"),
            installed("org.example.telemetry", "Telemetry"),
        )

        assertEquals(entries.drop(1), entries.withoutSomewearPlaceholder())
    }

    @Test
    fun unloadedSomewearPackageReplacesOnlyItsPlaceholder() {
        val somewear = pluginUi("other-declared-id", "Somewear").copy(
            packageName = "com.weartak.plugin.somewearlabs",
            isLoaded = false,
            isEnabled = false,
        )
        val entries = listOf(
            PluginMenuEntry.BuiltIn(BuiltInPlugin.SOMEWEAR_LABS, "Somewear Labs"),
            PluginMenuEntry.BuiltIn(BuiltInPlugin.EVERYWHERE_COMMS, "Everywhere Comms"),
            PluginMenuEntry.Installed(somewear),
            installed("org.example.telemetry", "Telemetry"),
        )

        assertEquals(entries.drop(1), entries.withoutSomewearPlaceholder())
    }

    @Test
    fun removesOnlyPlaceholderAndPreservesUnrelatedSomewearNameOrDeclaredId() {
        val entries = listOf(
            PluginMenuEntry.BuiltIn(BuiltInPlugin.SOMEWEAR_LABS, "Somewear Labs"),
            PluginMenuEntry.Installed(
                pluginUi("com.weartak.plugin.somewearlabs", "Somewear").copy(
                    packageName = "com.weartak.plugin.somewearlabs.other",
                ),
            ),
        )

        assertEquals(entries.drop(1), entries.withoutSomewearPlaceholder())
    }

    @Test
    fun installedPluginsKeepPluginProvidedIdentityAndDisplayName() {
        val entries = listOf(
            pluginUi("org.example.telemetry", "Telemetry"),
            pluginUi("org.example.fieldtools", "Field Tools"),
        ).installedPluginMenuEntries()

        assertEquals(listOf("Telemetry", "Field Tools"), entries.map { it.title })
        assertEquals(
            listOf("org.example.telemetry", "org.example.fieldtools"),
            entries.map { (it as PluginMenuEntry.Installed).plugin.pluginId },
        )
    }

    @Test
    fun audioDetectorsUseLegacyEntriesWithoutDuplicatingInstalledPackages() {
        for ((kind, packageName) in listOf(
            BuiltInPlugin.DART to "com.weartak.plugin.dart",
            BuiltInPlugin.FALCON to "com.weartak.plugin.falcon",
        )) {
            val detector = pluginUi("different-declared-id", "WearTAK detector").copy(
                packageName = packageName,
                isLoaded = false,
                isEnabled = false,
            )
            val unrelated = pluginUi(packageName, kind.name).copy(packageName = "org.example.other")
            val entries = (listOf(PluginMenuEntry.BuiltIn(kind, kind.name)) +
                listOf(detector, unrelated).installedPluginMenuEntries()).alphabetizedPluginEntries()

            assertEquals(2, entries.size)
            assertEquals("builtin:${kind.name}", entries.first().key)
            assertEquals(unrelated, (entries.last() as PluginMenuEntry.Installed).plugin)
            assertEquals(1, listOf(detector.copy(isEnabled = true, isLoaded = true), unrelated)
                .installedPluginMenuEntries().size)
        }
    }

    @Test
    fun handlerSortsByItsShortMenuNameWithoutRenamingOtherPackages() {
        val handler = pluginUi("handler-id", "WearTAK Handler")
            .copy(packageName = "com.weartak.plugin.handler")
        val other = pluginUi("com.weartak.plugin.handler", "WearTAK Handler")
            .copy(packageName = "org.example.handler")
        val entries = listOf(other, pluginUi("mopp", "MOPP"), handler)
            .installedPluginMenuEntries().alphabetizedPluginEntries()

        assertEquals(listOf("Handler", "MOPP", "WearTAK Handler"), entries.map { it.title })
        assertEquals("installed:handler-id", entries.first().key)
    }

    @Test
    fun crmUsesLegacyMenuTitleOnlyForCrmPackage() {
        val crm = pluginUi("crm-id", "WearTAK CRM").copy(packageName = "com.weartak.plugin.crm")
        val other = pluginUi("com.weartak.plugin.crm", "WearTAK CRM")
            .copy(packageName = "org.example.crm")
        assertEquals(listOf("CRM", "WearTAK CRM"),
            listOf(crm, other).installedPluginMenuEntries().map { it.title })
    }

    @Test
    fun hostedRouteEncodesArbitraryPluginId() {
        assertEquals(
            "plugin_main_ui/org.example.field%2Ftools",
            hostedPluginMainUiRoute("org.example.field/tools"),
        )
    }

    @Test
    fun moppExistsOnlyAsInstalledPluginAndUsesNormalPluginRoute() {
        assertEquals(false, BuiltInPlugin.entries.any { it.name == "MOPP" })
        assertEquals(emptyList<PluginMenuEntry>(), emptyList<PluginUI>().installedPluginMenuEntries())
        val entries = listOf(pluginUi("com.weartak.plugin.mopp", "MOPP")).installedPluginMenuEntries()
        assertEquals(1, entries.size)
        assertEquals("installed:com.weartak.plugin.mopp", entries.single().key)
        assertEquals("plugin_main_ui/com.weartak.plugin.mopp", hostedPluginMainUiRoute(
            (entries.single() as PluginMenuEntry.Installed).plugin.pluginId,
        ))
    }

    @Test
    fun moppSubtitleUsesCurrentStatusWithoutChangingManifestFallback() {
        val plugin = pluginUi("com.weartak.plugin.mopp", "MOPP")
            .copy(packageName = MoppPluginAvailability.PACKAGE, menuSubtitle = "Protective posture")
        assertEquals("Protective posture", plugin.menuLabel(null, "None"))
        assertEquals(
            listOf("None", "MOPP0", "MOPP1", "MOPP2", "MOPP3", "MOPP4"),
            MoppStatus.entries.map { plugin.menuLabel(it, "None") },
        )
        assertEquals("Aucun", plugin.menuLabel(MoppStatus.NONE, "Aucun"))
        assertEquals("Protective posture", plugin.menuLabel)
    }

    @Test
    fun subtitleOverrideMatchesExactPackageNotTitleOrPluginId() {
        val plugin = pluginUi("com.weartak.plugin.mopp", "MOPP")
            .copy(packageName = "com.weartak.plugin.mopp.other", menuSubtitle = "Other status")
        assertEquals("Other status", plugin.menuLabel(MoppStatus.LEVEL_2, "None"))
        assertEquals(null, plugin.copy(pluginId = "com.weartak.plugin.gotenna").menuLabel(MoppStatus.NONE, "None"))
        assertEquals("MOPP2", plugin.copy(packageName = MoppPluginAvailability.PACKAGE, pluginId = "other-id")
            .menuLabel(MoppStatus.LEVEL_2, "None"))
    }

    @Test
    fun oppositeChannelMoppKeepsManifestSubtitle() {
        val oppositePackage = if (MoppPluginAvailability.PACKAGE == "com.weartak.plugin.mopp.dev")
            "com.weartak.plugin.mopp" else "com.weartak.plugin.mopp.dev"
        val plugin = pluginUi("com.weartak.plugin.mopp", "MOPP")
            .copy(packageName = oppositePackage, menuSubtitle = "Protective posture")
        assertEquals("Protective posture", plugin.menuLabel(MoppStatus.LEVEL_2, "None"))
    }

    @Test
    fun dittoSubtitleRequiresLoadedExactPackageAndFallsBackWhenUnknown() {
        val plugin = pluginUi("id", "Ditto").copy(
            packageName = "com.weartak.plugin.ditto", isLoaded = true)
        assertEquals("Community PDL", plugin.dittoMenuLabel("Community PDL", "fallback"))
        assertEquals("Private PDL", plugin.dittoMenuLabel("Private PDL", "fallback"))
        assertEquals("fallback", plugin.dittoMenuLabel(null, "fallback"))
        assertEquals("fallback", plugin.copy(isLoaded = false).dittoMenuLabel("Private PDL", "fallback"))
        assertEquals("fallback", plugin.copy(packageName = "com.weartak.plugin.ditto.other")
            .dittoMenuLabel("Private PDL", "fallback"))
    }

    private fun installed(id: String, title: String) = PluginMenuEntry.Installed(
        pluginUi(id, title),
    )

    private fun pluginUi(id: String, title: String) = PluginUI(
        icon = null,
        title = title,
        desc = "",
        loadingStatus = PluginLoadingStatus.NOT_LOADED,
        pluginId = id,
        versionName = "",
        packageName = id,
    )
}

package com.aitech.weartak_civ.integration.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PluginUiModelsTest {
    private fun plugin(status: PluginLoadingStatus, subtitle: String?) = PluginUI(
        icon = null,
        title = "Sample",
        desc = "",
        loadingStatus = status,
        pluginId = "sample",
        versionName = "1",
        packageName = "com.weartak.plugin.sample",
        isLoaded = status == PluginLoadingStatus.LOADED,
        menuSubtitle = subtitle,
    )

    @Test
    fun subtitleOverridesOnlyMenuLabelForEveryLoadingStatus() {
        for (status in PluginLoadingStatus.entries) {
            val original = plugin(status, null)
            val overridden = original.copy(menuSubtitle = "Unfunded Request")

            assertEquals("Unfunded Request", overridden.menuLabel)
            assertEquals(original, overridden.copy(menuSubtitle = null))
            assertEquals(status, overridden.loadingStatus)
            assertEquals(original.isLoaded, overridden.isLoaded)
        }
    }

    @Test
    fun missingOrBlankSubtitlePreservesEveryLoadingStatusLabel() {
        for (status in PluginLoadingStatus.entries) {
            for (subtitle in listOf(null, "", " \n\t ")) {
                assertEquals(status.toString(), plugin(status, subtitle).menuLabel)
            }
        }
    }

    @Test
    fun jumpmasterDevHidesSubtitleWithoutChangingReleaseOrOtherPlugins() {
        for (status in PluginLoadingStatus.entries) {
            val jumpmaster = plugin(status, "Jump status").copy(
                packageName = "com.weartak.plugin.jumpmaster.dev",
            )
            assertNull(jumpmaster.menuLabel)
            assertEquals("Jump status", jumpmaster.copy(packageName = "com.weartak.plugin.jumpmaster").menuLabel)
            assertEquals("Jump status", jumpmaster.copy(packageName = "org.example.jumpmaster.dev").menuLabel)
        }
    }

    @Test
    fun selectedPluginsHideSubtitlesInBothChannels() {
        for (name in listOf("omniblast", "takcad", "uastool")) {
            for (suffix in listOf("", ".dev")) {
                for (status in PluginLoadingStatus.entries) {
                    val plugin = plugin(status, "Plugin subtitle").copy(
                        packageName = "com.weartak.plugin.$name$suffix",
                    )
                    assertNull(plugin.menuLabel)
                    assertEquals("Plugin subtitle", plugin.copy(packageName = "org.example.$name$suffix").menuLabel)
                }
            }
        }
    }

    @Test
    fun goTennaAndTakCadHideOnlyMenuSubtitleForEveryLoadingStatus() {
        for (id in listOf("com.weartak.plugin.gotenna", "com.weartak.plugin.gotenna.dev", "com.weartak.plugin.takcad")) {
            for (status in PluginLoadingStatus.entries) {
                for (subtitle in listOf(null, "Plugin subtitle")) {
                    val plugin = plugin(status, subtitle).copy(
                        pluginId = id,
                        title = if (id.startsWith("com.weartak.plugin.gotenna")) "goTenna" else "TAK CAD",
                        desc = "Plugin description",
                    )

                    assertNull(plugin.menuLabel)
                    assertEquals("Plugin description", plugin.desc)
                    assertEquals(subtitle, plugin.menuSubtitle)
                    assertEquals(status, plugin.loadingStatus)
                    assertEquals(status == PluginLoadingStatus.LOADED, plugin.isLoaded)
                }
            }
        }
        assertEquals(
            "Plugin subtitle",
            plugin(PluginLoadingStatus.LOADED, "Plugin subtitle").copy(
                pluginId = "com.weartak.plugin.gotenna.dev.other",
            ).menuLabel,
        )
    }
}

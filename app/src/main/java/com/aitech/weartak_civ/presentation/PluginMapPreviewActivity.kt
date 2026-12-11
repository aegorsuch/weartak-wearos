package com.aitech.weartak_civ.presentation

import android.content.Intent

class PluginMapPreviewActivity : MapActivity() {
    internal override fun readPreviewPlugin(intent: Intent): String? =
        intent.getStringExtra(MapActivity.EXTRA_PLUGIN_MAP_PREVIEW)
}

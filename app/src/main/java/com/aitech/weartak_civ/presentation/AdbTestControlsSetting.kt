package com.aitech.weartak_civ.presentation

import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.service.AdbTestControls
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@Composable
internal fun AdbTestControlsSetting() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember(context) { mutableStateOf(AdbTestControls.isAvailable(context)) }
    var changing by remember(context) { mutableStateOf(false) }
    WearTAKToggleChip(
        title = stringResource(R.string.adb_test_controls),
        description = stringResource(R.string.adb_test_controls_description),
        checkedLive = enabled,
        enabled = !changing,
        onCheckedChange = { value ->
            changing = true
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    AdbTestControls.setEnabled(context, value)
                    enabled = AdbTestControls.isAvailable(context)
                } catch (error: RuntimeException) {
                    enabled = AdbTestControls.isAvailable(context)
                    Log.e("WearTAK-AdbTest", "Failed to change test control setting", error)
                    Toast.makeText(context, R.string.adb_test_controls_failed, Toast.LENGTH_LONG).show()
                } finally {
                    changing = false
                }
            }
        }
    )
}

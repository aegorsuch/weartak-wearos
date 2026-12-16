package com.aitech.weartak_civ.presentation

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.IconButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import com.aitech.weartak_civ.R
import com.aitech.weartak_civ.data.DataRepository

internal fun isValidSmsNumber(value: String): Boolean {
    val number = value.trim()
    return number.any { it in '0'..'9' } && number.all { it in '0'..'9' || it in "+ -()." }
}

@Composable
internal fun SmsRecipientsPage(
    numbers: List<DataRepository.SmsNumber>,
    navController: NavController,
    onRemove: (Int) -> Unit,
    onEdit: (Int) -> Unit,
    onAdd: () -> Unit,
) {
    WearTAKPageWithBackArrow(
        title = stringResource(R.string.sms_recipients),
        columnContent = {
            if (numbers.isEmpty()) item { Text(stringResource(R.string.sms_no_numbers)) }
            items(numbers.size) { index ->
                SmsRecipientRow(
                    number = numbers[index].telephoneNumber,
                    onEdit = { onEdit(index) },
                    onRemove = { onRemove(index) },
                )
            }
        },
        navController = navController,
        titleAction = {
            WearTAKTitleAddButton(
                contentDescription = stringResource(R.string.sms_add_number),
                onClick = onAdd,
            )
        }
    )
}

@Composable
internal fun SmsRecipientRow(number: String, onEdit: () -> Unit, onRemove: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Chip(
            onClick = onEdit,
            label = { Text(number, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            contentPadding = PaddingValues(horizontal = 4.dp),
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.sms_remove_number, number))
        }
    }
}

@Composable
internal fun SmsAlertControl(
    enabled: Boolean,
    numbers: List<DataRepository.SmsNumber>,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    WearTAKSplitToggleChip(
        title = stringResource(R.string.send_sms_over_alerts),
        label = if (enabled) numbers.joinToString(", ") { it.telephoneNumber }
            .ifEmpty { stringResource(R.string.unit_none) } else null,
        checked = enabled,
        onCheckedChange = onToggle,
        onClick = onClick,
        modifier = Modifier.testTag("settings_sms_alerts"),
        singleLineTitle = true,
    )
}

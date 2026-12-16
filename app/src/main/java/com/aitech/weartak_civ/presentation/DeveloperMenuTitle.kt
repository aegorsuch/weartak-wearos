package com.aitech.weartak_civ.presentation

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.LocalContentColor
import androidx.wear.compose.material.MaterialTheme

@Composable
internal fun DeveloperMenuTitle(
    title: String,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.body1,
) {
    val style = textStyle.copy(
        fontSize = 14.sp,
        color = LocalContentColor.current,
        lineHeight = TextUnit.Unspecified,
    )
    BasicText(
        text = title,
        modifier = modifier,
        style = style,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        autoSize = if (LocalDensity.current.fontScale <= 1f) DeveloperTitleAutoSize else null,
    )
}

private object DeveloperTitleAutoSize : TextAutoSize {
    override fun equals(other: Any?) = this === other
    override fun hashCode() = javaClass.hashCode()

    override fun TextAutoSizeLayoutScope.getFontSize(
        constraints: Constraints,
        text: AnnotatedString,
    ): TextUnit {
        for (halfPoints in 28 downTo 20) {
            val size = (halfPoints / 2f).sp
            val result = performLayout(constraints, text, size)
            if (result.lineCount == 1 && !result.hasVisualOverflow) return size
        }
        return 12.sp
    }
}

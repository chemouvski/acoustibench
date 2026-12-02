package com.acoustibench.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.ProvideTextStyle
import com.pico.spatial.ui.design.Text

internal object AcoustiColors {
    val Primary = Color(0xFF38BDF8)
    val OnPrimary = Color(0xFF041523)
    val PrimaryContainer = Color(0xFF0C4A6E)
    val PrimaryTextAccent = Color(0xFF7DD3FC)
    val Secondary = Color(0xFF34D399)
    val SecondaryContainer = Color(0xFF065F46)
    val Tertiary = Color(0xFFFBBF24)
    val Background = Color(0xFF0B1120)
    val OnBackground = Color(0xFFE2E8F0)
    val Surface = Color(0xFF111827)
    val OnSurface = Color(0xFFF1F5F9)
    val SurfaceVariant = Color(0xFF1E293B)
    val OnSurfaceVariant = Color(0xFFCBD5E1)
    val Error = Color(0xFFF87171)
    val Outline = Color(0xFF475569)

    val ChipUnselectedBg = Color(0xFF243247)
    val ChipUnselectedBorder = Color(0xFF64748B)
    val ChipUnselectedText = Color(0xFFF1F5F9)
    val ChipSelectedBg = Color(0xFF38BDF8)
    val ChipSelectedBorder = Color(0xFF7DD3FC)
    val ChipSelectedText = Color(0xFF041523)

    val ButtonOutlinedBg = Color(0xFF243247)
    val ButtonOutlinedBorder = Color(0xFF64748B)
    val ButtonDisabledBg = Color(0xFF182234)
    val ButtonDisabledBorder = Color(0xFF3B4A61)
    val ButtonDisabledText = Color(0xFF94A3B8)
}

@Composable
internal fun AcoustiText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = AcoustiColors.OnSurface,
    style: TextStyle = PicoTheme.typography.bodySmall,
) {
    ProvideTextStyle(style) {
        Text(text, modifier, color)
    }
}

@Composable
internal fun AcoustiPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val bgColor = if (enabled) AcoustiColors.ChipSelectedBg else AcoustiColors.ButtonDisabledBg
    val borderColor = if (enabled) AcoustiColors.ChipSelectedBorder else AcoustiColors.ButtonDisabledBorder
    val textColor = if (enabled) AcoustiColors.ChipSelectedText else AcoustiColors.ButtonDisabledText
    AcoustiPillButton(
        text = text,
        onClick = onClick,
        backgroundColor = bgColor,
        borderColor = borderColor,
        borderWidth = 1.dp,
        textColor = textColor,
        cornerRadius = 10.dp,
        horizontalPadding = 14.dp,
        verticalPadding = 8.dp,
        modifier = modifier,
        enabled = enabled,
    )
}

@Composable
internal fun AcoustiOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val bgColor = if (enabled) AcoustiColors.ButtonOutlinedBg else AcoustiColors.ButtonDisabledBg
    val borderColor = if (enabled) AcoustiColors.ButtonOutlinedBorder else AcoustiColors.ButtonDisabledBorder
    val textColor = if (enabled) AcoustiColors.OnSurface else AcoustiColors.ButtonDisabledText
    AcoustiPillButton(
        text = text,
        onClick = onClick,
        backgroundColor = bgColor,
        borderColor = borderColor,
        borderWidth = 1.dp,
        textColor = textColor,
        cornerRadius = 10.dp,
        horizontalPadding = 12.dp,
        verticalPadding = 8.dp,
        modifier = modifier,
        enabled = enabled,
    )
}

@Composable
internal fun AcoustiTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(8.dp)
    val textColor = if (enabled) AcoustiColors.PrimaryTextAccent else AcoustiColors.ButtonDisabledText
    Box(
        modifier =
            modifier
                .clip(shape)
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        AcoustiText(
            text = text,
            color = textColor,
            style = PicoTheme.typography.labelMedium,
        )
    }
}

@Composable
internal fun AcoustiSelectableChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val bgColor =
        when {
            !enabled -> AcoustiColors.ButtonDisabledBg
            selected -> AcoustiColors.ChipSelectedBg
            else -> AcoustiColors.ChipUnselectedBg
        }
    val borderColor =
        when {
            !enabled -> AcoustiColors.ButtonDisabledBorder
            selected -> AcoustiColors.ChipSelectedBorder
            else -> AcoustiColors.ChipUnselectedBorder
        }
    val textColor =
        when {
            !enabled -> AcoustiColors.ButtonDisabledText
            selected -> AcoustiColors.ChipSelectedText
            else -> AcoustiColors.ChipUnselectedText
        }
    AcoustiPillButton(
        text = text,
        onClick = onClick,
        backgroundColor = bgColor,
        borderColor = borderColor,
        borderWidth = if (selected && enabled) 1.5.dp else 1.dp,
        textColor = textColor,
        cornerRadius = 20.dp,
        horizontalPadding = 12.dp,
        verticalPadding = 7.dp,
        modifier = modifier,
        enabled = enabled,
    )
}

@Composable
internal fun AcoustiActionChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val bgColor = if (enabled) AcoustiColors.ChipUnselectedBg else AcoustiColors.ButtonDisabledBg
    val borderColor = if (enabled) AcoustiColors.Primary else AcoustiColors.ButtonDisabledBorder
    val textColor = if (enabled) AcoustiColors.ChipUnselectedText else AcoustiColors.ButtonDisabledText
    AcoustiPillButton(
        text = text,
        onClick = onClick,
        backgroundColor = bgColor,
        borderColor = borderColor,
        borderWidth = 1.dp,
        textColor = textColor,
        cornerRadius = 20.dp,
        horizontalPadding = 12.dp,
        verticalPadding = 7.dp,
        modifier = modifier,
        enabled = enabled,
    )
}

@Composable
private fun AcoustiPillButton(
    text: String,
    onClick: () -> Unit,
    backgroundColor: Color,
    borderColor: Color,
    borderWidth: Dp,
    textColor: Color,
    cornerRadius: Dp,
    horizontalPadding: Dp,
    verticalPadding: Dp,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier =
            modifier
                .clip(shape)
                .background(backgroundColor, shape)
                .border(borderWidth, borderColor, shape)
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        contentAlignment = Alignment.Center,
    ) {
        AcoustiText(
            text = text,
            color = textColor,
            style = PicoTheme.typography.labelMedium,
        )
    }
}

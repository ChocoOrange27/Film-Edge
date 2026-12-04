package io.github.chocoorange27.filmedge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.chocoorange27.filmedge.ui.theme.FilmEdgeColors
import io.github.chocoorange27.filmedge.ui.theme.TabularNumberStyle

/**
 * The darkroom's shared widgets. Every colour comes from [FilmEdgeColors], so
 * no default Material purple can reach the screen.
 */
object StudioWidgets {

    val PanelShape = RoundedCornerShape(10.dp)
    val ControlShape = RoundedCornerShape(6.dp)
    val PillShape = RoundedCornerShape(999.dp)
}

/** A section heading in the control drawer. */
@Composable
fun SectionLabel(text: String, trailing: String? = null, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = FilmEdgeColors.TextSecondary)
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelSmall, color = FilmEdgeColors.Muted)
        }
    }
}

/** A muted explanatory line under a control. */
@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = FilmEdgeColors.Muted,
        modifier = modifier.padding(top = 6.dp),
    )
}

/** A raised panel with the darkroom's hairline border. */
@Composable
fun DarkPanel(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(StudioWidgets.PanelShape)
            .background(FilmEdgeColors.PanelRaised)
            .border(1.dp, FilmEdgeColors.Line, StudioWidgets.PanelShape),
    ) { content() }
}

/** The visual variants the studio's buttons use. */
enum class StudioButtonKind { Primary, Secondary, Quiet }

/**
 * A darkroom button. [Primary] is the warm copper export action; the others
 * stay on the panel colours.
 */
@Composable
fun StudioButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    kind: StudioButtonKind = StudioButtonKind.Secondary,
    leading: (@Composable () -> Unit)? = null,
) {
    val background = when (kind) {
        StudioButtonKind.Primary -> FilmEdgeColors.Accent
        StudioButtonKind.Secondary -> FilmEdgeColors.PanelRaised
        StudioButtonKind.Quiet -> Color.Transparent
    }
    val border = when (kind) {
        StudioButtonKind.Primary -> FilmEdgeColors.Accent
        StudioButtonKind.Secondary -> FilmEdgeColors.Line
        StudioButtonKind.Quiet -> Color.Transparent
    }
    val content = when (kind) {
        StudioButtonKind.Primary -> FilmEdgeColors.OnAccent
        StudioButtonKind.Secondary -> FilmEdgeColors.Text
        StudioButtonKind.Quiet -> FilmEdgeColors.TextSecondary
    }
    Row(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(StudioWidgets.ControlShape)
            .background(if (enabled) background else background.copy(alpha = 0.4f))
            .border(1.dp, border, StudioWidgets.ControlShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            CompositionLocalProvider(LocalContentColor provides content) { leading() }
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) content else content.copy(alpha = 0.45f),
            fontWeight = if (kind == StudioButtonKind.Primary) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A compact square icon button. */
@Composable
fun IconAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(StudioWidgets.ControlShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (enabled) FilmEdgeColors.TextSecondary else FilmEdgeColors.Subtle,
        ) { content() }
    }
}

/**
 * A segmented choice. [options] pairs a stored value with its label, so the
 * label can be Chinese while the value stays the core's own string.
 */
@Composable
fun <T> SegmentedChoice(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(StudioWidgets.ControlShape)
            .background(FilmEdgeColors.InputBg)
            .border(1.dp, FilmEdgeColors.Line, StudioWidgets.ControlShape)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { (value, label) ->
            val active = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 30.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (active) FilmEdgeColors.SelectedCard else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(value) }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        !enabled -> FilmEdgeColors.Subtle
                        active -> FilmEdgeColors.Text
                        else -> FilmEdgeColors.Muted
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A selectable chip, used for brand filters and gate shapes. */
@Composable
fun StudioChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .heightIn(min = 30.dp)
            .clip(StudioWidgets.PillShape)
            .background(if (selected) FilmEdgeColors.SelectedCard else FilmEdgeColors.InputBg)
            .border(
                1.dp,
                if (selected) FilmEdgeColors.BorderActive else FilmEdgeColors.Line,
                StudioWidgets.PillShape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = when {
                !enabled -> FilmEdgeColors.Subtle
                selected -> FilmEdgeColors.Text
                else -> FilmEdgeColors.Muted
            },
            maxLines = 1,
        )
    }
}

/** A labelled slider with a tabular readout, wired to the slider-adjust API. */
@Composable
fun StudioSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    valueText: String = value.toString(),
    enabled: Boolean = true,
) {
    var dragging by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = FilmEdgeColors.TextSecondary)
            Text(
                valueText,
                style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                color = FilmEdgeColors.AccentDark,
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = { next ->
                if (!dragging) {
                    dragging = true
                    onStart()
                }
                onValueChange(next)
            },
            valueRange = range,
            enabled = enabled,
            onValueChangeFinished = {
                dragging = false
                onStop()
            },
            colors = SliderDefaults.colors(
                thumbColor = FilmEdgeColors.Accent,
                activeTrackColor = FilmEdgeColors.Accent,
                inactiveTrackColor = FilmEdgeColors.Line,
                disabledThumbColor = FilmEdgeColors.Subtle,
                disabledActiveTrackColor = FilmEdgeColors.Line,
                disabledInactiveTrackColor = FilmEdgeColors.LineSoft,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp),
        )
    }
}

/** A labelled switch row. */
@Composable
fun StudioSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    supporting: String? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) FilmEdgeColors.TextSecondary else FilmEdgeColors.Subtle,
            )
            if (supporting != null) {
                Text(supporting, style = MaterialTheme.typography.bodySmall, color = FilmEdgeColors.Muted)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = FilmEdgeColors.Text,
                checkedTrackColor = FilmEdgeColors.AccentDark,
                uncheckedThumbColor = FilmEdgeColors.Muted,
                uncheckedTrackColor = FilmEdgeColors.InputBg,
                uncheckedBorderColor = FilmEdgeColors.Line,
            ),
        )
    }
}

/** A small key/value line, used for the stage's information strip. */
@Composable
fun InfoPill(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Box(
        modifier = modifier
            .clip(StudioWidgets.PillShape)
            .background(FilmEdgeColors.Panel.copy(alpha = 0.86f))
            .border(1.dp, FilmEdgeColors.LineSoft, StudioWidgets.PillShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = FilmEdgeColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A small dot that marks an active mode, such as an open crop draft. */
@Composable
fun ActiveDot(modifier: Modifier = Modifier) {
    Box(modifier = modifier.size(6.dp).clip(CircleShape).background(FilmEdgeColors.Accent))
}

/** An inline error card, used on the stage for init and render failures. */
@Composable
fun ErrorCard(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(StudioWidgets.PanelShape)
            .background(FilmEdgeColors.ErrorSurface)
            .border(1.dp, FilmEdgeColors.Error.copy(alpha = 0.6f), StudioWidgets.PanelShape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        ProvideTextStyle(MaterialTheme.typography.bodySmall) {
            Text(text, color = FilmEdgeColors.Error)
        }
    }
}

package com.harmonichq.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.harmonichq.ui.theme.HarmonicColors
import com.harmonichq.ui.theme.HarmonicIcons
import com.harmonichq.ui.theme.HarmonicType

/** A flat card on the canvas: Harmonic's surface colour, 16 dp corners, no shadow. */
@Composable
fun HarmonicCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HarmonicColors.Surface),
        content = content,
    )
}

/**
 * One row of a card: its name, an optional state on the right and, when it opens something,
 * a chevron. A row with no [onClick] opens nothing and has no chevron.
 * Rows after the first in a card take `divider = true`.
 */
@Composable
fun CardRow(
    name: String,
    onClick: (() -> Unit)?,
    value: String? = null,
    valueColor: Color = HarmonicColors.Meta,
    divider: Boolean = false,
) {
    RowFrame(name, if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier, divider) {
        if (value != null) Text(value, style = HarmonicType.Secondary.copy(color = valueColor))
        if (onClick != null) {
            if (value != null) Spacer(Modifier.size(8.dp))
            Icon(HarmonicIcons.Next, contentDescription = null, tint = HarmonicColors.Meta, modifier = Modifier.size(18.dp))
        }
    }
}

/** A card row that turns something on or off: its name, and a switch. Tapping anywhere on the row flips it. */
@Composable
fun CardSwitchRow(name: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, divider: Boolean = false) {
    RowFrame(name, Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange), divider) {
        HarmonicSwitch(checked)
    }
}

/** Harmonic's switch, drawn only: the row around it takes the tap. */
@Composable
fun HarmonicSwitch(checked: Boolean) {
    Switch(
        checked = checked,
        onCheckedChange = null,
        colors = SwitchDefaults.colors(
            checkedThumbColor = HarmonicColors.OnPrimary,
            checkedTrackColor = HarmonicColors.Primary,
            checkedBorderColor = HarmonicColors.Primary,
            uncheckedThumbColor = HarmonicColors.Meta,
            uncheckedTrackColor = HarmonicColors.Rail,
            uncheckedBorderColor = HarmonicColors.Rule,
        ),
    )
}

/** A row's divider, its 60 dp line and its name; [end] sits on the right. */
@Composable
private fun RowFrame(name: String, modifier: Modifier, divider: Boolean, end: @Composable RowScope.() -> Unit) {
    Column(modifier) {
        if (divider) HorizontalDivider(Modifier.padding(start = 16.dp, end = 14.dp), thickness = 1.dp, color = HarmonicColors.Rule)
        Row(
            Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(start = 16.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, style = HarmonicType.Body, modifier = Modifier.weight(1f))
            end()
        }
    }
}

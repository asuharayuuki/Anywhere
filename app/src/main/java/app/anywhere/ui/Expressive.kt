package app.anywhere.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.anywhere.R

/**
 * A titled group of segmented list items: the first and last items get the large outer corners,
 * the ones in between small corners, with a 2dp gap (M3 Expressive lists).
 */
@Composable
fun SegmentedGroup(
    @StringRes title: Int?,
    modifier: Modifier = Modifier,
    content: SegmentedGroupScope.() -> Unit,
) {
    val items = SegmentedGroupScope().apply(content).items
    Column(modifier.padding(horizontal = 16.dp)) {
        if (title != null) {
            Text(
                stringResource(title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 10.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            items.forEachIndexed { i, item -> item(ListItemDefaults.segmentedShapes(i, items.size)) }
        }
    }
}

class SegmentedGroupScope {
    internal val items = ArrayList<@Composable (ListItemShapes) -> Unit>()

    /** Adds a row; [content] receives the shapes for its position in the group. */
    fun row(content: @Composable (ListItemShapes) -> Unit) {
        items += content
    }
}

/** A switch with a check or cross in its thumb. Null [onCheckedChange]: the row handles the toggle. */
@Composable
fun IconSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        thumbContent = {
            Icon(
                if (checked) Icons.Filled.Check else Icons.Filled.Close,
                contentDescription = null,
                modifier = Modifier.size(SwitchDefaults.IconSize),
            )
        },
    )
}

/** Back button on a tonal circle, as in Android 16's settings. */
@Composable
fun BackButton(onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, modifier = Modifier.padding(start = 4.dp)) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
    }
}

private val isDark: Boolean
    @Composable get() = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/** Screen background behind grouped items (and the top app bar, which must be opaque). */
val screenBackground: Color
    @Composable get() = if (isDark) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer

/** Item colors: one container color whatever the row's state, so checked rows are not tinted. */
@Composable
fun groupItemColors(): ListItemColors {
    val cs = MaterialTheme.colorScheme
    val container = if (isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
    return ListItemDefaults.segmentedColors(
        containerColor = container,
        selectedContainerColor = container,
        selectedContentColor = cs.onSurface,
        selectedLeadingContentColor = cs.onSurfaceVariant,
        selectedTrailingContentColor = cs.onSurfaceVariant,
        selectedSupportingContentColor = cs.onSurfaceVariant,
    )
}

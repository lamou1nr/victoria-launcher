// SPDX-License-Identifier: GPL-3.0-or-later
package dev.victorialauncher.ui.openhome

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.victorialauncher.R
import dev.victorialauncher.data.AppInfo
import dev.victorialauncher.ui.common.AppIcon
import dev.victorialauncher.ui.common.LocalIconConfig

/**
 * Chooses which apps sit in the taskbar.
 *
 * An app keeps its place while it stays ticked, and a newly ticked one goes on the end, so the
 * order in the taskbar is the order things were chosen in.
 */
@Composable
internal fun PinnedAppsDialog(
    apps: Collection<AppInfo>,
    pinned: List<String>,
    onDone: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var chosen by remember { mutableStateOf(pinned) }
    val listed = remember(apps) { apps.filter { it.pinnable }.sortedBy { it.label.lowercase() } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.fold_pinned_apps)) },
        text = {
            CompositionLocalProvider(
                LocalIconConfig provides LocalIconConfig.current.copy(showIcons = true),
            ) {
                LazyColumn(Modifier.heightIn(max = 460.dp)) {
                    items(listed, key = { it.key }) { app ->
                        val ticked = app.key in chosen
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Checkbox) {
                                    chosen = if (ticked) chosen - app.key else chosen + app.key
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppIcon(app = app, sizeDp = 32)
                            Spacer(Modifier.width(14.dp))
                            Text(
                                text = app.label,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Checkbox(checked = ticked, onCheckedChange = null)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(chosen) }) { Text(stringResource(R.string.fold_done)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

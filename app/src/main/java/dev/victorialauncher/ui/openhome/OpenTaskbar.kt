// SPDX-License-Identifier: GPL-3.0-or-later
package dev.victorialauncher.ui.openhome

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.victorialauncher.R
import dev.victorialauncher.data.AppInfo
import dev.victorialauncher.ui.common.AppIcon
import dev.victorialauncher.ui.common.LocalIconConfig

/** The bar's own height, not counting what the navigation bar adds underneath it. */
internal val TASKBAR_HEIGHT = 72.dp

/**
 * The open screen's taskbar: all apps and search on the left, the pinned apps beside them, the
 * time and date on the right.
 *
 * Its color runs to the bottom edge of the screen, under the navigation bar; what is in it
 * stays clear of the navigation bar and of the corners.
 */
@Composable
internal fun OpenTaskbar(
    pinned: List<AppInfo>,
    labelFor: (AppInfo) -> String,
    time: String,
    date: String,
    onAllApps: () -> Unit,
    onSearch: () -> Unit,
    onLaunch: (AppInfo) -> Unit,
    onUnpin: (AppInfo) -> Unit,
    onChoosePinned: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().background(OpenHomeColors.Taskbar)) {
        Row(
            modifier = Modifier
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                )
                .fillMaxWidth()
                .height(TASKBAR_HEIGHT)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AllAppsButton(onAllApps)
            Spacer(Modifier.width(12.dp))
            SearchPill(onSearch)
            Spacer(Modifier.width(28.dp))
            // The pinned apps always draw their icons, whatever the app list is set to: a
            // taskbar of blank squares would be no taskbar.
            CompositionLocalProvider(
                LocalIconConfig provides LocalIconConfig.current.copy(showIcons = true),
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    pinned.forEach { app ->
                        PinnedApp(
                            app = app,
                            label = labelFor(app),
                            onLaunch = { onLaunch(app) },
                            onUnpin = { onUnpin(app) },
                            onChoosePinned = onChoosePinned,
                        )
                    }
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = time,
                    color = OpenHomeColors.OnTaskbar,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = date,
                    color = OpenHomeColors.OnTaskbarMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun AllAppsButton(onClick: () -> Unit) {
    val description = stringResource(R.string.fold_all_apps)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(OpenHomeColors.Accent)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        // Four outlined squares, drawn rather than taken from an icon set so the weight of the
        // line matches the rest of the bar.
        Canvas(Modifier.size(22.dp)) {
            val stroke = 2.dp.toPx()
            val gap = 4.dp.toPx()
            val side = (size.width - gap - stroke) / 2f
            val radius = CornerRadius(2.5.dp.toPx())
            for (column in 0..1) {
                for (row in 0..1) {
                    drawRoundRect(
                        color = OpenHomeColors.Taskbar,
                        topLeft = Offset(
                            stroke / 2f + column * (side + gap),
                            stroke / 2f + row * (side + gap),
                        ),
                        size = Size(side, side),
                        cornerRadius = radius,
                        style = Stroke(width = stroke),
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchPill(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .width(190.dp)
            .height(46.dp)
            .clip(RoundedCornerShape(23.dp))
            .background(OpenHomeColors.TaskbarTile)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = OpenHomeColors.OnTaskbarMuted,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.fold_search_apps),
            color = OpenHomeColors.OnTaskbarMuted,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinnedApp(
    app: AppInfo,
    label: String,
    onLaunch: () -> Unit,
    onUnpin: () -> Unit,
    onChoosePinned: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(OpenHomeColors.TaskbarTile)
                .combinedClickable(
                    role = Role.Button,
                    onClick = onLaunch,
                    onLongClick = { menuOpen = true },
                )
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(app = app, sizeDp = 32)
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.fold_unpin)) },
                onClick = {
                    menuOpen = false
                    onUnpin()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.fold_pinned_apps)) },
                onClick = {
                    menuOpen = false
                    onChoosePinned()
                },
            )
        }
    }
}

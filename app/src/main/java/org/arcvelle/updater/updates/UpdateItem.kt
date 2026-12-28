/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.updates

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.android.settingslib.spa.debug.UiModePreviews
import com.android.settingslib.spa.framework.theme.SettingsTheme
import org.arcvelle.updater.R
import org.arcvelle.updater.updates.action.UpdateAction
import org.arcvelle.updater.updates.action.UpdateActionType
import org.arcvelle.updater.updates.action.UpdateActions
import org.arcvelle.updater.updates.button.ActionBar
import org.arcvelle.updater.updates.button.ActionBarButton
import org.arcvelle.updater.updates.state.ProgressState
import org.arcvelle.updater.updates.state.UpdateItemState

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdateItem(
    state: UpdateItemState,
    expanded: Boolean,
    onExpandToggle: (() -> Unit)?,
    onAction: (UpdateAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val menu = state.actions.overflow
    val downloads = menu.singleOrNull()?.takeIf {
        it.type == UpdateActionType.VIEW_DOWNLOADS && state.actions.secondary == null
    }
    Column(
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(colors.surfaceContainerHigh),
    ) {
        val detailsState = stringResource(
            if (expanded) R.string.arcvelle_expanded else R.string.arcvelle_collapsed
        )
        Row(
            modifier = Modifier.fillMaxWidth()
                .then(if (onExpandToggle == null) Modifier else Modifier
                    .clickable(role = Role.Button, onClick = onExpandToggle)
                    .semantics { stateDescription = detailsState })
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(colors.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (state.isLocal) Icons.Outlined.Archive else Icons.Outlined.CloudDownload,
                    contentDescription = null,
                    tint = colors.onPrimaryContainer,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(state.buildVersion, style = MaterialTheme.typography.titleMediumEmphasized,
                    color = colors.onSurface)
                Text(listOf(state.buildDate, state.status).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (onExpandToggle != null) {
                Icon(if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription = null, tint = colors.onSurfaceVariant)
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when (val progress = state.progress) {
                        is ProgressState.Determinate -> {
                            val percent = progress.percent.coerceIn(0f, 100f)
                            Text("${percent.toInt()}%", style = MaterialTheme.typography.titleLarge,
                                color = colors.primary)
                            LinearProgressIndicator(
                                progress = { percent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val detail = listOf(progress.downloadedSize, progress.eta)
                                .filter { it.isNotBlank() }.joinToString(" · ")
                            if (detail.isNotEmpty()) {
                                Text(detail, style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant)
                            }
                        }
                        ProgressState.Indeterminate ->
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        null -> {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(state.fileSize, state.androidUpdateInfo)
                                    .filter { it.isNotBlank() }.forEach { value ->
                                        Surface(
                                            color = colors.secondaryContainer,
                                            contentColor = colors.onSecondaryContainer,
                                            shape = RoundedCornerShape(14.dp),
                                        ) {
                                            Text(value, style = MaterialTheme.typography.labelLarge,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                                        }
                                    }
                            }
                            if (state.securityUpdate.isNotEmpty()) {
                                Text(stringResource(R.string.list_security_update, state.securityUpdate),
                                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            }
                            val blocked = state.installNote != R.string.list_full_install
                            Surface(
                                color = if (blocked) colors.errorContainer else colors.surfaceContainerLowest,
                                contentColor = if (blocked) colors.onErrorContainer else colors.onSurface,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                            ) {
                                val message = when (state.installNote) {
                                    R.string.list_major_upgrade_recovery_install ->
                                        stringResource(state.installNote, stringResource(R.string.brand_name))
                                    else -> stringResource(state.installNote)
                                }
                                Text(message, style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
                            }
                        }
                    }
                }

                ActionBar(
                    buttons = listOfNotNull(
                        state.actions.primary.toActionBarButton(
                            context,
                            onAction,
                            isPrimary = true
                        ),
                        state.actions.secondary?.toActionBarButton(context, onAction),
                        downloads?.let { action ->
                            ActionBarButton.Outlined(
                                text = stringResource(R.string.arcvelle_downloads),
                                enabled = action.enabled,
                                onClick = { onAction(action) },
                            )
                        },
                    ),
                    menuContent = if (downloads != null || menu.isEmpty()) {
                        null
                    } else {
                        {
                            menu.forEach { action ->
                                MenuItem(
                                    text = action.type.title(context),
                                    enabled = action.enabled,
                                ) {
                                    onAction(action)
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}

private fun UpdateAction.toActionBarButton(
    context: Context,
    onAction: (UpdateAction) -> Unit,
    isPrimary: Boolean = false,
): ActionBarButton = when (type) {
    UpdateActionType.PAUSE_DOWNLOAD,
    UpdateActionType.PAUSE_INSTALL -> ActionBarButton.Icon(
        imageVector = Icons.Outlined.Pause,
        contentDescription = type.title(context),
        enabled = enabled,
        onClick = { onAction(this) },
    )

    UpdateActionType.RESUME_DOWNLOAD,
    UpdateActionType.RESUME_INSTALL -> ActionBarButton.Icon(
        imageVector = Icons.Outlined.PlayArrow,
        contentDescription = type.title(context),
        enabled = enabled,
        onClick = { onAction(this) },
    )

    else -> if (isPrimary) {
        ActionBarButton.Primary(
            text = type.title(context),
            enabled = enabled,
            onClick = { onAction(this) },
        )
    } else {
        ActionBarButton.Outlined(
            text = type.title(context),
            enabled = enabled,
            onClick = { onAction(this) },
        )
    }
}

@UiModePreviews
@Composable
private fun UpdateItemIdleCollapsedPreview() {
    SettingsTheme {
        UpdateItem(
            state = UpdateItemState(
                downloadId = "preview",
                buildDate = "Apr 27",
                buildVersion = "ArcvelleOS 23.2",
                status = "",
                isLocal = false,
                fileSize = "1.1 GB",
                androidUpdateInfo = "Android 16",
                securityUpdate = "Jan 2026",
                installNote = R.string.list_full_install,
                progress = null,
                actions = UpdateActions(
                    primary = UpdateAction(
                        type = UpdateActionType.START_DOWNLOAD,
                    ),
                    overflow = listOf(
                        UpdateAction(
                            type = UpdateActionType.VIEW_DOWNLOADS,
                        ),
                    ),
                ),
            ),
            expanded = false,
            onExpandToggle = {},
            onAction = {},
        )
    }
}

@UiModePreviews
@Composable
private fun UpdateItemIdleExpandedPreview() {
    SettingsTheme {
        UpdateItem(
            state = UpdateItemState(
                downloadId = "preview",
                buildDate = "Apr 27",
                buildVersion = "ArcvelleOS 23.2",
                status = "",
                isLocal = false,
                fileSize = "1.1 GB",
                androidUpdateInfo = "Major Android upgrade",
                securityUpdate = "Jan 2026",
                installNote = R.string.list_major_upgrade_recovery_install,
                progress = null,
                actions = UpdateActions(
                    primary = UpdateAction(
                        type = UpdateActionType.OPEN_GUIDE,
                    ),
                ),
            ),
            expanded = true,
            onExpandToggle = {},
            onAction = {},
        )
    }
}

@UiModePreviews
@Composable
private fun UpdateItemDownloadingPreview() {
    SettingsTheme {
        UpdateItem(
            state = UpdateItemState(
                downloadId = "preview",
                buildDate = "Apr 27",
                buildVersion = "ArcvelleOS 23.2",
                status = "Downloading",
                isLocal = false,
                fileSize = "1.1 GB",
                androidUpdateInfo = "Android 16",
                securityUpdate = "Jan 2026",
                installNote = R.string.list_full_install,
                progress = ProgressState.Determinate(
                    percent = 65f,
                    downloadedSize = "715 MB of 1.1 GB",
                    eta = "3 min left",
                ),
                actions = UpdateActions(
                    primary = UpdateAction(
                        type = UpdateActionType.PAUSE_DOWNLOAD,
                    ),
                    secondary = UpdateAction(
                        type = UpdateActionType.CANCEL_DOWNLOAD,
                    ),
                    overflow = listOf(
                        UpdateAction(
                            type = UpdateActionType.VIEW_DOWNLOADS,
                        ),
                    ),
                ),
            ),
            expanded = true,
            onExpandToggle = {},
            onAction = {},
        )
    }
}

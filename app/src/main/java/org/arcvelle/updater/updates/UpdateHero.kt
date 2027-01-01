/*
 * SPDX-FileCopyrightText: ArcvelleOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.updates

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import org.arcvelle.updater.R
import org.arcvelle.updater.data.Update
import org.arcvelle.updater.ui.emblem.ArcvelleEmblem
import org.arcvelle.updater.ui.emblem.EmblemState
import org.arcvelle.updater.ui.emblem.emblemFor
import org.arcvelle.updater.updates.action.UpdateAction
import org.arcvelle.updater.updates.action.UpdateActionType
import org.arcvelle.updater.updates.state.ProgressState
import org.arcvelle.updater.updates.state.UpdateItemState
import org.arcvelle.updater.updates.state.UpdateOperationPhase
import org.arcvelle.updater.updatescheck.UpdatesCheckModel
import org.arcvelle.updater.updatescheck.UpdatesCheckState
import org.arcvelle.updater.updatescheck.formatLastCheckedText
import org.arcvelle.updater.util.StringUtil

/** Keep active work and reboot prompts ahead of imports, then show paused downloads. */
fun List<UpdateItemState>.primaryUpdate(): UpdateItemState? =
    firstOrNull {
        it.progress != null && it.phase != UpdateOperationPhase.DOWNLOAD_PAUSED &&
            it.phase != UpdateOperationPhase.DOWNLOAD_ERROR
    }
        ?: firstOrNull { it.phase == UpdateOperationPhase.WAITING_FOR_REBOOT }
        ?: firstOrNull { it.downloadId == Update.LOCAL_ID }
        ?: firstOrNull { it.progress != null }
        ?: firstOrNull()

/** Everything about the current update, or about looking for one. */
@Composable
fun UpdateHero(
    item: UpdateItemState?,
    checkModel: UpdatesCheckModel,
    checkState: UpdatesCheckState,
    onCheckClick: () -> Unit,
    onAction: (UpdateAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (item != null) {
        val progress = item.progress as? ProgressState.Determinate
        val imported = item.downloadId == Update.LOCAL_ID
        val ready = imported && item.phase == UpdateOperationPhase.VERIFIED &&
            item.actions.primary.type == UpdateActionType.START_INSTALL
        HeroLayout(
            emblem = emblemFor(item.phase, progress?.percent),
            status = if (progress != null) item.status else "",
            headline = when {
                ready -> stringResource(R.string.hero_local_ready)
                progress != null -> "${progress.percent.coerceIn(0f, 100f).toInt()}%"
                item.phase == UpdateOperationPhase.WAITING_FOR_REBOOT ->
                    stringResource(R.string.hero_ready)
                item.phase == UpdateOperationPhase.ADDON_INSTALLATION_FAILED ->
                    stringResource(R.string.update_failed_notification)
                item.phase == UpdateOperationPhase.IDLE -> StringUtil.shortVersion(item.buildVersion)
                else -> item.status
            },
            isPercentage = progress != null,
            detail = when {
                ready -> listOf(StringUtil.shortVersion(item.buildVersion), item.buildDate, item.fileSize)
                progress != null -> listOf(progress.downloadedSize, progress.eta)
                item.phase == UpdateOperationPhase.WAITING_FOR_REBOOT ->
                    listOf(stringResource(R.string.hero_ready_summary))
                item.phase == UpdateOperationPhase.IDLE ->
                    listOf(item.buildDate, item.fileSize, item.androidUpdateInfo)
                else -> listOf(StringUtil.shortVersion(item.buildVersion), item.buildDate)
            }.filter { it.isNotBlank() }.joinToString(" · "),
            note = noteFor(item),
            modifier = modifier,
        ) {
            HeroActions(item, onAction)
        }
        return
    }

    val context = LocalContext.current
    HeroLayout(
        emblem = emblemFor(checkState),
        headline = stringResource(
            when (checkState) {
                UpdatesCheckState.Idle -> R.string.hero_up_to_date
                UpdatesCheckState.Checking -> R.string.checking_for_updates
                UpdatesCheckState.NotPublished -> R.string.hero_not_published
                UpdatesCheckState.NoInternet -> R.string.hero_offline
                UpdatesCheckState.Error -> R.string.hero_check_failed
            }
        ).takeUnless { checkState == UpdatesCheckState.Idle && checkModel.lastCheckedTimestamp <= 0 }
            ?: stringResource(R.string.arcvelle_no_checks),
        detail = when (checkState) {
            UpdatesCheckState.Checking -> ""
            UpdatesCheckState.NotPublished -> stringResource(R.string.hero_not_published_summary)
            UpdatesCheckState.NoInternet -> stringResource(R.string.check_your_internet_connection)
            UpdatesCheckState.Error -> stringResource(R.string.updates_check_failed)
            UpdatesCheckState.Idle -> if (checkModel.lastCheckedTimestamp > 0) {
                formatLastCheckedText(context, checkModel.lastCheckedTimestamp)
            } else {
                ""
            }
        },
        modifier = modifier,
    ) {
        AnimatedVisibility(visible = checkState != UpdatesCheckState.Checking) {
            HeroButton(
                text = stringResource(
                    if (checkState == UpdatesCheckState.Error) R.string.arcvelle_retry
                    else R.string.check_for_updates
                ),
                enabled = checkModel.canCheckForUpdates,
                onClick = onCheckClick,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private class HeroNote(val text: String, val isError: Boolean)

/** Why an update cannot simply be installed, which must never be hidden. */
@Composable
private fun noteFor(item: UpdateItemState): HeroNote? = when {
    item.phase == UpdateOperationPhase.ADDON_INSTALLATION_FAILED -> HeroNote(item.status, true)
    item.installNote == R.string.list_major_upgrade_recovery_install -> HeroNote(
        stringResource(item.installNote, stringResource(R.string.brand_name)), true
    )
    item.installNote != R.string.list_full_install ->
        HeroNote(stringResource(item.installNote), true)
    item.phase == UpdateOperationPhase.IDLE && item.securityUpdate.isNotEmpty() ->
        HeroNote(stringResource(R.string.list_security_update, item.securityUpdate), false)
    else -> null
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeroLayout(
    emblem: EmblemState,
    headline: String,
    detail: String,
    modifier: Modifier = Modifier,
    status: String = "",
    isPercentage: Boolean = false,
    note: HeroNote? = null,
    actions: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ArcvelleEmblem(emblem, Modifier.padding(vertical = 12.dp).size(208.dp))
        Column(
            // Announce a new state once, but not every percent.
            modifier = Modifier.semantics(mergeDescendants = true) {
                heading()
                if (!isPercentage) liveRegion = LiveRegionMode.Polite
            },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (status.isNotEmpty()) {
                Text(status, style = type.titleMediumEmphasized, color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center)
            }
            Text(
                headline,
                style = if (isPercentage) type.displayLargeEmphasized else type.headlineMediumEmphasized,
                color = colors.onSurface,
                textAlign = TextAlign.Center,
            )
            if (detail.isNotEmpty()) {
                // Mixed text such as "2.0 GB of 3.2 GB" follows its own direction, not the layout's.
                Text(detail, style = type.bodyLarge.copy(textDirection = TextDirection.Content), color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center)
            }
        }
        if (note != null) {
            Surface(
                modifier = Modifier.padding(top = 16.dp).fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = if (note.isError) colors.errorContainer else colors.secondaryContainer,
                contentColor = if (note.isError) colors.onErrorContainer else colors.onSecondaryContainer,
            ) {
                Text(note.text, style = type.bodyMedium, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
        }
        Box(
            modifier = Modifier.padding(top = 20.dp, bottom = 12.dp).fillMaxWidth().widthIn(max = 480.dp),
            contentAlignment = Alignment.Center,
        ) { actions() }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeroActions(
    item: UpdateItemState,
    onAction: (UpdateAction) -> Unit,
) {
    val actions = item.actions
    val context = LocalContext.current
    val primary = actions.primary
    val primaryText = primary.type.title(context).let {
        when {
            primary.type == UpdateActionType.START_DOWNLOAD ->
                stringResource(R.string.action_with_size, it, item.fileSize)
            item.downloadId == Update.LOCAL_ID && primary.type == UpdateActionType.START_INSTALL &&
                (item.phase == UpdateOperationPhase.INSTALLATION_FAILED ||
                    item.phase == UpdateOperationPhase.ADDON_INSTALLATION_FAILED) ->
                stringResource(R.string.arcvelle_retry)
            else -> it
        }
    }
    val secondary = actions.secondary
    val delete = actions.overflow.singleOrNull()?.takeIf { it.type == UpdateActionType.DELETE }
    when {
        secondary != null -> Row(verticalAlignment = Alignment.CenterVertically) {
            PairedButtons(
                primaryText, primary.enabled, { onAction(primary) },
                secondary.type.title(context), secondary.enabled, { onAction(secondary) },
                modifier = Modifier.weight(1f),
            )
            if (actions.overflow.isNotEmpty()) OverflowButton(actions.overflow, onAction)
        }

        item.downloadId == Update.LOCAL_ID && primary.type == UpdateActionType.START_INSTALL &&
            delete != null -> key(item.buildDate, item.fileSize, item.phase, actions) {
                LocalInstallActions(primaryText, primary, delete, onAction)
            }

        actions.overflow.isNotEmpty() ->
            SplitAction(primaryText, primary, actions.overflow, onAction)

        else -> HeroButton(
            primaryText, primary.enabled, { onAction(primary) }, Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeroButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tonal: Boolean = false,
    interactionSource: MutableInteractionSource? = null,
) {
    val height = ButtonDefaults.MediumContainerHeight
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(height),
        modifier = modifier.heightIn(min = height),
        enabled = enabled,
        colors = if (tonal) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors(),
        contentPadding = ButtonDefaults.contentPaddingFor(height),
        interactionSource = interactionSource,
    ) {
        Text(text, style = ButtonDefaults.textStyleFor(height), textAlign = TextAlign.Center)
    }
}

/** Two buttons that make room for each other while one is pressed. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PairedButtons(
    firstText: String, firstEnabled: Boolean, onFirst: () -> Unit,
    secondText: String, secondEnabled: Boolean, onSecond: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val first = remember { MutableInteractionSource() }
    val second = remember { MutableInteractionSource() }
    // Both buttons always fit, so there is nothing to move into an overflow menu.
    ButtonGroup(overflowIndicator = {}, modifier = modifier) {
        customItem(
            buttonGroupContent = {
                HeroButton(firstText, firstEnabled, onFirst,
                    Modifier.weight(1f).animateWidth(first), interactionSource = first)
            },
            menuContent = {},
        )
        customItem(
            buttonGroupContent = {
                HeroButton(secondText, secondEnabled, onSecond,
                    Modifier.weight(1f).animateWidth(second), tonal = true, interactionSource = second)
            },
            menuContent = {},
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SplitAction(
    text: String,
    primary: UpdateAction,
    overflow: List<UpdateAction>,
    onAction: (UpdateAction) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val height = SplitButtonDefaults.MediumContainerHeight
    // Cancelling is offered, not suggested.
    val colors = if (primary.type == UpdateActionType.CANCEL_INSTALL) {
        ButtonDefaults.filledTonalButtonColors()
    } else {
        ButtonDefaults.buttonColors()
    }
    val moreOptions = stringResource(R.string.more_options)
    val menuState = stringResource(
        if (expanded) R.string.arcvelle_expanded else R.string.arcvelle_collapsed
    )
    SplitButtonLayout(
        leadingButton = {
            SplitButtonDefaults.LeadingButton(
                onClick = { onAction(primary) },
                modifier = Modifier.heightIn(min = height),
                enabled = primary.enabled,
                shapes = SplitButtonDefaults.leadingButtonShapesFor(height),
                colors = colors,
                contentPadding = SplitButtonDefaults.leadingButtonContentPaddingFor(height),
            ) {
                Text(text, style = ButtonDefaults.textStyleFor(height))
            }
        },
        trailingButton = {
            Box {
                SplitButtonDefaults.TrailingButton(
                    checked = expanded,
                    onCheckedChange = { expanded = it },
                    modifier = Modifier.heightIn(min = height).semantics {
                        contentDescription = moreOptions
                        stateDescription = menuState
                    },
                    shapes = SplitButtonDefaults.trailingButtonShapesFor(height),
                    colors = colors,
                    contentPadding = SplitButtonDefaults.trailingButtonContentPaddingFor(height),
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null,
                        modifier = Modifier.size(SplitButtonDefaults.trailingButtonIconSizeFor(height)))
                }
                OverflowMenu(expanded, overflow, onAction) { expanded = false }
            }
        },
    )
}

@Composable
private fun LocalInstallActions(
    text: String,
    install: UpdateAction,
    delete: UpdateAction,
    onAction: (UpdateAction) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val fraction by animateFloatAsState(if (expanded) 1f else 0f, label = "Local update menu")
    val inner = 8.dp + 20.dp * fraction.coerceIn(0f, 1f)
    val menuState = stringResource(
        if (expanded) R.string.arcvelle_expanded else R.string.arcvelle_collapsed
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = { onAction(install) },
            enabled = install.enabled,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            shape = RoundedCornerShape(28.dp, 8.dp, 8.dp, 28.dp),
        ) {
            Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        }
        Box {
            FilledIconButton(
                onClick = { expanded = true },
                enabled = delete.enabled,
                modifier = Modifier.size(56.dp).semantics { stateDescription = menuState },
                shape = RoundedCornerShape(inner, 28.dp, 28.dp, inner),
            ) {
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.more_options),
                    modifier = Modifier.rotate(180f * fraction),
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                val error = MaterialTheme.colorScheme.error
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.local_delete_copy), color = error) },
                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = error) },
                    enabled = delete.enabled,
                    onClick = {
                        expanded = false
                        onAction(delete)
                    },
                )
            }
        }
    }
}

@Composable
private fun OverflowButton(overflow: List<UpdateAction>, onAction: (UpdateAction) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OverflowMenu(expanded, overflow, onAction) { expanded = false }
    }
}

@Composable
private fun OverflowMenu(
    expanded: Boolean,
    actions: List<UpdateAction>,
    onAction: (UpdateAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        actions.forEach { action ->
            DropdownMenuItem(
                text = { Text(action.type.title(context)) },
                onClick = {
                    onDismiss()
                    onAction(action)
                },
                enabled = action.enabled,
            )
        }
    }
}

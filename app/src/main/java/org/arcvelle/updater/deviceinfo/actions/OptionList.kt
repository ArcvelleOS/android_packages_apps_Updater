/*
 * SPDX-FileCopyrightText: ArcvelleOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.deviceinfo.actions

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.net.toUri
import org.arcvelle.updater.R

private class Option(
    val icon: ImageVector,
    val title: String,
    val summary: String,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * Everything else on the main screen.
 *
 * @param checkSummary result of the last check, while an update takes the place of the check button
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OptionList(
    checkSummary: String?,
    canCheck: Boolean,
    onCheckClick: () -> Unit,
    onLocalUpdateClick: () -> Unit,
    onPreferencesClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val releaseNotes = rememberReleaseNotes()
    var showNotes by rememberSaveable { mutableStateOf(false) }

    val options = listOfNotNull(
        checkSummary?.let {
            Option(Icons.Outlined.Refresh, stringResource(R.string.check_for_updates), it, canCheck, onCheckClick)
        },
        Option(
            Icons.Outlined.AutoAwesome,
            stringResource(R.string.arcvelle_changes_title),
            previewOf(releaseNotes.notes),
        ) { showNotes = true },
        Option(
            Icons.Outlined.FolderOpen,
            stringResource(R.string.local_update_import),
            stringResource(R.string.local_update_import_summary),
            onClick = onLocalUpdateClick,
        ),
        Option(
            Icons.Outlined.Tune,
            stringResource(R.string.menu_preferences),
            stringResource(R.string.preferences_summary),
            onClick = onPreferencesClick,
        ),
        Option(
            Icons.Outlined.BugReport,
            stringResource(R.string.report_issues),
            stringResource(R.string.report_issues_summary),
        ) {
            val uri = context.getString(R.string.report_issue_url).toUri()
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, R.string.arcvelle_no_browser, Toast.LENGTH_SHORT).show()
            }
        },
    )

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        options.forEachIndexed { index, option ->
            SegmentedListItem(
                onClick = option.onClick,
                shapes = ListItemDefaults.segmentedShapes(index = index, count = options.size),
                enabled = option.enabled,
                colors = ListItemDefaults.segmentedColors(
                    containerColor = MaterialTheme.colorScheme.surfaceBright,
                ),
                leadingContent = { Icon(option.icon, contentDescription = null) },
                supportingContent = if (option.summary.isEmpty()) {
                    null
                } else {
                    { Text(option.summary, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                },
                content = { Text(option.title) },
            )
        }
    }

    if (showNotes) ReleaseNotesSheet(releaseNotes) { showNotes = false }
}

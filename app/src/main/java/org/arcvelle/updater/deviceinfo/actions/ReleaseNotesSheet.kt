/*
 * SPDX-FileCopyrightText: ArcvelleOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.deviceinfo.actions

import android.os.Build
import android.text.format.DateUtils
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.arcvelle.updater.R
import org.arcvelle.updater.data.source.network.NotPublishedException
import org.arcvelle.updater.data.source.network.UpdatesNetworkDataSource
import org.arcvelle.updater.deviceinfo.DeviceInfoUtils
import java.io.IOException

private const val TAG = "ReleaseNotes"

/** The release notes of this device, loaded once per screen. */
internal class ReleaseNotesState {
    var isLoading by mutableStateOf(true)
    var isMissing by mutableStateOf(false)
    /** When the shown copy was saved, if the notes could not be refreshed. */
    var savedAt: Long? by mutableStateOf(null)
    var notes: List<Note> by mutableStateOf(emptyList())
    var attempt by mutableIntStateOf(0)
}

@Composable
internal fun rememberReleaseNotes(): ReleaseNotesState {
    val context = LocalContext.current
    val state = remember { ReleaseNotesState() }
    LaunchedEffect(state.attempt) {
        state.isLoading = true
        try {
            val changelog = withContext(Dispatchers.IO) {
                UpdatesNetworkDataSource(context).fetchChangelog()
            }
            state.notes = parseNotes(changelog.text, DeviceInfoUtils.flavor)
            state.savedAt = changelog.savedAt
            state.isMissing = false
        } catch (_: NotPublishedException) {
            state.isMissing = true
        } catch (e: IOException) {
            Log.w(TAG, "Could not load the release notes", e)
        }
        state.isLoading = false
    }
    return state
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ReleaseNotesSheet(state: ReleaseNotesState, onClose: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        ReleaseNotesContent(state)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ReleaseNotesContent(state: ReleaseNotesState) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val savedAt = state.savedAt
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Text(
                    stringResource(R.string.arcvelle_changes_title),
                    modifier = Modifier.semantics { heading() },
                    style = type.headlineMediumEmphasized,
                    color = colors.onSurface,
                )
                Text(Build.MODEL, style = type.bodyLarge, color = colors.onSurfaceVariant)
                if (savedAt != null) {
                    val date = DateUtils.formatDateTime(
                        context, savedAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME
                    )
                    Text(
                        stringResource(R.string.arcvelle_changes_saved, date),
                        style = type.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        when {
            state.notes.isNotEmpty() -> items(state.notes) { NoteItem(it) }
            state.isLoading -> item { LoadingIndicator(Modifier.padding(32.dp)) }
            else -> item {
                Text(
                    stringResource(
                        if (state.isMissing) R.string.arcvelle_changes_missing
                        else R.string.arcvelle_changes_error
                    ),
                    style = type.bodyLarge,
                    color = colors.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (!state.isLoading && !state.isMissing && (state.notes.isEmpty() || savedAt != null)) {
            item {
                val height = ButtonDefaults.MediumContainerHeight
                Button(
                    onClick = { state.attempt++ },
                    shapes = ButtonDefaults.shapesFor(height),
                    modifier = Modifier.padding(top = 12.dp).heightIn(min = height),
                    contentPadding = ButtonDefaults.contentPaddingFor(height),
                ) {
                    Text(stringResource(R.string.arcvelle_retry))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NoteItem(note: Note) {
    val colors = MaterialTheme.colorScheme
    if (note.heading) {
        Text(
            note.text,
            color = colors.primary,
            style = MaterialTheme.typography.titleMediumEmphasized,
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp)
                .semantics { heading() },
        )
    } else {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = colors.surfaceBright,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (note.bullet) Text("•", color = colors.primary)
                SelectionContainer {
                    Text(note.text, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                }
            }
        }
    }
}

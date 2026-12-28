// SPDX-License-Identifier: Apache-2.0
package org.arcvelle.updater.deviceinfo.actions

import android.text.format.DateUtils
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.arcvelle.updater.R
import org.arcvelle.updater.data.source.network.UpdatesNetworkDataSource
import org.arcvelle.updater.deviceinfo.DeviceInfoUtils

@Composable
internal fun ChangelogDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val source = remember(context) { UpdatesNetworkDataSource(context) }
    var attempt by remember { mutableIntStateOf(0) }
    val result by produceState<Result<UpdatesNetworkDataSource.Changelog>?>(null, source, attempt) {
        value = null
        value = try {
            Result.success(withContext(Dispatchers.IO) { source.fetchChangelog() })
        } catch (e: IOException) {
            Result.failure(e)
        }
    }
    val copy = result?.getOrNull()
    val notes = remember(copy) { copy?.text?.let(::parseNotes).orEmpty() }
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(16.dp).widthIn(max = 560.dp).fillMaxWidth(),
            shape = RoundedCornerShape(32.dp),
            color = colors.surfaceContainerHigh,
        ) {
            Column {
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item {
                        Text(
                            stringResource(R.string.arcvelle_changes_title),
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            DeviceInfoUtils.device,
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.primary,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                    }
                    if (result == null) {
                        item {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(stringResource(R.string.arcvelle_changes_loading))
                        }
                    } else if (copy == null) {
                        item { Text(stringResource(R.string.arcvelle_changes_error)) }
                    }
                    copy?.savedAt?.let { time ->
                        item {
                            val date = DateUtils.formatDateTime(
                                context, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME
                            )
                            Text(
                                stringResource(R.string.arcvelle_changes_saved, date),
                                color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    items(notes) { note -> NoteItem(note) }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    if (result?.isFailure == true || copy?.savedAt != null) {
                        TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.arcvelle_retry)) }
                    }
                    Button(onClick = onClose) { Text(stringResource(R.string.arcvelle_changes_close)) }
                }
            }
        }
    }
}

@Composable
private fun NoteItem(note: Note) {
    val colors = MaterialTheme.colorScheme
    if (note.heading) {
        Text(
            note.text,
            color = colors.primary,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp).semantics { heading() },
        )
    } else {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = colors.surfaceContainerLowest,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (note.bullet) Text("•", color = colors.primary)
                SelectionContainer { Text(note.text, style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }
}

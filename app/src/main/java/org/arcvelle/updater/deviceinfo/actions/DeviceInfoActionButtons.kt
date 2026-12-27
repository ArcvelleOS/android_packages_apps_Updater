/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.arcvelle.updater.deviceinfo.actions

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.arcvelle.updater.R
import org.arcvelle.updater.data.source.network.UpdatesNetworkDataSource

@Composable
fun DeviceInfoActionButtons(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var showChanges by rememberSaveable { mutableStateOf(false) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(6.dp, 6.dp, 28.dp, 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Button(onClick = { showChanges = true }) {
                Text(stringResource(R.string.arcvelle_changes_title))
            }
            FilledTonalButton(
                onClick = {
                    val url = context.getString(R.string.report_issue_url)
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, R.string.arcvelle_no_browser, Toast.LENGTH_SHORT).show()
                    }
                }
            ) { Text(stringResource(R.string.report_issues)) }
        }
    }
    if (showChanges) ChangelogDialog { showChanges = false }
}

@Composable
private fun ChangelogDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val source = remember(context) { UpdatesNetworkDataSource(context) }
    var attempt by remember { mutableIntStateOf(0) }
    val notes by produceState<String?>(null, source, attempt) {
        value = null
        value = try {
            withContext(Dispatchers.IO) { source.fetchChangelog() }
        } catch (_: IOException) {
            ""
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.arcvelle_changes_title)) },
        text = {
            when (val text = notes) {
                null -> CircularProgressIndicator()
                "" -> Text(stringResource(R.string.arcvelle_changes_error))
                else -> SelectionContainer {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = {
            if (notes == "") {
                TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.arcvelle_retry)) }
            }
        },
    )
}

/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.deviceinfo

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.android.settingslib.spa.debug.UiModePreviews
import org.arcvelle.updater.R
import org.arcvelle.updater.ui.UpdaterTheme
import org.arcvelle.updater.ui.emblem.ArcvelleEmblem
import org.arcvelle.updater.ui.emblem.EmblemMode
import org.arcvelle.updater.ui.emblem.EmblemState
import org.arcvelle.updater.util.StringUtil

/** The installed system. [showEmblem] is for screens that do not show the logo elsewhere. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdaterCard(
    buildVersion: String,
    androidVersion: String,
    buildDate: String,
    securityPatch: String,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.extraLarge,
    showEmblem: Boolean = false,
    flavor: String = DeviceInfoUtils.flavor,
    model: String = Build.MODEL,
) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier = modifier.fillMaxWidth(), shape = shape, color = colors.surfaceBright) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showEmblem) ArcvelleEmblem(EmblemState(EmblemMode.EMPTY), Modifier.size(56.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.header_build_version, StringUtil.shortVersion(buildVersion)),
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        color = colors.onSurface,
                    )
                    Text(
                        model,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (flavor) {
                    "gapps" -> Chip("GApps", colors.primary, colors.onPrimary)
                    "vanilla" -> Chip("Vanilla", colors.primary, colors.onPrimary)
                }
                Chip(
                    stringResource(R.string.header_android_version, androidVersion),
                    colors.secondaryContainer, colors.onSecondaryContainer,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                InfoColumn(stringResource(R.string.build_date), buildDate)
                InfoColumn(stringResource(R.string.security_update), securityPatch)
            }
        }
    }
}

@Composable
private fun Chip(text: String, color: Color, contentColor: Color) {
    Surface(shape = CircleShape, color = color, contentColor = contentColor) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InfoColumn(label: String, value: String) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            value,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMediumEmphasized,
        )
    }
}

@UiModePreviews
@Composable
private fun UpdaterCardPreview() {
    UpdaterTheme {
        UpdaterCard("Vertex 1.3 Official", "17", "Feb 20", "Feb 2026", flavor = "gapps", model = "POCO F5")
    }
}

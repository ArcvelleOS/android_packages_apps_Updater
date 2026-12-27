/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.deviceinfo

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.android.settingslib.spa.debug.UiModePreviews
import com.android.settingslib.spa.framework.theme.SettingsDimension
import com.android.settingslib.spa.framework.theme.SettingsTheme
import org.arcvelle.updater.R

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdaterCard(
    buildVersion: String,
    androidVersion: String,
    buildDate: String,
    securityPatch: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(32.dp),
    compact: Boolean = false,
) {
    val palette = MaterialTheme.colorScheme
    val inset = if (compact) 16.dp else 22.dp
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = palette.primaryContainer,
        contentColor = palette.onPrimaryContainer,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(inset).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(R.drawable.arcvelle_logo),
                    contentDescription = null,
                    modifier = Modifier.size(if (compact) 52.dp else 68.dp).clip(CircleShape),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        stringResource(R.string.brand_name),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        buildVersion.substringBefore(" Official").substringBefore(" Stable"),
                        style = MaterialTheme.typography.headlineMediumEmphasized,
                    )
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(start = inset, end = inset, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val channel = when (DeviceInfoUtils.flavor) {
                    "gapps" -> "GApps"
                    "vanilla" -> "Vanilla"
                    else -> null
                }
                if (channel != null) {
                    Surface(shape = CircleShape, color = palette.primary, contentColor = palette.onPrimary) {
                        Text(
                            channel,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
                Surface(shape = CircleShape, color = palette.surfaceContainerLowest) {
                    Text(
                        stringResource(R.string.header_android_version, androidVersion),
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                color = palette.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                FlowRow(
                    modifier = Modifier.padding(horizontal = inset, vertical = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(26.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    InfoColumn(stringResource(R.string.build_date), buildDate)
                    InfoColumn(stringResource(R.string.security_update), securityPatch)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InfoColumn(label: String, value: String) {
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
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
    SettingsTheme {
        UpdaterCard(
            buildVersion = "Vertex 1.3 Official",
            androidVersion = "17",
            buildDate = "Feb 20",
            securityPatch = "Feb 2026",
            modifier = Modifier.padding(SettingsDimension.itemPadding),
        )
    }
}

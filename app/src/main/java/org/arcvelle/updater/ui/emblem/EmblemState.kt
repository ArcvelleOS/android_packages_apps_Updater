/*
 * SPDX-FileCopyrightText: ArcvelleOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.ui.emblem

import org.arcvelle.updater.updates.state.UpdateOperationPhase
import org.arcvelle.updater.updates.state.UpdateOperationPhase.*
import org.arcvelle.updater.updatescheck.UpdatesCheckState

/** What the emblem shows. [open] is 1 for the A and 0 for the ring. */
enum class EmblemMode(val open: Float) {
    RESTING(1f),
    EMPTY(1f),
    CHECKING(0f),
    AVAILABLE(1f),
    DOWNLOADING(0f),
    PAUSED(0f),
    BUSY(0f),
    COMPLETE(0f),
    INSTALLING(0f),
    INSTALL_PAUSED(0f),
    READY(1f),
    ERROR(0.14f),
}

data class EmblemState(val mode: EmblemMode, val progress: Float = 0f)

/** @param percent null while the amount of work is unknown */
fun emblemFor(phase: UpdateOperationPhase, percent: Float?): EmblemState {
    val mode = when (phase) {
        IDLE -> EmblemMode.AVAILABLE
        DOWNLOADING -> if (percent == null) EmblemMode.BUSY else EmblemMode.DOWNLOADING
        DOWNLOAD_PAUSED, DOWNLOAD_ERROR -> EmblemMode.PAUSED
        VERIFYING -> EmblemMode.BUSY
        VERIFIED -> EmblemMode.COMPLETE
        INSTALLING_RECOVERY, INSTALLING, FINALIZING ->
            if (percent == null) EmblemMode.BUSY else EmblemMode.INSTALLING
        INSTALLATION_SUSPENDED -> EmblemMode.INSTALL_PAUSED
        WAITING_FOR_REBOOT -> EmblemMode.READY
        VERIFICATION_FAILED, INSTALLATION_FAILED, ADDON_INSTALLATION_FAILED -> EmblemMode.ERROR
    }
    return EmblemState(mode, (percent ?: 0f).coerceIn(0f, 100f) / 100f)
}

fun emblemFor(state: UpdatesCheckState) = EmblemState(
    when (state) {
        UpdatesCheckState.Idle -> EmblemMode.RESTING
        UpdatesCheckState.Checking -> EmblemMode.CHECKING
        UpdatesCheckState.NotPublished -> EmblemMode.EMPTY
        UpdatesCheckState.NoInternet, UpdatesCheckState.Error -> EmblemMode.ERROR
    }
)

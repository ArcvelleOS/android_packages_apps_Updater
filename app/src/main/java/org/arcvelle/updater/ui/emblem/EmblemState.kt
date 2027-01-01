/*
 * SPDX-FileCopyrightText: ArcvelleOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.ui.emblem

import org.arcvelle.updater.updates.state.UpdateOperationPhase
import org.arcvelle.updater.updates.state.UpdateOperationPhase.*
import org.arcvelle.updater.updatescheck.UpdatesCheckState

enum class EmblemMode {
    RESTING,
    EMPTY,
    CHECKING,
    AVAILABLE,
    DOWNLOADING,
    PAUSED,
    BUSY,
    COMPLETE,
    INSTALLING,
    INSTALL_PAUSED,
    READY,
    ERROR,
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
        INSTALLING_RECOVERY, FINALIZING -> EmblemMode.BUSY
        INSTALLING ->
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

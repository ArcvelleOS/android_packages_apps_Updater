/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.util

import org.arcvelle.updater.data.Update
import org.arcvelle.updater.data.source.network.ReleaseChannel
import org.arcvelle.updater.deviceinfo.DeviceInfoUtils
import java.io.File

object InstallUtils {
    @JvmStatic
    fun isScratchMounted() = runCatching {
        File("/proc/mounts").useLines { lines ->
            lines.any { it.split(" ")[1] == "/mnt/scratch" }
        }
    }.getOrDefault(false)

    enum class BlockedReason {
        NONE, DOWNGRADE, VERSION_UNSUPPORTED
    }

    // A verified file can survive a manual flash that changes release channels.
    fun matchesChannel(update: Update): Boolean {
        if (!ReleaseChannel.enabled) return false
        return if (update.downloadId == Update.LOCAL_ID) {
            update.type == ReleaseChannel.importChannel
        } else {
            ReleaseChannel.acceptsFile(
                update.name, update.downloadUrl, update.downloadId, update.fileSize, update.type
            )
        }
    }

    @JvmStatic
    fun getBlockedReason(update: Update) = when {
        !matchesChannel(update) -> BlockedReason.VERSION_UNSUPPORTED

        !DeviceInfoUtils.isDowngradingAllowed &&
                (update.timestamp <= DeviceInfoUtils.buildDateTimestamp ||
                        update.osSdkLevel < DeviceInfoUtils.sdkLevel) -> BlockedReason.DOWNGRADE

        !DeviceInfoUtils.isMajorUpdateAllowed &&
                update.osSdkLevel > DeviceInfoUtils.sdkLevel -> BlockedReason.VERSION_UNSUPPORTED

        else -> BlockedReason.NONE
    }

    @JvmStatic
    fun canInstall(update: Update) = getBlockedReason(update) == BlockedReason.NONE

    @JvmStatic
    // Download the complete signed ZIP before handing it to update_engine.
    @Suppress("UNUSED_PARAMETER")
    fun canStreamUpdate(update: Update, streamUpdatesEnabled: Boolean) = false
}

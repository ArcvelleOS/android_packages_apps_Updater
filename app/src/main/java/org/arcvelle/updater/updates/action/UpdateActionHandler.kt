/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.updates.action

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.PowerManager
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.core.net.toUri
import java.time.format.FormatStyle
import org.arcvelle.updater.R
import org.arcvelle.updater.UpdaterApplication
import org.arcvelle.updater.controller.UpdaterController
import org.arcvelle.updater.controller.UpdaterService
import org.arcvelle.updater.data.Update
import org.arcvelle.updater.deviceinfo.DeviceInfoUtils
import org.arcvelle.updater.misc.Utils
import org.arcvelle.updater.util.BatteryMonitor.BatteryState
import org.arcvelle.updater.util.FileUtils
import org.arcvelle.updater.util.InstallUtils
import org.arcvelle.updater.util.StringUtil

class UpdateActionHandler(
    private val activity: Activity,
    private val updaterController: UpdaterController,
    private val exportUpdate: (Update) -> Unit,
    private val showDialog: (AlertDialogState) -> Unit,
) {

    private val application = activity.application as UpdaterApplication
    private val batteryMonitor = application.batteryMonitor
    private val networkMonitor = application.networkMonitor
    private val userPreferencesRepository = application.userPreferencesRepository

    fun perform(action: UpdateAction, update: Update) {
        val downloadId = update.downloadId
        when (action.type) {
            UpdateActionType.START_DOWNLOAD -> runIfSpaceAvailable(update) {
                runWithActiveDownloadWarning(update) {
                    runDownloadWithMeteredWarning {
                        updaterController.startDownload(downloadId)
                    }
                }
            }

            UpdateActionType.PAUSE_DOWNLOAD -> updaterController.pauseDownload(downloadId)
            UpdateActionType.RESUME_DOWNLOAD -> runWithActiveDownloadWarning(update) {
                if (updaterController.isFullyDownloaded(update)) {
                    updaterController.resumeDownload(downloadId)
                } else {
                    runIfSpaceAvailable(update) {
                        runDownloadWithMeteredWarning {
                            updaterController.resumeDownload(downloadId)
                        }
                    }
                }
            }

            UpdateActionType.CANCEL_DOWNLOAD -> showConfirmDialog(
                title = activity.getString(R.string.confirm_cancel_dialog_title),
                message = activity.getString(R.string.confirm_cancel_dialog_message),
                onConfirm = { updaterController.cancelDownload(downloadId) },
            )

            UpdateActionType.START_INSTALL -> {
                if (!InstallUtils.canInstall(update)) {
                    return
                }

                if (!batteryMonitor.currentBatteryState.isLevelOk) {
                    showDialog(
                        AlertDialogState(
                            title = activity.getString(R.string.dialog_battery_low_title),
                            text = AnnotatedString(
                                activity.getString(
                                    R.string.dialog_battery_low_message_pct,
                                    BatteryState.MIN_BATT_PCT_DISCHARGING,
                                    BatteryState.MIN_BATT_PCT_CHARGING,
                                )
                            ),
                        )
                    )
                    return
                }

                if (InstallUtils.isScratchMounted()) {
                    showDialog(
                        AlertDialogState(
                            title = activity.getString(R.string.dialog_scratch_mounted_title),
                            text = AnnotatedString(
                                activity.getString(
                                    R.string.dialog_scratch_mounted_message,
                                )
                            ),
                        )
                    )
                    return
                }

                val confirmInstall = { showInstallConfirmation(update) }
                if (InstallUtils.canStreamUpdate(
                        update,
                        userPreferencesRepository.getStreamUpdatesBlocking(),
                    )
                ) {
                    runDownloadWithMeteredWarning(confirmInstall)
                } else {
                    confirmInstall()
                }
            }

            UpdateActionType.PAUSE_INSTALL -> startInstallService(
                UpdaterService.ACTION_INSTALL_SUSPEND
            )

            UpdateActionType.RESUME_INSTALL -> startInstallService(
                UpdaterService.ACTION_INSTALL_RESUME
            )

            UpdateActionType.CANCEL_INSTALL -> showConfirmDialog(
                title = activity.getString(R.string.cancel_installation_dialog_title),
                message = activity.getString(R.string.cancel_installation_dialog_message),
                onConfirm = { startInstallService(UpdaterService.ACTION_INSTALL_STOP) },
            )

            UpdateActionType.SHOW_INFO -> {
                val reason = InstallUtils.getBlockedReason(update)
                val title: String
                val message: AnnotatedString

                when (reason) {
                    InstallUtils.BlockedReason.DOWNGRADE -> {
                        title = activity.getString(R.string.blocked_update_dialog_title_downgrade)
                        message =
                            AnnotatedString(activity.getString(R.string.blocked_update_dialog_message_downgrade))
                    }

                    InstallUtils.BlockedReason.VERSION_UNSUPPORTED -> {
                        title = activity.getString(R.string.blocked_update_dialog_title)
                        val url = activity.getString(
                            R.string.blocked_update_info_url,
                            DeviceInfoUtils.downloadPath
                        )
                        val messageString = String.format(
                            StringUtil.getCurrentLocale(activity),
                            activity.getString(R.string.blocked_update_dialog_message),
                            url
                        )
                        message = buildAnnotatedString {
                            append(messageString)
                            val urlStart = messageString.indexOf(url)
                            if (urlStart != -1) {
                                val urlEnd = urlStart + url.length
                                addStyle(
                                    style = SpanStyle(
                                        textDecoration = TextDecoration.Underline
                                    ),
                                    start = urlStart,
                                    end = urlEnd
                                )
                                addLink(LinkAnnotation.Url(url), urlStart, urlEnd)
                            }
                        }
                    }

                    InstallUtils.BlockedReason.NONE -> return
                }

                showDialog(
                    AlertDialogState(
                        title = title,
                        text = message,
                    )
                )
            }

            UpdateActionType.DELETE -> {
                if (downloadId == Update.LOCAL_ID) {
                    showConfirmDialog(
                        title = activity.getString(R.string.local_delete_copy_title),
                        message = activity.getString(
                            R.string.local_delete_copy_message,
                            Formatter.formatShortFileSize(activity, update.fileSize),
                        ),
                        confirmLabel = R.string.action_delete,
                        onConfirm = {
                            if (isCurrentImport(update)) updaterController.deleteUpdate(downloadId)
                        },
                    )
                } else {
                    showConfirmDialog(
                        title = activity.getString(R.string.confirm_delete_dialog_title),
                        message = activity.getString(R.string.confirm_delete_dialog_message),
                        onConfirm = { updaterController.deleteUpdate(downloadId) },
                    )
                }
            }

            UpdateActionType.EXPORT -> exportUpdate(update)

            UpdateActionType.OPEN_GUIDE, UpdateActionType.VIEW_DOWNLOADS -> {
                val url = if (action.type == UpdateActionType.OPEN_GUIDE) {
                    R.string.blocked_update_info_url
                } else {
                    R.string.menu_downloads_url
                }
                try {
                    val uri = activity.getString(url, DeviceInfoUtils.downloadPath).toUri()
                    activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(activity, R.string.arcvelle_no_browser, Toast.LENGTH_SHORT).show()
                }
            }

            UpdateActionType.REBOOT -> {
                val power = activity.getSystemService(PowerManager::class.java)
                if (DeviceInfoUtils.needsAddonReflash(activity)) {
                    showConfirmDialog(
                        title = activity.getString(R.string.reboot_to_recovery),
                        message = activity.getString(R.string.vanilla_addon_ready),
                        onConfirm = { power.reboot(PowerManager.REBOOT_RECOVERY) },
                    )
                } else {
                    power.reboot(null)
                }
            }
        }
    }

    private fun runIfSpaceAvailable(update: Update, downloadAction: () -> Unit) {
        // Recovery installs copy the ZIP once more, because recovery cannot read encrypted files.
        val copies = if (DeviceInfoUtils.isABDevice) 1 else 2
        val needed = update.fileSize * copies - (update.file?.length() ?: 0L)
        val missing = FileUtils.missingSpace(Utils.getDownloadPath(activity), needed)
        if (missing <= 0) {
            downloadAction()
            return
        }
        showDialog(
            AlertDialogState(
                title = activity.getString(R.string.not_enough_space_title),
                text = AnnotatedString(
                    activity.getString(
                        R.string.not_enough_space_message,
                        Formatter.formatShortFileSize(activity, missing),
                    )
                ),
            )
        )
    }

    private fun runWithActiveDownloadWarning(update: Update, downloadAction: () -> Unit) {
        if (!updaterController.hasActiveDownloads() ||
            updaterController.isDownloading(update.downloadId)
        ) {
            downloadAction()
            return
        }

        showConfirmDialog(
            title = activity.getString(R.string.download_switch_confirm_title),
            message = activity.getString(R.string.download_switch_confirm_message),
            onConfirm = downloadAction,
        )
    }

    private fun runDownloadWithMeteredWarning(downloadAction: () -> Unit) {
        val warn = userPreferencesRepository.getMeteredNetworkWarningBlocking()
        if (!(networkMonitor.currentNetworkState.isMetered && warn)) {
            downloadAction()
            return
        }

        showConfirmDialog(
            title = activity.getString(R.string.update_over_metered_network_title),
            message = activity.getString(R.string.update_over_metered_network_message),
            onConfirm = downloadAction,
        )
    }

    // Every import uses the same ID. A dialog may outlive the copy it was opened for.
    private fun isCurrentImport(update: Update): Boolean {
        val current = updaterController.getUpdate(Update.LOCAL_ID) ?: return false
        return current.file != null && current.file == update.file &&
            current.status == update.status && !updaterController.isBusy &&
            !updaterController.isWaitingForReboot(Update.LOCAL_ID)
    }

    private fun showInstallConfirmation(update: Update) {
        val hasAddon = DeviceInfoUtils.hasSystemAddons(activity)
        if (hasAddon && !DeviceInfoUtils.isABDevice) {
            showDialog(
                AlertDialogState(
                    title = activity.getString(R.string.apply_update_dialog_title),
                    text = AnnotatedString(activity.getString(R.string.vanilla_addon_manual)),
                )
            )
            return
        }
        val messageRes = if (hasAddon && DeviceInfoUtils.addonRestoreRequest(activity) != null) {
            R.string.vanilla_addon_restore
        } else if (hasAddon) {
            R.string.vanilla_addon_install
        } else if (DeviceInfoUtils.isABDevice) {
            R.string.apply_update_dialog_message_ab
        } else {
            R.string.apply_update_dialog_message
        }
        val buildDate = StringUtil.getDateLocalizedUTC(
            activity,
            FormatStyle.MEDIUM,
            update.timestamp,
        )
        val imported = update.downloadId == Update.LOCAL_ID
        val confirmLabel = if (imported) R.string.action_install else android.R.string.ok
        val buildInfoText = activity.getString(
            R.string.list_build_version_date,
            update.version,
            buildDate,
        )
        showDialog(
            AlertDialogState(
                title = activity.getString(R.string.apply_update_dialog_title),
                text = AnnotatedString(
                    activity.getString(
                        messageRes,
                        buildInfoText,
                        activity.getString(confirmLabel),
                    )
                ),
                confirmLabel = confirmLabel,
                onConfirm = {
                    if (!imported || (isCurrentImport(update) && InstallUtils.canInstall(update))) {
                        Utils.triggerUpdate(activity, update.downloadId)
                    }
                },
                showDismiss = true,
            )
        )
    }

    private fun startInstallService(intentAction: String) {
        activity.startService(
            Intent(activity, UpdaterService::class.java).setAction(intentAction)
        )
    }

    private fun showConfirmDialog(
        title: String,
        message: CharSequence,
        confirmLabel: Int = android.R.string.ok,
        onConfirm: () -> Unit = {},
    ) {
        showDialog(
            AlertDialogState(
                title = title,
                text = AnnotatedString(message.toString()),
                confirmLabel = confirmLabel,
                onConfirm = onConfirm,
                showDismiss = true,
            )
        )
    }
}

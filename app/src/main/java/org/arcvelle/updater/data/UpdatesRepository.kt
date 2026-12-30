/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import org.arcvelle.updater.data.source.local.UpdatesLocalDataSource
import org.arcvelle.updater.data.source.network.NotPublishedException
import org.arcvelle.updater.data.source.network.UpdatesNetworkDataSource
import org.arcvelle.updater.data.source.network.toUpdate
import org.arcvelle.updater.notifications.NotificationHelper
import org.arcvelle.updater.util.NetworkMonitor
import java.io.IOException


class UpdatesRepository(
    private val networkMonitor: NetworkMonitor,
    private val notificationHelper: NotificationHelper,
    private val networkDataSource: UpdatesNetworkDataSource,
    private val localDataSource: UpdatesLocalDataSource,
) {
    fun observeLocalUpdates(): Flow<List<Update>> = localDataSource.observeUpdates()

    /**
     * Fetches available updates from the server, syncs the local database, and posts a
     * notification if [notify] is set and there are new ones. Callers observe [observeLocalUpdates] for results —
     * Room only emits when the stored data actually changes.
     *
     * @return the timestamp of the fetch, or null if skipped due to no network.
     * @throws NotPublishedException if this device has no feed. Downloaded files are kept.
     * @throws IOException on network or HTTP errors.
     * @throws SerializationException if the response cannot be parsed.
     */
    suspend fun fetchUpdates(notify: Boolean = false): Long? {
        if (!networkMonitor.currentNetworkState.isOnline) return null

        val localUpdates = withContext(Dispatchers.IO) {
            localDataSource.getUpdates()
        }.associateBy { it.downloadId }

        withContext(Dispatchers.IO) {
            localUpdates.values.filter {
                !filterUpdates(it)
            }.forEach {
                it.file?.delete()
                localDataSource.removeUpdate(it.downloadId)
            }
        }

        val networkUpdates = withContext(Dispatchers.IO) {
            networkDataSource.fetchUpdates().map { it.toUpdate() }.filter { filterUpdates(it) }
        }

        val networkIds = networkUpdates.map { it.downloadId }.toSet()

        if (notify && networkUpdates.any { it.downloadId !in localUpdates }) {
            notificationHelper.showNewUpdatesNotification()
        }

        withContext(Dispatchers.IO) {
            networkUpdates.forEach(localDataSource::mergeRelease)

            // Delete temp files and DB entries for updates no longer advertised by the server.
            localUpdates.values.filter {
                it.downloadId !in networkIds && it.downloadId != Update.LOCAL_ID &&
                        it.downloadUrl != null
            }.forEach {
                it.file?.delete()
                localDataSource.removeUpdate(it.downloadId)
            }
        }

        return System.currentTimeMillis()
    }

    private fun filterUpdates(update: Update): Boolean =
        org.arcvelle.updater.util.InstallUtils.canInstall(update)
}

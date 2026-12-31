/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val appState: AppStateRepository,
    private val preferences: UserPreferencesRepository,
    private val networkMonitor: NetworkMonitor,
    private val notificationHelper: NotificationHelper,
    private val networkDataSource: UpdatesNetworkDataSource,
    private val localDataSource: UpdatesLocalDataSource,
) {
    // Manual refresh, periodic work and one-shot work share this application instance.
    private val refreshMutex = Mutex()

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
    suspend fun fetchUpdates(notify: Boolean = false): Long? = refreshMutex.withLock {
        if (!networkMonitor.currentNetworkState.isOnline) return@withLock null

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

        val networkIds = networkUpdates.mapTo(mutableSetOf()) { it.downloadId }
        val seen = appState.seenReleases(localUpdates.keys - Update.LOCAL_ID)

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

        // Only announce an installable release after Room can display it. A manual check
        // already shows the available builds, so it should never produce a second alert.
        if (!notify || networkIds.isEmpty()) {
            notificationHelper.cancelNewUpdatesNotification()
        }
        if (!seen.containsAll(networkIds)) {
            val newest = networkUpdates.maxOf { it.timestamp }
            val candidate = networkUpdates.firstOrNull {
                it.timestamp == newest && it.downloadId !in seen
            }
            val handled = when {
                !notify || candidate == null -> true
                !preferences.getPeriodicCheckEnabled() -> false
                else -> notificationHelper.showNewUpdatesNotification(candidate)
            }
            if (handled) appState.markReleasesSeen(networkIds)
        }

        System.currentTimeMillis()
    }

    private fun filterUpdates(update: Update): Boolean =
        org.arcvelle.updater.util.InstallUtils.canInstall(update)
}

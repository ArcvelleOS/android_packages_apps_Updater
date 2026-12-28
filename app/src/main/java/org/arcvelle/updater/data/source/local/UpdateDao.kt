/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.data.source.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * DAO for the updates table.
 */
@Dao
interface UpdateDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertOrReplace(update: UpdateEntity)

    @Query("SELECT * FROM updates WHERE download_id = :downloadId")
    fun getUpdate(downloadId: String): UpdateEntity?

    @Transaction
    fun mergeRelease(release: UpdateEntity) {
        // The download may have finished while the release list was in flight.
        val current = getUpdate(release.downloadId)
        if (current != null && current.status > 0) {
            // Only keep progress for the same signed target.
            if (current.timestamp != release.timestamp || current.size != release.size ||
                current.osSdkLevel != release.osSdkLevel) return
            insertOrReplace(release.copy(status = current.status, path = current.path))
        } else {
            insertOrReplace(release)
        }
    }

    @Query("DELETE FROM updates WHERE download_id = :downloadId")
    fun delete(downloadId: String)

    @Query("UPDATE updates SET status = :status WHERE download_id = :downloadId")
    fun changeStatus(downloadId: String, status: Int)

    @Query("UPDATE updates SET status = :status, path = NULL WHERE download_id = :downloadId")
    fun clearDownload(downloadId: String, status: Int)

    @Query("SELECT * FROM updates ORDER BY timestamp DESC")
    fun getUpdates(): List<UpdateEntity>

    @Query("SELECT * FROM updates ORDER BY timestamp DESC")
    fun observeUpdates(): Flow<List<UpdateEntity>>
}

/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.util

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import android.os.FileUtils as OsFileUtils

object FileUtils {

    private const val TAG = "FileUtils"

    // Android needs some room of its own to keep working.
    private const val RESERVED_BYTES = 256L * 1024 * 1024

    /** Returns how many bytes are missing to write [needed] bytes to [directory], or 0. */
    @JvmStatic
    fun missingSpace(directory: File, needed: Long): Long {
        val free = directory.usableSpace
        // 0 also means that the free space is unknown.
        return if (free == 0L || needed <= 0) 0 else maxOf(needed + RESERVED_BYTES - free, 0)
    }

    /**
     * Copies a local file and removes the incomplete destination if the copy fails.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun copyFile(sourceFile: File, destFile: File) {
        try {
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(destFile).use { output ->
                    OsFileUtils.copy(input, output)
                }
            }
        } catch (e: IOException) {
            Log.e(TAG, "Could not copy file", e)
            destFile.delete()
            throw e
        }
    }

    /**
     * Copies a local file into a content URI opened for writing.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun copyFile(cr: ContentResolver, sourceFile: File, destUri: Uri) {
        try {
            FileInputStream(sourceFile).use { input ->
                cr.openFileDescriptor(destUri, "w")!!.use { pfd ->
                    FileOutputStream(pfd.fileDescriptor).use { output ->
                        OsFileUtils.copy(input, output)
                    }
                }
            }
        } catch (e: IOException) {
            Log.e(TAG, "Could not copy file", e)
            throw e
        }
    }

    /**
     * Returns the display name advertised by a content URI.
     */
    @JvmStatic
    fun queryName(resolver: ContentResolver, uri: Uri): String? = try {
        resolver.query(uri, null, null, null, null)?.use { cursor ->
            cursor.moveToFirst()
            cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
        }
    } catch (_: Exception) {
        null
    }
}

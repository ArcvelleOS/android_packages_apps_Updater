/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.util

import android.ota.nano.OtaPackageMetadata.OtaMetadata
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

class OtaMetadataParser @Throws(IOException::class) constructor(file: File) {
    val devices: List<String>
    val sdkLevel: Int
    val securityPatchLevel: String
    val timestamp: Long
    val isABUpdate: Boolean
    val isFullNonWipingUpdate: Boolean
    val arcvelleChannel: String?

    init {
        val (metadata, channel) = ZipFile(file).use { zip ->
            val marker = zip.getEntry("META-INF/com/android/arcvelle-channel")
            val value = marker?.let {
                if (it.size !in 1L..256L) throw IOException("Invalid channel length")
                zip.getInputStream(it).use { input -> input.readBytes().decodeToString() }
            }
            readMetadata(zip) to value
        }
        arcvelleChannel = channel
        isFullNonWipingUpdate = !metadata.wipe && !metadata.downgrade && !metadata.splDowngrade &&
            metadata.precondition?.build.isNullOrEmpty() &&
            metadata.precondition?.buildIncremental.isNullOrEmpty()
        isABUpdate = when (metadata.type) {
            OtaMetadata.AB -> true
            OtaMetadata.BLOCK -> false
            // OtaMetadata.BRICK -> false
            else -> throw IOException("Unsupported OTA type: ${metadata.type}")
        }

        // OTA generators may put several device aliases in a single repeated field.
        devices = metadata.precondition?.device.orEmpty()
            .flatMap { it.split('|') }
            .filter { it.isNotEmpty() }
            .distinct()
        val postcondition = metadata.postcondition ?: throw IOException("Missing OTA target")
        sdkLevel = postcondition.sdkLevel.toIntOrNull() ?: throw IOException("Invalid OTA SDK")
        securityPatchLevel = postcondition.securityPatchLevel
        timestamp = postcondition.timestamp
    }

    companion object {
        private const val METADATA_PROTO_NAME = "META-INF/com/android/metadata.pb"

        @Throws(IOException::class)
        private fun readMetadata(zipFile: ZipFile): OtaMetadata {
            val entry = zipFile.getEntry(METADATA_PROTO_NAME)
                ?: throw IOException("Couldn't find $METADATA_PROTO_NAME in ${zipFile.name}")

            if (entry.size !in 1L..1048576L) throw IOException("Invalid OTA metadata size")
            return zipFile.getInputStream(entry).use { input ->
                OtaMetadata.parseFrom(input.readBytes())
            }
        }
    }
}

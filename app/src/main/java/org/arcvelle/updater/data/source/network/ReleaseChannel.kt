// SPDX-License-Identifier: Apache-2.0
package org.arcvelle.updater.data.source.network

import org.arcvelle.updater.deviceinfo.DeviceInfoUtils as BuildInfo
import org.arcvelle.updater.util.OtaMetadataParser
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** The build flavor is immutable, even when the user installs Google apps later. */
object ReleaseChannel {
    private val slug = Regex("[a-zA-Z0-9_][a-zA-Z0-9_.-]*")
    private val digest = Regex("[0-9a-f]{64}")

    val enabled: Boolean
        get() = BuildInfo.flavor in setOf("gapps", "vanilla") &&
            BuildInfo.releaseType in setOf("official", "stable") &&
            slug.matches(BuildInfo.branch) && slug.matches(BuildInfo.device)

    @JvmStatic
    val importChannel: String
        get() = listOf(BuildInfo.branch, BuildInfo.device, BuildInfo.flavor)
            .joinToString("/")

    fun acceptsFile(name: String, url: String?, sha: String, size: Long, type: String?): Boolean {
        if (!enabled || !digest.matches(sha) || size <= 0) return false
        return matchesName(name, type) &&
            url == "https://downloads.sourceforge.net/project/arcvelleos/" +
                BuildInfo.downloadPath + "/" + name
    }

    private fun matchesName(name: String, type: String?): Boolean {
        if (type != "official" && type != "stable") return false
        val prefix = "ArcvelleOS-" + BuildInfo.branch + "-" + type + "-"
        val suffix = "-" + BuildInfo.flavor + ".zip"
        val filename = Regex(Regex.escape(prefix) + "(?:[A-Za-z0-9_.]+-)?" +
            Regex.escape(BuildInfo.device) + "-[0-9]{8}" + Regex.escape(suffix))
        return filename.matches(name)
    }

    fun accepts(release: NetworkUpdate): Boolean {
        val file = release.files.singleOrNull() ?: return false
        return release.device == BuildInfo.device && release.branch == BuildInfo.branch &&
            release.flavor == BuildInfo.flavor &&
            release.datetime > BuildInfo.buildDateTimestamp && file.osSdkLevel == BuildInfo.sdkLevel &&
            acceptsFile(file.filename, file.url, file.sha256, file.size, release.type)
    }

    @JvmStatic
    fun sha256(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val bytes = input.read(buffer)
                if (bytes < 0) break
                hash.update(buffer, 0, bytes)
            }
        }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }

    @JvmStatic
    fun verify(file: File, sha: String, size: Long, timestamp: Long) {
        if (!enabled || file.length() != size || !digest.matches(sha) || sha256(file) != sha) {
            throw IOException("Package does not match the release feed")
        }
        verifyMetadata(OtaMetadataParser(file), timestamp)
    }

    private fun verifyMetadata(metadata: OtaMetadataParser, timestamp: Long? = null) {
        when {
            timestamp != null && metadata.timestamp != timestamp -> throw IOException("OTA timestamp differs from feed")
            metadata.timestamp <= BuildInfo.buildDateTimestamp -> throw IOException("OTA is not newer")
            metadata.sdkLevel != BuildInfo.sdkLevel -> throw IOException("Incompatible OTA SDK")
            metadata.isABUpdate != BuildInfo.isABDevice -> throw IOException("Incompatible OTA type")
            BuildInfo.device !in metadata.devices -> throw IOException("Incompatible OTA device")
        }
    }

    /**
     * Only for a private staged file that has passed RecoverySystem.verifyPackage.
     * Online downloads must continue to match the published digest and length.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun verifyLocal(file: File, metadata: OtaMetadataParser, displayName: String?) {
        if (!enabled || !metadata.isFullNonWipingUpdate) {
            throw IOException("A full, non-wiping update is required")
        }
        verifyMetadata(metadata)
        try {
            if (LocalDate.parse(metadata.securityPatchLevel) < LocalDate.parse(BuildInfo.buildSecurityPatch)) {
                throw IOException("Security patch downgrade")
            }
        } catch (e: DateTimeParseException) {
            throw IOException("Invalid security patch date", e)
        }

        // Current packages bind the channel to the whole-file signature. Older builds
        // have no flavor field. Only accept their original Arcvelle release name as
        // a guard against mistakes and explicitly warn that it cannot prove flavor.
        val channel = metadata.arcvelleChannel
        if (channel != null) {
            if (channel != importChannel) throw IOException("Wrong OTA channel")
        } else if (displayName == null ||
            (!matchesName(displayName, "official") && !matchesName(displayName, "stable"))) {
            throw IOException("Missing or mismatched legacy package name")
        }
        if (metadata.isABUpdate) {
            ZipFile(file).use { zip ->
                val payload = zip.getEntry("payload.bin") ?: throw IOException("Missing payload")
                val props = zip.getEntry("payload_properties.txt")
                if (payload.method != ZipEntry.STORED || payload.size < 24L ||
                    payload.compressedSize != payload.size || props == null ||
                    props.size !in 1L..65536L) {
                    throw IOException("Invalid A/B payload")
                }
                zip.getInputStream(payload).use { input ->
                    if (!input.readNBytes(4).contentEquals("CrAU".toByteArray())) {
                        throw IOException("Invalid payload magic")
                    }
                }
                val sizes = zip.getInputStream(props).bufferedReader().useLines { lines ->
                    lines.filter { it.startsWith("FILE_SIZE=") }.toList()
                }
                if (sizes.singleOrNull()?.substringAfter('=')?.toLongOrNull() != payload.size) {
                    throw IOException("Incorrect payload size")
                }
            }
        }
    }
}

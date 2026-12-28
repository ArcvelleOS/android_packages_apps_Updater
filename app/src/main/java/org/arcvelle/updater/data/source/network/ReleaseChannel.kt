// SPDX-License-Identifier: Apache-2.0
package org.arcvelle.updater.data.source.network

import org.arcvelle.updater.deviceinfo.DeviceInfoUtils as BuildInfo
import org.arcvelle.updater.util.OtaMetadataParser
import java.io.File
import java.io.IOException
import java.security.MessageDigest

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
        if (type != "official" && type != "stable") return false
        val prefix = "ArcvelleOS-" + BuildInfo.branch + "-" + type + "-"
        val suffix = "-" + BuildInfo.flavor + ".zip"
        val filename = Regex(Regex.escape(prefix) + "(?:[A-Za-z0-9_.]+-)?" +
            Regex.escape(BuildInfo.device) + "-[0-9]{8}" + Regex.escape(suffix))
        return filename.matches(name) &&
            url == "https://downloads.sourceforge.net/project/arcvelleos/" +
                BuildInfo.downloadPath + "/" + name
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
        verifyMetadata(file, timestamp)
    }

    private fun verifyMetadata(file: File, timestamp: Long) {
        val metadata = OtaMetadataParser(file)
        when {
            metadata.timestamp != timestamp -> throw IOException("OTA timestamp differs from feed")
            timestamp <= BuildInfo.buildDateTimestamp -> throw IOException("OTA is not newer")
            metadata.sdkLevel != BuildInfo.sdkLevel -> throw IOException("Incompatible OTA SDK")
            metadata.isABUpdate != BuildInfo.isABDevice -> throw IOException("Incompatible OTA type")
            BuildInfo.device !in metadata.devices -> throw IOException("Incompatible OTA device")
        }
    }

    @JvmStatic
    fun verifyImport(file: File, source: UpdatesNetworkDataSource) {
        val releases = source.fetchUpdates().filter { it.files.single().size == file.length() }
        if (releases.isEmpty()) throw IOException("No matching updates in this channel")
        val hash = sha256(file)
        val release = releases.firstOrNull { it.files.single().sha256 == hash }
            ?: throw IOException("This update is for another release channel")
        verifyMetadata(file, release.datetime)
    }
}

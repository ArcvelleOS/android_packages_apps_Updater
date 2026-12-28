/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.arcvelle.updater.data.source.network

import android.content.Context
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.arcvelle.updater.R
import org.arcvelle.updater.deviceinfo.DeviceInfoUtils
import java.io.IOException
import java.util.concurrent.TimeUnit

class UpdatesNetworkDataSource(private val context: Context) {
    private val serverUrl: String
        get() {
            if (!ReleaseChannel.enabled) throw IOException("Unsupported Arcvelle channel")
            return context.getString(R.string.updater_server_url)
                .replace("{device}", DeviceInfoUtils.device)
                .replace("{flavor}", DeviceInfoUtils.flavor)
        }

    private val client = OkHttpClient.Builder()
        .callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    data class Changelog(val text: String, val savedAt: Long? = null)

    fun fetchChangelog(): Changelog {
        if (!ReleaseChannel.enabled) throw IOException("Unsupported device")
        val cache = context.getSharedPreferences("release_notes", Context.MODE_PRIVATE)
        val key = ReleaseChannel.importChannel
        return try {
            val text = downloadChangelog()
            cache.edit().putString(key, text).putLong("$key:time", System.currentTimeMillis()).apply()
            Changelog(text)
        } catch (error: IOException) {
            val text = cache.getString(key, null) ?: throw error
            Changelog(text, cache.getLong("$key:time", 0))
        }
    }

    private fun downloadChangelog(): String {
        val url = context.getString(R.string.menu_changelog_url, DeviceInfoUtils.device)
        val request = Request.Builder().url(url).build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Release notes unavailable")
            val source = response.body?.source() ?: throw IOException("Empty response")
            if (source.request(65537L)) throw IOException("Release notes exceed 64 KiB")
            source.readUtf8().removePrefix("\uFEFF").trim().ifBlank { throw IOException("Empty release notes") }
        }
    }

    fun fetchUpdates(): List<NetworkUpdate> {
        val request = Request.Builder()
            .url(serverUrl)
            .build()

        val responseBody = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Unexpected HTTP status: ${response.code}")
            }

            response.body?.string() ?: throw IOException("Empty response body")
        }

        return Json.decodeFromString<List<NetworkUpdate>>(responseBody)
            .filter { ReleaseChannel.accepts(it) }
    }
}

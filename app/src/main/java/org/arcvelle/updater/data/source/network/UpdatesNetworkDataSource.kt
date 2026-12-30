/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.arcvelle.updater.data.source.network

import android.content.Context
import android.util.Log
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.arcvelle.updater.R
import org.arcvelle.updater.deviceinfo.DeviceInfoUtils
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.TimeUnit

/** This device or build type has nothing published yet. Not a network or server problem. */
class NotPublishedException : IOException("Nothing published for this build")

class UpdatesNetworkDataSource(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    data class Changelog(val text: String, val savedAt: Long? = null)

    fun fetchChangelog(): Changelog {
        val cache = context.getSharedPreferences("release_notes", Context.MODE_PRIVATE)
        val key = ReleaseChannel.importChannel
        return try {
            val text = download("changelog.txt").removePrefix("\uFEFF").trim()
                .ifBlank { throw NotPublishedException() }
            cache.edit().putString(key, text).putLong("$key:time", System.currentTimeMillis()).apply()
            Changelog(text)
        } catch (error: NotPublishedException) {
            throw error
        } catch (error: IOException) {
            val text = cache.getString(key, null) ?: throw error
            Changelog(text, cache.getLong("$key:time", 0))
        }
    }

    fun fetchUpdates(): List<NetworkUpdate> =
        Json.decodeFromString<List<NetworkUpdate>>(download("${DeviceInfoUtils.flavor}.json"))
            .filter { ReleaseChannel.accepts(it) }

    /** Reads a file of this device from the OTA repository, trying the second address if needed. */
    private fun download(file: String): String {
        if (!ReleaseChannel.enabled) throw IOException("Unsupported Arcvelle channel")
        val path = "${DeviceInfoUtils.device}/$file"
        return try {
            get(context.getString(R.string.ota_repository_url, path))
        } catch (error: NotPublishedException) {
            throw error
        } catch (error: IOException) {
            Log.w(TAG, "Trying the second address for $path", error)
            get(context.getString(R.string.ota_repository_fallback_url, path))
        }
    }

    private fun get(url: String): String {
        val request = Request.Builder().url(url)
            .header("Accept", "application/vnd.github.raw")
            .build()
        return client.newCall(request).execute().use { response ->
            if (response.code == HttpURLConnection.HTTP_NOT_FOUND) throw NotPublishedException()
            if (!response.isSuccessful) throw IOException("Unexpected HTTP status: ${response.code}")
            val source = response.body?.source() ?: throw IOException("Empty response body")
            if (source.request(MAX_BYTES + 1)) throw IOException("Response exceeds 64 KiB")
            source.readUtf8()
        }
    }

    private companion object {
        const val TAG = "UpdatesNetworkDataSource"
        const val MAX_BYTES = 64L * 1024
    }
}

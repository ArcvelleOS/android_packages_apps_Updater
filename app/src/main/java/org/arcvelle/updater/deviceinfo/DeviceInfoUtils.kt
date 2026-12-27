/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.deviceinfo

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemProperties
import com.android.settingslib.DeviceInfoUtils as SettingsLibDeviceInfoUtils

object DeviceInfoUtils : SettingsLibDeviceInfoUtils() {

    private const val PROP_AB_DEVICE = "ro.build.ab_update"
    private const val PROP_BUILD_DATE = "ro.build.date.utc"
    private const val PROP_BUILD_VERSION = "ro.aospa.version"
    private const val PROP_BUILD_VERSION_INCREMENTAL = "ro.build.version.incremental"
    private const val PROP_DEVICE = "ro.aospa.device"
    private const val PROP_RELEASE_TYPE = "ro.aospa.build.variant"
    private const val PROP_UPDATE_RECOVERY = "persist.vendor.recovery_update"

    // Read-only
    val androidVersion: String = Build.VERSION.RELEASE

    val buildSecurityPatch: String = Build.VERSION.SECURITY_PATCH

    val sdkLevel: Int = Build.VERSION.SDK_INT

    @JvmStatic
    val buildDateTimestamp: Long = SystemProperties.getLong(PROP_BUILD_DATE, 0)

    @JvmStatic
    val buildVersion: String = SystemProperties.get(PROP_BUILD_VERSION, "")

    @JvmStatic
    val buildVersionIncremental: String = SystemProperties.get(PROP_BUILD_VERSION_INCREMENTAL, "")

    @JvmStatic
    val device: String = SystemProperties.get(PROP_DEVICE)

    @JvmStatic
    val isABDevice: Boolean = SystemProperties.getBoolean(PROP_AB_DEVICE, false)

    @JvmStatic
    val releaseType: String = SystemProperties.get(PROP_RELEASE_TYPE)

    val branch: String = SystemProperties.get("ro.aospa.version.major")
    val flavor: String = SystemProperties.get("ro.aospa.build.flavor")
    val downloadPath: String = "$branch/$device" + if (flavor == "vanilla") "/vanilla" else ""

    // Play services and microG share the same package ID. User-installed apps survive OTAs.
    @JvmStatic
    fun needsAddonReflash(context: Context): Boolean {
        if (flavor != "vanilla") return false
        val pm = context.packageManager
        return listOf("com.google.android.gms", "com.google.android.gsf", "com.android.vending")
            .any { name ->
                try {
                    pm.getApplicationInfo(name, PackageManager.MATCH_SYSTEM_ONLY or
                        PackageManager.MATCH_DISABLED_COMPONENTS).isSystemApp()
                } catch (_: PackageManager.NameNotFoundException) {
                    false
                }
            }
    }

    // Mutable at runtime
    @JvmStatic
    val isDowngradingAllowed: Boolean
        get() = false

    @JvmStatic
    val isMajorUpdateAllowed: Boolean
        get() = false

    @JvmStatic
    var isRecoveryUpdateEnabled: Boolean
        get() = SystemProperties.getBoolean(PROP_UPDATE_RECOVERY, false)
        set(value) = SystemProperties.set(PROP_UPDATE_RECOVERY, value.toString())
}

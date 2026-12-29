/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.deviceinfo

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemProperties
import androidx.preference.PreferenceManager
import java.io.File
import org.arcvelle.updater.misc.Constants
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

    private val corePackages = listOf("com.google.android.gms", "com.google.android.gsf", "com.android.vending")

    // Play services and microG share the same package ID. User-installed apps survive OTAs.
    @JvmStatic
    fun hasSystemAddons(context: Context): Boolean {
        if (flavor != "vanilla") return false
        val pm = context.packageManager
        return corePackages
            .any { name ->
                try {
                    pm.getApplicationInfo(name, PackageManager.MATCH_SYSTEM_ONLY or
                        PackageManager.MATCH_DISABLED_COMPONENTS).isSystemApp()
                } catch (_: PackageManager.NameNotFoundException) {
                    false
                }
            }
    }

    // Ask for the factory APK even when a Play Store update lives on /data.
    // A full restore must include every installed core package, including GMS
    // when its APK is delivered inside the MindTheGapps system APEX.
    @JvmStatic
    fun addonRestoreRequest(context: Context): String? {
        if (!isABDevice || flavor != "vanilla" || releaseType !in setOf("official", "stable") ||
            SystemProperties.get("ro.aospa.ota.addons") != "1" ||
            SystemProperties.get("ro.boot.verifiedbootstate") != "orange"
        ) return null
        val scripts = File("/system/addon.d").list()?.filter { it.endsWith(".sh") } ?: return null
        val known = setOf("30-gapps.sh", "70-fakegapps.sh", "00-1-microg.sh")
        // NikGapps uses priority 07 for its setup and restore pair. Leave
        // unrelated 07 scripts on the recovery path.
        val module = Regex("""(05|09|10)-[0-9]{2,}-[a-zA-Z0-9_.+-]+\.sh""")
        val setup = Regex("""07-[0-9]{2,}-(PixelSetupWizard|(SetupWizard|GoogleRestore)(Pixel)?)\.sh""")
        if (scripts.isEmpty() ||
            scripts.any { it !in known && !module.matches(it) && !setup.matches(it) }
        ) return null

        val paths = mutableSetOf<String>()
        val pm = context.packageManager
        for (name in corePackages) {
            try {
                val flags = PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DISABLED_COMPONENTS
                if (!pm.getApplicationInfo(name, flags).isSystemApp()) continue
                val apk = try {
                    pm.getPackageInfo(name, flags or PackageManager.MATCH_FACTORY_ONLY)
                        .applicationInfo?.sourceDir
                } catch (_: PackageManager.NameNotFoundException) {
                    return null
                } ?: return null
                paths += when {
                    apk.startsWith("/apex/com.google.android.gmssystem/") ||
                        apk.startsWith("/apex/com.google.android.gmssystem@") ->
                        "/product/apex/com.google.android.gmssystem.prodvic.apex"
                    apk.startsWith("/system/product/") || apk.startsWith("/system/system_ext/") ->
                        apk.removePrefix("/system")
                    apk.startsWith("/system/") || apk.startsWith("/product/") ||
                        apk.startsWith("/system_ext/") -> apk
                    else -> return null
                }
            } catch (_: PackageManager.NameNotFoundException) {
                continue
            }
        }
        return paths.takeIf { it.isNotEmpty() }?.joinToString(",")
    }

    // Only the specific update that requested and completed restoration may
    // skip recovery. Do not infer success from the presence of a script.
    @JvmStatic
    fun needsAddonReflash(context: Context): Boolean {
        if (!hasSystemAddons(context)) return false
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val pending = prefs.getString(Constants.PREF_NEEDS_REBOOT_ID, null) ?: return true
        return prefs.getString(Constants.PREF_RESTORE_ADDONS_ID, null) != pending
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

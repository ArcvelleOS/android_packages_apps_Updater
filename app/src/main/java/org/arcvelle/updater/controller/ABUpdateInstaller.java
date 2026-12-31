/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.arcvelle.updater.controller;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.ServiceSpecificException;
import android.os.UpdateEngine;
import android.os.UpdateEngineCallback;
import android.text.TextUtils;
import android.util.Log;
import android.util.jar.StrictJarFile;

import androidx.preference.PreferenceManager;

import org.arcvelle.updater.UpdaterApplication;
import org.arcvelle.updater.data.Update;
import org.arcvelle.updater.data.UpdateStatus;
import org.arcvelle.updater.data.UserPreferencesRepository;
import org.arcvelle.updater.deviceinfo.DeviceInfoUtils;
import org.arcvelle.updater.download.SingleRangeHttpFetcher;
import org.arcvelle.updater.misc.Constants;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;

class ABUpdateInstaller {

    private static final String TAG = "ABUpdateInstaller";

    private static final String PREF_INSTALLING_AB_ID = "installing_ab_id";
    private static final String PREF_INSTALLING_SUSPENDED_AB_ID = "installing_suspended_ab_id";

    // android.os.UpdateEngine does not expose update_engine's kUserCanceled.
    private static final int USER_CANCELLED = 48;

    private static ABUpdateInstaller sInstance = null;

    private final UpdaterController mUpdaterController;
    private final UserPreferencesRepository mUserPreferencesRepository;
    private final Context mContext;
    private String mDownloadId;

    private final UpdateEngine mUpdateEngine;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private boolean mBound;
    private boolean mReconnecting;
    private boolean mCancelling;

    private boolean mFinalizing;
    private int mProgress;

    private final UpdateEngineCallback mUpdateEngineCallback = new UpdateEngineCallback() {

        @Override
        public void onStatusUpdate(int status, float percent) {
            if (mDownloadId == null) return;
            boolean reconnecting = mReconnecting;
            mReconnecting = false;
            Update update = mUpdaterController.getUpdate(mDownloadId);
            if (update == null) {
                // A missing list entry does not mean the engine has stopped.
                if (status == UpdateEngine.UpdateStatusConstants.UPDATED_NEED_REBOOT) {
                    installationDone(true);
                } else if (reconnecting && status == UpdateEngine.UpdateStatusConstants.IDLE) {
                    installationDone(false);
                }
                return;
            }

            switch (status) {
                case UpdateEngine.UpdateStatusConstants.DOWNLOADING:
                case UpdateEngine.UpdateStatusConstants.FINALIZING: {
                    // A queued progress event or a rebind must not undo Pause.
                    if (mCancelling || !hasActiveInstall()) return;
                    mProgress = Math.round(percent * 100);
                    mFinalizing = status == UpdateEngine.UpdateStatusConstants.FINALIZING;
                    if (isInstallingUpdateSuspended(mContext)) {
                        if (update.getStatus() != UpdateStatus.INSTALLATION_SUSPENDED) {
                            showPaused(update);
                        }
                        return;
                    }
                    if (update.getStatus() != UpdateStatus.INSTALLING) {
                        update = update.withStatus(UpdateStatus.INSTALLING);
                        mUpdaterController.setUpdate(mDownloadId, update);
                        mUpdaterController.notifyUpdateChange(mDownloadId);
                    }
                    update = update.toBuilder()
                            .setInstallProgress(mProgress)
                            .setFinalizing(mFinalizing)
                            .build();
                    mUpdaterController.setUpdate(mDownloadId, update);
                    mUpdaterController.notifyInstallProgress(mDownloadId);
                }
                break;

                case UpdateEngine.UpdateStatusConstants.UPDATED_NEED_REBOOT: {
                    installationDone(true);
                    update = update.toBuilder()
                            .setInstallProgress(0)
                            .setStatus(UpdateStatus.UPDATED_NEED_REBOOT)
                            .build();
                    mUpdaterController.setUpdate(mDownloadId, update);
                    mUpdaterController.notifyUpdateChange(mDownloadId);
                }
                break;

                case UpdateEngine.UpdateStatusConstants.IDLE: {
                    // A fresh bind can deliver the old IDLE after applyPayload().
                    if (reconnecting && hasActiveInstall()) {
                        installationDone(false);
                        mUpdaterController.setUpdate(mDownloadId, update.toBuilder()
                                .setInstallProgress(0)
                                .setFinalizing(false)
                                .setStatus(UpdateStatus.INSTALLATION_CANCELLED)
                                .build());
                        mUpdaterController.notifyUpdateChange(mDownloadId);
                    }
                }
                break;
            }
        }

        @Override
        public void onPayloadApplicationComplete(int errorCode) {
            if (errorCode != UpdateEngine.ErrorCodeConstants.SUCCESS && mDownloadId != null) {
                if (!hasActiveInstall()) return;
                Update update = mUpdaterController.getUpdate(mDownloadId);
                // Postinstall errors can also come from the ROM itself. Only offer
                // add-on guidance for a restore requested by this installation.
                SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(mContext);
                boolean restoreRequested = mDownloadId.equals(
                        prefs.getString(Constants.PREF_RESTORE_ADDONS_ID, null));
                installationDone(false);
                if (update == null) return;
                if (errorCode != USER_CANCELLED) {
                    Log.e(TAG, "Update engine failed with error " + errorCode);
                }
                boolean addonPostinstall = restoreRequested
                        && errorCode == UpdateEngine.ErrorCodeConstants.POST_INSTALL_RUNNER_ERROR;
                mUpdaterController.setUpdate(mDownloadId, update.toBuilder()
                        .setFinalizing(false)
                        .setInstallProgress(0)
                        .setStatus(errorCode == USER_CANCELLED ? UpdateStatus.INSTALLATION_CANCELLED
                                : addonPostinstall ? UpdateStatus.ADDON_INSTALLATION_FAILED
                                : UpdateStatus.INSTALLATION_FAILED)
                        .build());
                mUpdaterController.notifyUpdateChange(mDownloadId);
            }
        }
    };

    static synchronized boolean isInstallingUpdate(Context context) {
        SharedPreferences pref = PreferenceManager.getDefaultSharedPreferences(context);
        return pref.getString(ABUpdateInstaller.PREF_INSTALLING_AB_ID, null) != null ||
                pref.getString(Constants.PREF_NEEDS_REBOOT_ID, null) != null;
    }

    static synchronized boolean isInstallingUpdate(Context context, String downloadId) {
        SharedPreferences pref = PreferenceManager.getDefaultSharedPreferences(context);
        return downloadId.equals(pref.getString(ABUpdateInstaller.PREF_INSTALLING_AB_ID, null)) ||
                TextUtils.equals(pref.getString(Constants.PREF_NEEDS_REBOOT_ID, null), downloadId);
    }

    static synchronized boolean isInstallingUpdateSuspended(Context context) {
        SharedPreferences pref = PreferenceManager.getDefaultSharedPreferences(context);
        String active = pref.getString(PREF_INSTALLING_AB_ID, null);
        return active != null && active.equals(
                pref.getString(PREF_INSTALLING_SUSPENDED_AB_ID, null));
    }

    static synchronized boolean isWaitingForReboot(Context context, String downloadId) {
        String waitingId = PreferenceManager.getDefaultSharedPreferences(context)
                .getString(Constants.PREF_NEEDS_REBOOT_ID, null);
        return TextUtils.equals(waitingId, downloadId);
    }

    private boolean shouldEnablePerformanceMode(boolean userPreferenceEnabled) {
        return ((UpdaterApplication) mContext).getBatteryMonitor()
                .getCurrentBatteryState().isAcCharging()
                || userPreferenceEnabled;
    }

    private void applyPerformanceMode(boolean userPreferenceEnabled) {
        try {
            mUpdateEngine.setPerformanceMode(shouldEnablePerformanceMode(userPreferenceEnabled));
        } catch (Throwable e) {
            Log.w(TAG, "Could not set performance mode", e);
        }
    }

    private ABUpdateInstaller(Context context, UpdaterController updaterController,
            UserPreferencesRepository userPreferencesRepository) {
        mUpdaterController = updaterController;
        mUserPreferencesRepository = userPreferencesRepository;
        mContext = context.getApplicationContext();
        mUpdateEngine = new UpdateEngine();
    }

    static synchronized ABUpdateInstaller getInstance(Context context,
            UpdaterController updaterController,
            UserPreferencesRepository userPreferencesRepository) {
        if (sInstance == null) {
            sInstance = new ABUpdateInstaller(context, updaterController,
                    userPreferencesRepository);
        }
        return sInstance;
    }

    public void install(String downloadId) {
        if (isInstallingUpdate(mContext)) {
            Log.e(TAG, "Already installing an update");
            return;
        }

        mDownloadId = downloadId;

        Update update = mUpdaterController.getUpdate(downloadId);
        if (update == null || !update.hasVerifiedPackage()) {
            Log.w(TAG, "Verified update is no longer available");
            return;
        }
        install(update.getFile(), downloadId);
    }

    private void install(File file, String downloadId) {
        if (!file.exists()) {
            Log.e(TAG, "The given update doesn't exist");
            Update update = mUpdaterController.getUpdate(downloadId);
            mUpdaterController.setUpdate(downloadId,
                    update.withStatus(UpdateStatus.INSTALLATION_FAILED));
            mUpdaterController.notifyUpdateChange(downloadId);
            return;
        }

        final long offset;
        final long size;
        final String[] headerKeyValuePairs;
        try {
            // Whole-file OTA verification has already succeeded. Use libziparchive to locate
            // the entry data in the local header, independently of central directory ordering,
            // variable-length UTF-8 names, alignment padding and preceding data descriptors.
            StrictJarFile archive = new StrictJarFile(file.getAbsolutePath(),
                    /* verify JAR signatures= */ false, /* enforce APK rollback= */ true);
            try {
                ZipEntry payload = archive.findEntry(Constants.AB_PAYLOAD_BIN_PATH);
                ZipEntry properties = archive.findEntry(Constants.AB_PAYLOAD_PROPERTIES_PATH);
                if (payload == null || payload.getMethod() != ZipEntry.STORED
                        || payload.getSize() != payload.getCompressedSize() || properties == null) {
                    throw new IOException("Missing properties or unsupported OTA payload");
                }
                offset = payload.getDataOffset();
                size = payload.getSize();
                if (offset <= 0 || size <= 0 || size > file.length() - offset) {
                    throw new IOException("Invalid OTA payload range");
                }
                try (InputStream is = archive.getInputStream(properties);
                     BufferedReader reader = new BufferedReader(
                             new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    List<String> lines = new ArrayList<>();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (!line.isEmpty()) lines.add(line);
                    }
                    if (lines.isEmpty()) throw new IOException("Empty OTA payload properties");
                    headerKeyValuePairs = lines.toArray(new String[0]);
                }
            } finally {
                archive.close();
            }
        } catch (IOException | IllegalArgumentException | SecurityException e) {
            Log.e(TAG, "Could not prepare the verified OTA", e);
            Update update = mUpdaterController.getUpdate(downloadId);
            if (update != null) {
                mUpdaterController.setUpdate(downloadId,
                        update.withStatus(UpdateStatus.INSTALLATION_FAILED));
                mUpdaterController.notifyUpdateChange(downloadId);
            }
            return;
        }

        String zipFileUri = "file://" + file.getAbsolutePath();
        applyUpdate(zipFileUri, offset, size, headerKeyValuePairs);
    }

    public void installStreaming(String downloadId) {
        if (isInstallingUpdate(mContext)) {
            Log.e(TAG, "Already installing an update");
            return;
        }

        mDownloadId = downloadId;

        Update update = mUpdaterController.getUpdate(mDownloadId);
        String downloadUrl = update.getDownloadUrl();

        new Thread(() -> {
            try {
                String[] headerKeyValuePairs = fetchPayloadProperties(downloadUrl,
                        update.getPayloadPropertiesOffset(),
                        update.getPayloadPropertiesSize());
                // Serialize starting the install with controls and engine callbacks.
                mHandler.post(() -> {
                    if (!downloadId.equals(mDownloadId) || isInstallingUpdate(mContext)) return;
                    try {
                        applyUpdate(downloadUrl, update.getPayloadOffset(),
                                update.getPayloadSize(), headerKeyValuePairs);
                    } catch (ServiceSpecificException e) {
                        Log.e(TAG, "Could not start streaming update", e);
                        mUpdaterController.setUpdate(downloadId,
                                update.withStatus(UpdateStatus.INSTALLATION_FAILED));
                        mUpdaterController.notifyUpdateChange(downloadId);
                    }
                });
            } catch (IOException e) {
                Log.e(TAG, "Could not prepare streaming update", e);
                mHandler.post(() -> {
                    if (!downloadId.equals(mDownloadId) || isInstallingUpdate(mContext)) return;
                    mUpdaterController.setUpdate(downloadId,
                            update.withStatus(UpdateStatus.INSTALLATION_FAILED));
                    mUpdaterController.notifyUpdateChange(downloadId);
                });
            }
        }, "UpdaterStreamingInstall").start();
    }

    private String[] fetchPayloadProperties(String downloadUrl, long offset, long size)
            throws IOException {
        SingleRangeHttpFetcher fetcher = new SingleRangeHttpFetcher(downloadUrl);
        byte[] data = fetcher.download(offset, size);
        return new String(data, StandardCharsets.UTF_8).split("\n");
    }

    private void applyUpdate(String url, long offset, long size,
            String[] headerKeyValuePairs) {
        mProgress = 0;
        mFinalizing = false;
        mReconnecting = false;
        if (!mBound) {
            mBound = mUpdateEngine.bind(mUpdateEngineCallback, mHandler);
            if (!mBound) {
                Log.e(TAG, "Could not bind");
                Update update = mUpdaterController.getUpdate(mDownloadId);
                mUpdaterController.setUpdate(mDownloadId,
                        update.withStatus(UpdateStatus.INSTALLATION_FAILED));
                mUpdaterController.notifyUpdateChange(mDownloadId);
                return;
            }
        }

        applyPerformanceMode(mUserPreferencesRepository.getAbPerfModeBlocking());

        // This request comes from the installed system, never the downloaded ZIP.
        final String restore = DeviceInfoUtils.addonRestoreRequest(mContext);
        List<String> headers = new ArrayList<>();
        for (String header : headerKeyValuePairs) {
            if (!header.startsWith("ARCVELLE_ADDONS=")) headers.add(header);
        }
        if (restore != null) headers.add("ARCVELLE_ADDONS=" + restore);
        PreferenceManager.getDefaultSharedPreferences(mContext).edit()
                .remove(Constants.PREF_RESTORE_ADDONS_ID)
                .apply();
        try {
            mUpdateEngine.applyPayload(url, offset, size, headers.toArray(new String[0]));
        } catch (ServiceSpecificException e) {
            if (e.errorCode == 66 /* kUpdateAlreadyInstalled */) {
                installationDone(true);
                Update update = mUpdaterController.getUpdate(mDownloadId);
                mUpdaterController.setUpdate(mDownloadId,
                        update.withStatus(UpdateStatus.UPDATED_NEED_REBOOT));
                mUpdaterController.notifyUpdateChange(mDownloadId);
                return;
            }
            throw e;
        }

        PreferenceManager.getDefaultSharedPreferences(mContext).edit()
                .remove(PREF_INSTALLING_SUSPENDED_AB_ID)
                .putString(PREF_INSTALLING_AB_ID, mDownloadId)
                .putString(Constants.PREF_RESTORE_ADDONS_ID, restore == null ? null : mDownloadId)
                .apply();
        Update update = mUpdaterController.getUpdate(mDownloadId);
        if (update == null) return;
        mUpdaterController.setUpdate(mDownloadId, update.toBuilder()
                .setStatus(UpdateStatus.INSTALLING)
                .setInstallProgress(0)
                .setFinalizing(false)
                .build());
        mUpdaterController.notifyUpdateChange(mDownloadId);
    }

    public void reconnect() {
        if (!isInstallingUpdate(mContext)) {
            Log.e(TAG, "reconnect: Not installing any update");
            return;
        }

        if (mBound) {
            return;
        }

        mDownloadId = PreferenceManager.getDefaultSharedPreferences(mContext)
                .getString(PREF_INSTALLING_AB_ID, null);

        // We will get a status notification as soon as we are connected
        mReconnecting = true;
        mBound = mUpdateEngine.bind(mUpdateEngineCallback, mHandler);
        if (!mBound) {
            Log.e(TAG, "Could not bind");
            return;
        }

        applyPerformanceMode(mUserPreferencesRepository.getAbPerfModeBlocking());
    }

    private boolean hasActiveInstall() {
        return mDownloadId != null && mDownloadId.equals(
                PreferenceManager.getDefaultSharedPreferences(mContext)
                        .getString(PREF_INSTALLING_AB_ID, null));
    }

    private void installationDone(boolean needsReboot) {
        mCancelling = false;
        SharedPreferences.Editor editor = PreferenceManager.getDefaultSharedPreferences(mContext)
                .edit()
                .putString(Constants.PREF_NEEDS_REBOOT_ID, needsReboot ? mDownloadId : null)
                .remove(PREF_INSTALLING_SUSPENDED_AB_ID)
                .remove(PREF_INSTALLING_AB_ID);
        if (needsReboot) {
            // The next boot compares these to notice a fallback to the old slot. The update is
            // unknown if the engine answers before the list is loaded.
            Update update = mUpdaterController.getUpdate(mDownloadId);
            editor.putLong(Constants.PREF_INSTALL_OLD_TIMESTAMP,
                            DeviceInfoUtils.getBuildDateTimestamp())
                    .putLong(Constants.PREF_INSTALL_NEW_TIMESTAMP,
                            update != null ? update.getTimestamp() : 0)
                    .remove(Constants.PREF_INSTALL_PACKAGE_PATH)
                    .putBoolean(Constants.PREF_INSTALL_AGAIN, false)
                    .putBoolean(Constants.PREF_INSTALL_NOTIFIED, false);
        } else {
            editor.remove(Constants.PREF_RESTORE_ADDONS_ID);
        }
        editor.apply();
    }

    private boolean canControlInstall() {
        return mBound && !mCancelling && hasActiveInstall();
    }

    public void cancel() {
        if (!canControlInstall()) return;
        try {
            mUpdateEngine.cancel();
            // Snapshot cleanup may still be running. Allow a retry only after
            // the engine confirms cancellation in onPayloadApplicationComplete.
            mCancelling = true;
        } catch (ServiceSpecificException e) {
            Log.w(TAG, "Update engine declined cancellation", e);
        }
    }

    private void showPaused(Update update) {
        mUpdaterController.setUpdate(mDownloadId, update.toBuilder()
                .setStatus(UpdateStatus.INSTALLATION_SUSPENDED)
                .setInstallProgress(mProgress)
                .setFinalizing(mFinalizing)
                .build());
        mUpdaterController.notifyUpdateChange(mDownloadId);
    }

    public void suspend() {
        if (!canControlInstall() || isInstallingUpdateSuspended(mContext)) return;
        try {
            mUpdateEngine.suspend();
        } catch (ServiceSpecificException e) {
            Log.w(TAG, "Update engine declined pause", e);
            return;
        }
        PreferenceManager.getDefaultSharedPreferences(mContext).edit()
                .putString(PREF_INSTALLING_SUSPENDED_AB_ID, mDownloadId)
                .apply();
        Update update = mUpdaterController.getUpdate(mDownloadId);
        if (update != null) showPaused(update);
    }

    public void resume() {
        if (!canControlInstall() || !isInstallingUpdateSuspended(mContext)) return;
        try {
            mUpdateEngine.resume();
        } catch (ServiceSpecificException e) {
            Log.w(TAG, "Update engine declined resume", e);
            return;
        }
        PreferenceManager.getDefaultSharedPreferences(mContext).edit()
                .remove(PREF_INSTALLING_SUSPENDED_AB_ID)
                .apply();
        Update update = mUpdaterController.getUpdate(mDownloadId);
        if (update == null) return;
        mUpdaterController.setUpdate(mDownloadId, update.toBuilder()
                .setStatus(UpdateStatus.INSTALLING)
                .setInstallProgress(mProgress)
                .setFinalizing(mFinalizing)
                .build());
        mUpdaterController.notifyUpdateChange(mDownloadId);
        mUpdaterController.notifyInstallProgress(mDownloadId);
    }
}

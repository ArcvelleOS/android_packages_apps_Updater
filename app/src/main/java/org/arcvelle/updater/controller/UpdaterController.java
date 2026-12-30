/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.arcvelle.updater.controller;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import org.arcvelle.updater.UpdaterApplication;
import org.arcvelle.updater.data.Update;
import org.arcvelle.updater.data.UpdateStatus;
import org.arcvelle.updater.data.UserPreferencesRepository;
import org.arcvelle.updater.data.source.local.UpdatesLocalDataSource;
import org.arcvelle.updater.data.source.local.UpdatesDatabase;
import org.arcvelle.updater.download.DownloadClient;
import org.arcvelle.updater.misc.Utils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class UpdaterController {

    public static final String ACTION_DOWNLOAD_PROGRESS = "action_download_progress";
    public static final String ACTION_INSTALL_PROGRESS = "action_install_progress";
    public static final String ACTION_UPDATE_REMOVED = "action_update_removed";
    public static final String ACTION_UPDATE_STATUS = "action_update_status_change";
    public static final String EXTRA_DOWNLOAD_ID = "extra_download_id";

    private final String TAG = "UpdaterController";

    private static UpdaterController sUpdaterController;

    private static final int MAX_REPORT_INTERVAL_MS = 1000;

    private final Context mContext;
    private final UpdatesLocalDataSource mUpdatesLocalDataSource;

    private final PowerManager.WakeLock mWakeLock;

    private final File mDownloadRoot;

    private int mActiveDownloads = 0;
    private final Set<String> mVerifyingUpdates = ConcurrentHashMap.newKeySet();

    public static synchronized UpdaterController getInstance(Context context) {
        if (sUpdaterController == null) {
            UserPreferencesRepository userPreferencesRepository =
                    ((UpdaterApplication) context.getApplicationContext())
                            .getUserPreferencesRepository();
            sUpdaterController = new UpdaterController(context, userPreferencesRepository);
        }
        return sUpdaterController;
    }

    private UpdaterController(Context context, UserPreferencesRepository userPreferencesRepository) {
        mUpdatesLocalDataSource =
                new UpdatesLocalDataSource(UpdatesDatabase.getInstance(context).updateDao());
        mDownloadRoot = Utils.getDownloadPath(context);
        PowerManager powerManager = context.getSystemService(PowerManager.class);
        mWakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Updater:wakelock");
        mWakeLock.setReferenceCounted(false);
        mContext = context.getApplicationContext();

        new Thread(() -> {
            Utils.cleanupDownloadsDir(context, userPreferencesRepository);
            for (Update update : mUpdatesLocalDataSource.getUpdates()) {
                addUpdate(update, false);
            }
        }).start();
    }

    private static class DownloadEntry {
        Update mUpdate;
        DownloadClient mDownloadClient;
        private DownloadEntry(Update update) {
            mUpdate = update;
        }
    }

    private final Map<String, DownloadEntry> mDownloads = new ConcurrentHashMap<>();

    void notifyUpdateChange(String downloadId) {
        Intent intent = new Intent();
        intent.setAction(ACTION_UPDATE_STATUS);
        intent.setPackage(mContext.getPackageName());
        intent.putExtra(EXTRA_DOWNLOAD_ID, downloadId);
        mContext.sendBroadcast(intent);
    }

    void notifyUpdateDelete(String downloadId) {
        Intent intent = new Intent();
        intent.setAction(ACTION_UPDATE_REMOVED);
        intent.setPackage(mContext.getPackageName());
        intent.putExtra(EXTRA_DOWNLOAD_ID, downloadId);
        mContext.sendBroadcast(intent);
    }

    void notifyDownloadProgress(String downloadId) {
        Intent intent = new Intent();
        intent.setAction(ACTION_DOWNLOAD_PROGRESS);
        intent.setPackage(mContext.getPackageName());
        intent.putExtra(EXTRA_DOWNLOAD_ID, downloadId);
        mContext.sendBroadcast(intent);
    }

    void notifyInstallProgress(String downloadId) {
        Intent intent = new Intent();
        intent.setAction(ACTION_INSTALL_PROGRESS);
        intent.setPackage(mContext.getPackageName());
        intent.putExtra(EXTRA_DOWNLOAD_ID, downloadId);
        mContext.sendBroadcast(intent);
    }

    private void tryReleaseWakelock() {
        if (!hasActiveDownloads() && mVerifyingUpdates.isEmpty()) {
            mWakeLock.release();
        }
    }

    private void addDownloadClient(DownloadEntry entry, DownloadClient downloadClient) {
        if (entry.mDownloadClient != null) {
            return;
        }
        entry.mDownloadClient = downloadClient;
        mActiveDownloads++;
    }

    private void removeDownloadClient(DownloadEntry entry) {
        if (entry.mDownloadClient == null) {
            return;
        }
        entry.mDownloadClient = null;
        mActiveDownloads--;
    }

    private DownloadClient.DownloadCallback getDownloadCallback(final String downloadId) {
        return new DownloadClient.DownloadCallback() {

            @Override
            public void onResponse(DownloadClient.Headers headers) {
                final DownloadEntry entry = mDownloads.get(downloadId);
                if (entry == null) {
                    return;
                }
                final Update newUpdate;
                synchronized (entry) {
                    newUpdate = entry.mUpdate.withStatus(UpdateStatus.DOWNLOADING);
                    entry.mUpdate = newUpdate;
                }
                // This callback runs on the download thread. Persist before verification starts.
                mUpdatesLocalDataSource.addUpdate(newUpdate);
                notifyUpdateChange(downloadId);
            }

            @Override
            public void onSuccess() {
                Log.d(TAG, "Download complete");
                DownloadEntry entry = mDownloads.get(downloadId);
                if (entry != null) {
                    synchronized (entry) {
                        entry.mUpdate = entry.mUpdate.withStatus(UpdateStatus.VERIFYING);
                    }
                    removeDownloadClient(entry);
                    verifyUpdateAsync(downloadId);
                    notifyUpdateChange(downloadId);
                    tryReleaseWakelock();
                }
            }

            @Override
            public void onFailure(boolean cancelled) {
                if (cancelled) {
                    Log.d(TAG, "Download cancelled");
                    // Already notified
                } else {
                    DownloadEntry entry = mDownloads.get(downloadId);
                    if (entry != null) {
                        Log.e(TAG, "Download failed");
                        removeDownloadClient(entry);
                        synchronized (entry) {
                            entry.mUpdate = entry.mUpdate.withStatus(UpdateStatus.PAUSED_ERROR);
                        }
                        notifyUpdateChange(downloadId);
                    }
                }
                tryReleaseWakelock();
            }
        };
    }

    private DownloadClient.ProgressListener getProgressListener(final String downloadId) {
        return new DownloadClient.ProgressListener() {
            private long mLastUpdate = 0;
            private int mProgress = 0;

            @Override
            public void update(long bytesRead, long contentLength, long speed, long eta) {
                DownloadEntry entry = mDownloads.get(downloadId);
                if (entry == null) {
                    return;
                }
                Update update = entry.mUpdate;
                if (contentLength <= 0) {
                    if (update.getFileSize() <= 0) {
                        return;
                    } else {
                        contentLength = update.getFileSize();
                    }
                }
                if (contentLength <= 0) {
                    return;
                }
                final long now = SystemClock.elapsedRealtime();
                int progress = Math.round(bytesRead * 100f / contentLength);
                if (progress != mProgress || now - mLastUpdate > MAX_REPORT_INTERVAL_MS) {
                    mProgress = progress;
                    mLastUpdate = now;
                    synchronized (entry) {
                        entry.mUpdate = entry.mUpdate.toBuilder()
                                .setProgress(progress)
                                .setEta(eta)
                                .setSpeed(speed)
                                .build();
                    }
                    notifyDownloadProgress(downloadId);
                }
            }
        };
    }

    @SuppressLint({"SetWorldReadable", "WakelockTimeout"})
    private void verifyUpdateAsync(final String downloadId) {
        if (!mVerifyingUpdates.add(downloadId)) {
            return;
        }
        mWakeLock.acquire();
        new Thread(() -> {
            try {
                DownloadEntry entry = mDownloads.get(downloadId);
                if (entry == null) {
                    return;
                }
                Update update = entry.mUpdate;
                File file = update.getFile();
                boolean verified = file != null && file.isFile() && verifyPackage(file, update);
                synchronized (entry) {
                    if (mDownloads.get(downloadId) != entry
                            || entry.mUpdate.getStatus() != UpdateStatus.VERIFYING
                            || !Objects.equals(file, entry.mUpdate.getFile())) {
                        return;
                    }
                    if (verified) {
                        file.setReadable(true, false);
                        entry.mUpdate = entry.mUpdate.withStatus(UpdateStatus.VERIFIED);
                    } else {
                        entry.mUpdate = entry.mUpdate.toBuilder()
                                .setFile(null)
                                .setProgress(0)
                                .setSpeed(0)
                                .setEta(0)
                                .setStatus(UpdateStatus.VERIFICATION_FAILED)
                                .build();
                    }
                }
                if (verified) {
                    mUpdatesLocalDataSource.changeStatus(downloadId, UpdateStatus.VERIFIED);
                } else {
                    // Keep the release in the list without bringing back a withdrawn update.
                    mUpdatesLocalDataSource.clearDownload(downloadId);
                }
            } finally {
                mVerifyingUpdates.remove(downloadId);
                notifyUpdateChange(downloadId);
                tryReleaseWakelock();
            }
        }).start();
    }

    private boolean verifyPackage(File file, Update update) {
        try {
            org.arcvelle.updater.data.source.network.ReleaseChannel.verify(file,
                    update.getDownloadId(), update.getFileSize(), update.getTimestamp());
            android.os.RecoverySystem.verifyPackage(file, null, null);
            Log.i(TAG, "Verification successful");
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Verification failed", e);
            if (file.exists()) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            } else {
                // The download was probably stopped. Exit silently
                Log.e(TAG, "Error while verifying the file", e);
            }
            return false;
        }
    }

    public void setUpdatesAvailableOnline(List<String> downloadIds, boolean purgeList) {
        List<String> toRemove = new ArrayList<>();
        for (DownloadEntry entry : mDownloads.values()) {
            boolean online = downloadIds.contains(entry.mUpdate.getDownloadId());
            entry.mUpdate = entry.mUpdate.withAvailableOnline(online);
            if (!online && purgeList &&
                    entry.mUpdate.getStatus().getPersistentStatus() == 0) {
                toRemove.add(entry.mUpdate.getDownloadId());
            }
        }
        for (String downloadId : toRemove) {
            Log.d(TAG, downloadId + " no longer available online, removing");
            mDownloads.remove(downloadId);
            notifyUpdateDelete(downloadId);
        }
    }

    public boolean addUpdate(Update update) {
        return addUpdate(update, true);
    }

    public synchronized void addLocalUpdate(Update update) throws IOException {
        if (!Update.LOCAL_ID.equals(update.getDownloadId()) || !update.hasVerifiedPackage()
                || isInstallingUpdate()) {
            throw new IOException("Cannot replace the local update");
        }
        Update localUpdate = update.withAvailableOnline(false);
        // Keep the last verified package until the new file and database entry are ready.
        mUpdatesLocalDataSource.addUpdate(localUpdate);
        DownloadEntry old = mDownloads.put(Update.LOCAL_ID, new DownloadEntry(localUpdate));
        if (old != null) {
            File previous = old.mUpdate.getFile();
            if (previous != null && mDownloadRoot.equals(previous.getParentFile())
                    && !previous.equals(localUpdate.getFile()) && previous.exists()
                    && !previous.delete()) {
                Log.w(TAG, "Could not remove the previous local package");
            }
        }
    }

    public boolean addUpdate(final Update updateInfo, boolean availableOnline) {
        Log.d(TAG, "Adding download: " + updateInfo.getDownloadId());
        if (mDownloads.containsKey(updateInfo.getDownloadId())) {
            Log.d(TAG, "Download (" + updateInfo.getDownloadId() + ") already added");
            DownloadEntry entry = mDownloads.get(updateInfo.getDownloadId());
            if (entry != null) {
                synchronized (entry) {
                    entry.mUpdate = entry.mUpdate.toBuilder()
                            .setAvailableOnline(availableOnline && entry.mUpdate.isAvailableOnline())
                            .setDownloadUrl(updateInfo.getDownloadUrl())
                            .setOsPatchLevel(updateInfo.getOsPatchLevel())
                            .setOsSdkLevel(updateInfo.getOsSdkLevel())
                            .setPayloadMetadataOffset(updateInfo.getPayloadMetadataOffset())
                            .setPayloadMetadataSize(updateInfo.getPayloadMetadataSize())
                            .setPayloadOffset(updateInfo.getPayloadOffset())
                            .setPayloadSize(updateInfo.getPayloadSize())
                            .setPayloadPropertiesOffset(updateInfo.getPayloadPropertiesOffset())
                            .setPayloadPropertiesSize(updateInfo.getPayloadPropertiesSize())
                            .build();
                }
            }
            return false;
        }
        Update.Builder builder = updateInfo.toBuilder();
        if (updateInfo.getStatus().hasVerifiedPackage()) {
            boolean isLocallyValid = true;
            if (updateInfo.getFile() == null || !updateInfo.getFile().exists()) {
                isLocallyValid = false;
                builder.setStatus(UpdateStatus.UPDATE_AVAILABLE);
                builder.setProgress(0);
            }

            if (!isLocallyValid && !availableOnline) {
                deleteUpdateAsync(updateInfo);
                Log.d(TAG, updateInfo.getDownloadId() + " had an invalid status and is not online");
                return false;
            }
        } else if (updateInfo.getStatus() == UpdateStatus.PAUSED ||
                updateInfo.getStatus() == UpdateStatus.PAUSED_ERROR) {
            boolean isLocallyValid = true;
            if (updateInfo.getFile() == null || !updateInfo.getFile().exists()) {
                isLocallyValid = false;
                builder.setStatus(UpdateStatus.UPDATE_AVAILABLE);
                builder.setProgress(0);
            } else if (updateInfo.getFileSize() > 0) {
                builder.setStatus(UpdateStatus.PAUSED);
                int progress = Math.round(
                        updateInfo.getFile().length() * 100f / updateInfo.getFileSize());
                builder.setProgress(progress);
            }

            if (!isLocallyValid && !availableOnline) {
                deleteUpdateAsync(updateInfo);
                Log.d(TAG, updateInfo.getDownloadId() + " had an invalid status and is not online");
                return false;
            }
        }
        builder.setAvailableOnline(availableOnline);
        mDownloads.put(updateInfo.getDownloadId(), new DownloadEntry(builder.build()));
        return true;
    }

    @SuppressLint("WakelockTimeout")
    public void startDownload(String downloadId) {
        if (isVerifyingUpdate(downloadId)) {
            return;
        }
        Log.d(TAG, "Starting " + downloadId);
        if (!mDownloads.containsKey(downloadId) || isDownloading(downloadId)) {
            return;
        }
        pauseActiveDownloads();
        DownloadEntry entry = mDownloads.get(downloadId);
        if (entry == null) {
            Log.e(TAG, "Could not get download entry");
            return;
        }
        Update update = entry.mUpdate;
        File destination = new File(mDownloadRoot, update.getName());
        if (destination.exists()) {
            destination = Utils.appendSequentialNumber(destination);
            Log.d(TAG, "Changing name with " + destination.getName());
        }
        entry.mUpdate = update.withFile(destination);
        DownloadClient downloadClient;
        try {
            downloadClient = new DownloadClient.Builder()
                    .setUrl(entry.mUpdate.getDownloadUrl())
                    .setDestination(entry.mUpdate.getFile())
                    .setExpectedSize(update.getFileSize())
                    .setDownloadCallback(getDownloadCallback(downloadId))
                    .setProgressListener(getProgressListener(downloadId))
                    .setUseDuplicateLinks(true)
                    .build();
        } catch (IOException exception) {
            Log.e(TAG, "Could not build download client");
            entry.mUpdate = entry.mUpdate.withStatus(UpdateStatus.PAUSED_ERROR);
            notifyUpdateChange(downloadId);
            return;
        }
        addDownloadClient(entry, downloadClient);
        entry.mUpdate = entry.mUpdate.withStatus(UpdateStatus.STARTING);
        notifyUpdateChange(downloadId);
        mWakeLock.acquire();
        downloadClient.start();
    }

    @SuppressLint("WakelockTimeout")
    public void resumeDownload(String downloadId) {
        if (isVerifyingUpdate(downloadId)) {
            return;
        }
        Log.d(TAG, "Resuming " + downloadId);
        if (!mDownloads.containsKey(downloadId) || isDownloading(downloadId)) {
            return;
        }
        pauseActiveDownloads();
        DownloadEntry entry = mDownloads.get(downloadId);
        if (entry == null) {
            Log.e(TAG, "Could not get download entry");
            return;
        }
        Update update = entry.mUpdate;
        File file = update.getFile();
        if (file == null || !file.exists()) {
            // A connection failure before the first byte leaves nothing to resume.
            startDownload(downloadId);
            return;
        }
        if (isFullyDownloaded(update)) {
            Log.d(TAG, "File already downloaded, starting verification");
            entry.mUpdate = entry.mUpdate.withStatus(UpdateStatus.VERIFYING);
            verifyUpdateAsync(downloadId);
            notifyUpdateChange(downloadId);
        } else {
            DownloadClient downloadClient;
            try {
                downloadClient = new DownloadClient.Builder()
                        .setUrl(update.getDownloadUrl())
                        .setDestination(update.getFile())
                        .setExpectedSize(update.getFileSize())
                        .setDownloadCallback(getDownloadCallback(downloadId))
                        .setProgressListener(getProgressListener(downloadId))
                        .setUseDuplicateLinks(true)
                        .build();
            } catch (IOException exception) {
                Log.e(TAG, "Could not build download client");
                entry.mUpdate = entry.mUpdate.withStatus(UpdateStatus.PAUSED_ERROR);
                notifyUpdateChange(downloadId);
                return;
            }
            addDownloadClient(entry, downloadClient);
            entry.mUpdate = entry.mUpdate.withStatus(UpdateStatus.STARTING);
            notifyUpdateChange(downloadId);
            mWakeLock.acquire();
            downloadClient.resume();
        }
    }

    public void pauseDownload(String downloadId) {
        Log.d(TAG, "Pausing " + downloadId);
        if (!isDownloading(downloadId)) {
            return;
        }

        DownloadEntry entry = mDownloads.get(downloadId);
        if (entry != null) {
            entry.mDownloadClient.cancel();
            removeDownloadClient(entry);
            synchronized (entry) {
                entry.mUpdate = entry.mUpdate.toBuilder()
                        .setStatus(UpdateStatus.PAUSED)
                        .setEta(0)
                        .setSpeed(0)
                        .build();
            }
            notifyUpdateChange(downloadId);
        }
    }

    private void deleteUpdateAsync(final Update update) {
        new Thread(() -> {
            File file = update.getFile();
            if (file != null && file.exists() && !file.delete()) {
                Log.e(TAG, "Could not delete " + file.getAbsolutePath());
            }
            if (update.isAvailableOnline()) {
                // Still offered, and forgetting it would announce it as a new release again.
                mUpdatesLocalDataSource.clearDownload(update.getDownloadId());
            } else {
                mUpdatesLocalDataSource.removeUpdate(update.getDownloadId());
            }
        }).start();
    }

    public void deleteUpdate(String downloadId) {
        Log.d(TAG, "Deleting update: " + downloadId);
        if (!mDownloads.containsKey(downloadId) || isDownloading(downloadId)) {
            return;
        }
        DownloadEntry entry = mDownloads.get(downloadId);
        if (entry != null) {
            Update update;
            synchronized (entry) {
                update = entry.mUpdate.toBuilder()
                        .setStatus(UpdateStatus.DELETED)
                        .setProgress(0)
                        .build();
                entry.mUpdate = update;
            }
            deleteUpdateAsync(update);

            if (!update.isAvailableOnline()) {
                Log.d(TAG, "Download no longer available online, removing");
                mDownloads.remove(downloadId);
                notifyUpdateDelete(downloadId);
            } else {
                notifyUpdateChange(downloadId);
            }
        }
    }

    public void cancelDownload(String downloadId) {
        Log.d(TAG, "Cancelling download: " + downloadId);
        DownloadEntry entry = mDownloads.get(downloadId);
        if (entry == null) {
            return;
        }
        // Pause the download if it's active
        if (isDownloading(downloadId)) {
            entry.mDownloadClient.cancel();
            removeDownloadClient(entry);
        }
        Update update;
        synchronized (entry) {
            update = entry.mUpdate.toBuilder()
                    .setStatus(UpdateStatus.DELETED)
                    .setProgress(0)
                    .setEta(0)
                    .setSpeed(0)
                    .build();
            entry.mUpdate = update;
        }
        deleteUpdateAsync(update);

        if (!update.isAvailableOnline()) {
            Log.d(TAG, "Download no longer available online, removing");
            mDownloads.remove(downloadId);
            notifyUpdateDelete(downloadId);
        } else {
            notifyUpdateChange(downloadId);
        }
        tryReleaseWakelock();
    }

    public List<Update> getUpdates() {
        List<Update> updates = new ArrayList<>();
        for (DownloadEntry entry : mDownloads.values()) {
            updates.add(entry.mUpdate);
        }
        return updates;
    }

    public Update getUpdate(String downloadId) {
        DownloadEntry entry = mDownloads.get(downloadId);
        return entry != null ? entry.mUpdate : null;
    }

    public void setUpdate(String downloadId, Update update) {
        DownloadEntry entry = mDownloads.get(downloadId);
        if (entry != null) {
            synchronized (entry) {
                entry.mUpdate = update;
            }
        }
    }

    public boolean isDownloading(String downloadId) {
        //noinspection ConstantConditions
        return mDownloads.containsKey(downloadId) &&
                mDownloads.get(downloadId).mDownloadClient != null;
    }

    public boolean hasActiveDownloads() {
        return mActiveDownloads > 0;
    }

    public boolean isVerifyingUpdate() {
        return !mVerifyingUpdates.isEmpty();
    }

    public boolean isVerifyingUpdate(String downloadId) {
        return mVerifyingUpdates.contains(downloadId);
    }

    public boolean isInstallingUpdate() {
        return UpdateInstaller.isInstalling() ||
                ABUpdateInstaller.isInstallingUpdate(mContext);
    }

    public boolean isInstallingUpdate(String downloadId) {
        return UpdateInstaller.isInstalling(downloadId) ||
                ABUpdateInstaller.isInstallingUpdate(mContext, downloadId);
    }

    public boolean isBusy() {
        return hasActiveDownloads() || isVerifyingUpdate() || isInstallingUpdate();
    }

    public boolean isInstallingABUpdate() {
        return ABUpdateInstaller.isInstallingUpdate(mContext);
    }

    public boolean isWaitingForReboot(String downloadId) {
        return ABUpdateInstaller.isWaitingForReboot(mContext, downloadId);
    }

    private void pauseActiveDownloads() {
        for (DownloadEntry entry : mDownloads.values()) {
            if (isDownloading(entry.mUpdate.getDownloadId())) {
                pauseDownload(entry.mUpdate.getDownloadId());
            }
        }
    }
    public boolean isFullyDownloaded(Update update) {
        return update.hasFullyDownloadedPackage();
    }
}

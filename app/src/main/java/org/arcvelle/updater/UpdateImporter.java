/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: 2020-2022 SHIFT GmbH
 * SPDX-License-Identifier: Apache-2.0
 */
package org.arcvelle.updater;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import org.arcvelle.updater.controller.UpdaterController;
import org.arcvelle.updater.data.Update;
import org.arcvelle.updater.data.UpdateStatus;
import org.arcvelle.updater.data.source.network.ReleaseChannel;
import org.arcvelle.updater.misc.Utils;
import org.arcvelle.updater.util.FileUtils;
import org.arcvelle.updater.util.OtaMetadataParser;

import java.io.File;
import java.io.InputStream;
import java.io.FileOutputStream;
import java.io.IOException;

public class UpdateImporter {
    private static final int REQUEST_PICK = 9061;
    private static final String TAG = "UpdateImporter";
    private static final String MIME_ZIP = "application/zip";

    private final Activity activity;
    private final Callbacks callbacks;

    private volatile Thread workingThread;

    public UpdateImporter(Activity activity, Callbacks callbacks) {
        this.activity = activity;
        this.callbacks = callbacks;
    }

    public void stopImport() {
        if (workingThread != null) {
            Thread worker = workingThread;
            workingThread = null;
            worker.interrupt();
        }
    }

    public void openImportPicker() {
        final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                        MIME_ZIP, "application/x-zip-compressed", "application/octet-stream"
                });
        activity.startActivityForResult(intent, REQUEST_PICK);
    }

    public boolean onResult(int requestCode, int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || requestCode != REQUEST_PICK) {
            return false;
        }

        if (data == null || data.getData() == null) {
            callbacks.onImportCompleted(null, 0, R.string.local_update_read_error);
            return true;
        }
        onPicked(data.getData());
        return true;
    }

    @SuppressLint("SetWorldReadable")
    private void onPicked(Uri uri) {
        stopImport();
        callbacks.onImportStarted();
        workingThread = new Thread(() -> {
            final Thread worker = Thread.currentThread();
            File staged = null;
            boolean committed = false;
            Update result = null;
            long missingSpace = 0;
            int error = R.string.local_update_read_error;
            try {
                File directory = Utils.getDownloadPath(activity);
                staged = Utils.beginImport(directory);
                missingSpace = copyPackage(uri, staged, directory);
                if (missingSpace <= 0 && isCurrent(worker)) {
                    error = R.string.local_update_verification_error;
                    android.os.RecoverySystem.verifyPackage(staged, null, null);
                    if (!isCurrent(worker)) return;
                    error = R.string.local_update_incompatible;
                    OtaMetadataParser metadata = new OtaMetadataParser(staged);
                    String legacyName = metadata.getArcvelleChannel() == null
                            ? FileUtils.queryName(activity.getContentResolver(), uri) : null;
                    ReleaseChannel.verifyLocal(staged, metadata, legacyName);
                    if (!isCurrent(worker)) return;
                    Update update = buildLocalUpdate(staged, metadata);
                    error = R.string.local_update_registration_error;
                    if (!staged.setReadable(true, false)) {
                        throw new IOException("Cannot make the verified package available");
                    }
                    UpdaterController controller = UpdaterController.getInstance(activity);
                    if (!isCurrent(worker)) return;
                    controller.addLocalUpdate(update);
                    committed = true;
                    result = update;
                }
            } catch (Exception e) {
                if (isCurrent(worker)) Log.e(TAG, "Failed to import update package", e);
            } finally {
                if (staged != null) {
                    if (!committed && !staged.delete() && staged.exists()) {
                        Log.w(TAG, "Could not remove incomplete import");
                    }
                    Utils.finishImport(staged);
                }
            }
            final Update imported = result;
            final long missing = missingSpace;
            final int failure = error;
            activity.runOnUiThread(() -> {
                if (workingThread != worker) return;
                workingThread = null;
                callbacks.onImportCompleted(imported, missing, failure);
            });
        }, "LocalUpdateImport");
        workingThread.start();
    }

    private boolean isCurrent(Thread worker) {
        // Some framework verification calls can consume an interrupt.
        return worker == workingThread && !worker.isInterrupted();
    }

    private long copyPackage(Uri uri, File staged, File directory) throws IOException {
        // A document provider can return a one-shot pipe. Stat and copy the same descriptor.
        ParcelFileDescriptor descriptor = activity.getContentResolver().openFileDescriptor(uri, "r");
        if (descriptor == null) throw new IOException("Could not open update");
        try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(descriptor)) {
            final long size = descriptor.getStatSize();
            if (size > 0) {
                final long missing = FileUtils.missingSpace(directory, size);
                if (missing > 0) return missing;
            }
            try (FileOutputStream output = new FileOutputStream(staged)) {
                byte[] buffer = new byte[128 * 1024];
                long copied = 0;
                long nextSpaceCheck = 0;
                int count;
                while (isCurrent(Thread.currentThread()) && (count = input.read(buffer)) != -1) {
                    if (copied >= nextSpaceCheck) {
                        final long missing = FileUtils.missingSpace(directory,
                                Math.max(size - copied, (long) count));
                        if (missing > 0) return missing;
                        nextSpaceCheck = copied + 4L * 1024 * 1024;
                    }
                    output.write(buffer, 0, count);
                    copied += count;
                }
                if (isCurrent(Thread.currentThread()) && (copied == 0 || (size > 0 && copied != size))) {
                    throw new IOException("Incomplete local update");
                }
            }
        }
        return 0;
    }

    private Update buildLocalUpdate(File file, OtaMetadataParser metadata) {
        final String name = activity.getString(metadata.getArcvelleChannel() == null
                ? R.string.local_update_legacy_name : R.string.local_update_name);
        return new Update.Builder()
            .setName(name)
            .setType(ReleaseChannel.getImportChannel())
            .setFile(file)
            .setFileSize(file.length())
            .setTimestamp(metadata.getTimestamp())
            .setOsPatchLevel(metadata.getSecurityPatchLevel())
            .setOsSdkLevel(metadata.getSdkLevel())
            .setStatus(UpdateStatus.VERIFIED)
            .setVersion(name)
            .build();
    }

    public interface Callbacks {
        void onImportStarted();

        void onImportCompleted(Update update, long missingSpace, int errorMessage);
    }
}

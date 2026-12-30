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

    private Thread workingThread;

    public UpdateImporter(Activity activity, Callbacks callbacks) {
        this.activity = activity;
        this.callbacks = callbacks;
    }

    public void stopImport() {
        if (workingThread != null) {
            workingThread.interrupt();
            workingThread = null;
        }
    }

    public void openImportPicker() {
        final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(MIME_ZIP);
        activity.startActivityForResult(intent, REQUEST_PICK);
    }

    public boolean onResult(int requestCode, int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || requestCode != REQUEST_PICK) {
            return false;
        }

        if (data == null || data.getData() == null) {
            callbacks.onImportCompleted(null, 0);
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
            Update result = null;
            long missingSpace = 0;
            try {
                File directory = Utils.getDownloadPath(activity);
                staged = File.createTempFile("localUpdate-", ".zip", directory);
                missingSpace = missingSpace(uri, directory);
                if (missingSpace <= 0) {
                    copyPackage(uri, staged);
                    if (worker.isInterrupted()) return;
                    verifyPackage(staged);
                    if (worker.isInterrupted()) return;
                    if (!staged.setReadable(true, false)) {
                        throw new IOException("Cannot make the verified package available");
                    }
                    Update update = buildLocalUpdate(staged);
                    UpdaterController.getInstance(activity).addLocalUpdate(update);
                    staged = null;
                    result = update;
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to import update package", e);
            } finally {
                if (staged != null && !staged.delete()) {
                    Log.w(TAG, "Could not remove incomplete import");
                }
            }
            final Update imported = result;
            final long missing = missingSpace;
            activity.runOnUiThread(() -> {
                if (workingThread != worker) return;
                workingThread = null;
                callbacks.onImportCompleted(imported, missing);
            });
        });
        workingThread.start();
    }

    private long missingSpace(Uri uri, File directory) throws IOException {
        try (ParcelFileDescriptor file = activity.getContentResolver().openFileDescriptor(uri, "r")) {
            return file == null ? 0
                    : FileUtils.missingSpace(directory, Math.max(file.getStatSize(), 0));
        }
    }

    private void copyPackage(Uri uri, File staged) throws IOException {
        ParcelFileDescriptor descriptor = activity.getContentResolver().openFileDescriptor(uri, "r");
        if (descriptor == null) {
            throw new IOException("Could not open update");
        }
        try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(descriptor);
                FileOutputStream output = new FileOutputStream(staged)) {
            byte[] buffer = new byte[128 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) return;
                output.write(buffer, 0, count);
            }
        }
    }

    private Update buildLocalUpdate(File file) throws IOException {
        final OtaMetadataParser metadata = new OtaMetadataParser(file);
        final String name = activity.getString(R.string.local_update_name);
        return new Update.Builder()
            .setName(name)
            .setType(org.arcvelle.updater.data.source.network.ReleaseChannel.getImportChannel())
            .setFile(file)
            .setFileSize(file.length())
            .setTimestamp(metadata.getTimestamp())
            .setOsPatchLevel(metadata.getSecurityPatchLevel())
            .setOsSdkLevel(metadata.getSdkLevel())
            .setStatus(UpdateStatus.VERIFIED)
            .setVersion(name)
            .build();
    }

    private void verifyPackage(File file) throws Exception {
        org.arcvelle.updater.data.source.network.ReleaseChannel.verifyImport(file,
                new org.arcvelle.updater.data.source.network.UpdatesNetworkDataSource(activity));
        android.os.RecoverySystem.verifyPackage(file, null, null);
    }

    public interface Callbacks {
        void onImportStarted();

        void onImportCompleted(Update update, long missingSpace);
    }
}

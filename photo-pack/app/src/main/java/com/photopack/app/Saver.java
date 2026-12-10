package com.photopack.app;

import android.annotation.TargetApi;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Copies a finished file into the phone's Downloads folder. */
final class Saver {
    private Saver() {}

    /** Returns the name the file got in Downloads, which may end in " (1)" if the name was taken. */
    static String saveToDownloads(Context context, File file) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return saveWithMediaStore(context, file);
        return saveToFolder(context, file);
    }

    @TargetApi(Build.VERSION_CODES.Q)
    private static String saveWithMediaStore(Context context, File file) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, file.getName());
        values.put(MediaStore.MediaColumns.MIME_TYPE, OutputProvider.mimeFor(file.getName()));
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri;
        try {
            uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        } catch (RuntimeException e) {
            throw new IOException("Downloads is not available", e);
        }
        if (uri == null) throw new IOException("Downloads is not available");

        try {
            try (InputStream in = new FileInputStream(file);
                    OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IOException("Downloads is not available");
                copy(in, out);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, values, null, null);
        } catch (IOException | RuntimeException e) {
            try {
                resolver.delete(uri, null, null);
            } catch (RuntimeException ignored) {
                // Nothing more to clean up.
            }
            throw e instanceof IOException ? (IOException) e : new IOException(e);
        }

        try (Cursor cursor = resolver.query(uri,
                new String[] {MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) {
                return cursor.getString(0);
            }
        } catch (RuntimeException ignored) {
            // Fall back to the name we asked for.
        }
        return file.getName();
    }

    /** Android 9 and older: write into the public Downloads folder (needs the storage permission). */
    @SuppressWarnings("deprecation")
    private static String saveToFolder(Context context, File file) throws IOException {
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!downloads.isDirectory() && !downloads.mkdirs()) {
            throw new IOException("Downloads is not available");
        }
        Names.Unique taken = new Names.Unique();
        String[] existing = downloads.list();
        if (existing != null) for (String name : existing) taken.claim(name);
        File target = new File(downloads, taken.claim(file.getName()));

        try (InputStream in = new FileInputStream(file); OutputStream out = new FileOutputStream(target)) {
            copy(in, out);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            target.delete();
            throw e;
        }
        MediaScannerConnection.scanFile(context.getApplicationContext(),
                new String[] {target.getAbsolutePath()},
                new String[] {OutputProvider.mimeFor(target.getName())}, null);
        return target.getName();
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int n;
        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
    }
}

package com.photopack.app;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds the PDF or ZIP. Runs on a background thread. */
final class Converter {
    /** Longest side of a photo on a PDF page: about 220 dots per inch on A4. */
    static final int MAX_SIDE = 2560;
    static final int JPEG_QUALITY = 88;

    interface Progress {
        void update(int done, int total);
    }

    static final class Result {
        final File file;
        final int added;
        final List<String> skipped;

        Result(File file, int added, List<String> skipped) {
            this.file = file;
            this.added = added;
            this.skipped = skipped;
        }
    }

    private Converter() {}

    /** Remove files from earlier runs. */
    static void clearOutput(Context context) {
        File[] old = OutputProvider.folder(context).listFiles();
        if (old == null) return;
        for (File file : old) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    static Result toPdf(Context context, List<Photo> photos, Progress progress) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        Calendar now = Calendar.getInstance();
        File part = startFile(context);
        List<String> skipped = new ArrayList<>();
        int added;

        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(part), 256 * 1024)) {
            SimplePdfWriter pdf = new SimplePdfWriter(out);
            for (int i = 0; i < photos.size(); i++) {
                progress.update(i, photos.size());
                Photo photo = photos.get(i);
                ImageLoader.Jpeg jpeg;
                try {
                    Bitmap bitmap = ImageLoader.load(resolver, photo.uri, MAX_SIDE);
                    try {
                        jpeg = ImageLoader.toJpeg(bitmap, JPEG_QUALITY);
                    } finally {
                        bitmap.recycle();
                    }
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    skipped.add(photo.name);
                    continue;
                }
                pdf.addJpegPage(jpeg.data, jpeg.width, jpeg.height);
            }
            added = pdf.pageCount();
            if (added > 0) pdf.finish(now);
        } catch (IOException | RuntimeException e) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw e;
        }
        return finishFile(context, part, Names.outputName("pdf", now), added, skipped);
    }

    static Result toZip(Context context, List<Photo> photos, Progress progress) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        Calendar now = Calendar.getInstance();
        File part = startFile(context);
        List<String> skipped = new ArrayList<>();
        Names.Unique names = new Names.Unique();
        int added = 0;

        try (ZipOutputStream zip = new ZipOutputStream(
                new BufferedOutputStream(new FileOutputStream(part), 256 * 1024))) {
            // Photos are already compressed, so packing them harder only costs time.
            zip.setLevel(Deflater.BEST_SPEED);
            for (int i = 0; i < photos.size(); i++) {
                progress.update(i, photos.size());
                Photo photo = photos.get(i);
                InputStream in;
                try {
                    in = resolver.openInputStream(photo.uri);
                } catch (IOException | RuntimeException e) {
                    in = null;
                }
                if (in == null) {
                    skipped.add(photo.name);
                    continue;
                }
                try (InputStream source = in) {
                    zip.putNextEntry(new ZipEntry(names.claim(photo.name)));
                    Saver.copy(source, zip);
                    zip.closeEntry();
                }
                added++;
            }
            if (added == 0) {
                // A ZIP needs at least one entry to be valid; it is deleted below anyway.
                zip.putNextEntry(new ZipEntry("empty"));
                zip.closeEntry();
            }
        } catch (IOException | RuntimeException e) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw e;
        }
        return finishFile(context, part, Names.outputName("zip", now), added, skipped);
    }

    private static File startFile(Context context) throws IOException {
        File folder = OutputProvider.folder(context);
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("no space");
        clearOutput(context);
        return new File(folder, "working.part");
    }

    private static Result finishFile(Context context, File part, String name, int added,
            List<String> skipped) throws IOException {
        if (added == 0) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            return new Result(null, 0, skipped);
        }
        File done = new File(OutputProvider.folder(context), name);
        if (!part.renameTo(done)) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw new IOException("could not finish the file");
        }
        return new Result(done, added, skipped);
    }
}

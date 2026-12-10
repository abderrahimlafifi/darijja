package com.photopack.app;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.ExifInterface;
import android.net.Uri;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Reads photos the right way up, scaled down to a size that fits in memory. */
final class ImageLoader {
    private ImageLoader() {}

    /** A photo ready to put on a PDF page. */
    static final class Jpeg {
        final byte[] data;
        final int width;
        final int height;

        Jpeg(byte[] data, int width, int height) {
            this.data = data;
            this.width = width;
            this.height = height;
        }
    }

    /**
     * Decode a photo, turn it upright from its EXIF orientation, shrink it so its
     * longest side is at most maxSide, and paint any transparency white.
     */
    static Bitmap load(ContentResolver resolver, Uri uri, int maxSide) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = open(resolver, uri)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("not an image this phone can read");
        }

        int orientation = orientation(resolver, uri);
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2;

        Bitmap source = null;
        while (source == null) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            try (InputStream in = open(resolver, uri)) {
                source = BitmapFactory.decodeStream(in, null, options);
            } catch (OutOfMemoryError e) {
                if (sample >= 64) throw new IOException("photo is too large", e);
                sample *= 2;
                continue;
            }
            if (source == null) throw new IOException("not an image this phone can read");
        }

        try {
            return upright(source, orientation, maxSide);
        } finally {
            source.recycle();
        }
    }

    /** Encode as a baseline JPEG for the PDF. */
    static Jpeg toJpeg(Bitmap bitmap, int quality) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(bitmap.getWidth() * bitmap.getHeight() / 4);
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
            throw new IOException("could not encode photo");
        }
        return new Jpeg(out.toByteArray(), bitmap.getWidth(), bitmap.getHeight());
    }

    private static Bitmap upright(Bitmap source, int orientation, int maxSide) {
        int w = source.getWidth();
        int h = source.getHeight();
        float scale = Math.min(1f, (float) maxSide / Math.max(w, h));

        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.setScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.setRotate(180);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.setScale(1, -1);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.setRotate(90);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.setRotate(90);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.setRotate(-90);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.setRotate(-90);
                break;
            default:
                break;
        }
        matrix.postScale(scale, scale);

        // Move the turned photo back to the top left corner.
        RectF box = new RectF(0, 0, w, h);
        matrix.mapRect(box);
        matrix.postTranslate(-box.left, -box.top);

        int outW = Math.max(1, Math.round(box.width()));
        int outH = Math.max(1, Math.round(box.height()));
        Bitmap result = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(source, matrix, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG));
        return result;
    }

    private static int orientation(ContentResolver resolver, Uri uri) {
        try (InputStream in = open(resolver, uri)) {
            return new ExifInterface(in).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException | RuntimeException e) {
            return ExifInterface.ORIENTATION_NORMAL; // no EXIF data: keep it as it is
        }
    }

    private static InputStream open(ContentResolver resolver, Uri uri) throws IOException {
        InputStream in;
        try {
            in = resolver.openInputStream(uri);
        } catch (SecurityException e) {
            throw new IOException("no permission to read the photo", e);
        }
        if (in == null) throw new IOException("photo is gone");
        return in;
    }
}

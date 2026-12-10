package com.photopack.app;

import android.graphics.Bitmap;
import android.net.Uri;

/** One photo the user picked. */
final class Photo {
    final Uri uri;
    final String name;
    final long size; // -1 when the phone doesn't say

    Bitmap thumbnail;
    boolean thumbnailFailed;

    Photo(Uri uri, String name, long size) {
        this.uri = uri;
        this.name = name;
        this.size = size;
    }
}

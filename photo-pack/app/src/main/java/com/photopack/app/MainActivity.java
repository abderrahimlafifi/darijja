package com.photopack.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.webkit.MimeTypeMap;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int REQUEST_PICK = 1;
    private static final int REQUEST_STORAGE = 2;
    private static final int THUMB_SIDE = 256;

    private final List<Photo> photos = new ArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService details = Executors.newSingleThreadExecutor(); // keeps picks in order
    private final ExecutorService thumbs = Executors.newFixedThreadPool(2);
    private boolean busy;
    private boolean destroyed;
    private String waitingKind; // "pdf" or "zip" while asking for the storage permission
    private File lastFile;
    private int photoCounter;

    private ScrollView scroll;
    private View emptyCard;
    private View listHeader;
    private TextView countText;
    private Button addMore;
    private Button clearAll;
    private LinearLayout photoList;
    private View progressCard;
    private TextView progressText;
    private ProgressBar progressBar;
    private View resultCard;
    private TextView resultTitle;
    private TextView resultName;
    private TextView resultDetails;
    private TextView resultSkipped;
    private TextView errorText;
    private Button toPdf;
    private Button toZip;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        scroll = findViewById(R.id.scroll);
        emptyCard = findViewById(R.id.empty_card);
        listHeader = findViewById(R.id.list_header);
        countText = findViewById(R.id.count_text);
        addMore = findViewById(R.id.add_more);
        clearAll = findViewById(R.id.clear_all);
        photoList = findViewById(R.id.photo_list);
        progressCard = findViewById(R.id.progress_card);
        progressText = findViewById(R.id.progress_text);
        progressBar = findViewById(R.id.progress_bar);
        resultCard = findViewById(R.id.result_card);
        resultTitle = findViewById(R.id.result_title);
        resultName = findViewById(R.id.result_name);
        resultDetails = findViewById(R.id.result_details);
        resultSkipped = findViewById(R.id.result_skipped);
        errorText = findViewById(R.id.error_text);
        toPdf = findViewById(R.id.to_pdf);
        toZip = findViewById(R.id.to_zip);

        emptyCard.setOnClickListener(v -> pick());
        addMore.setOnClickListener(v -> pick());
        clearAll.setOnClickListener(v -> {
            photos.clear();
            hideMessages();
            render();
        });
        toPdf.setOnClickListener(v -> convert("pdf"));
        toZip.setOnClickListener(v -> convert("zip"));
        findViewById(R.id.result_open).setOnClickListener(v -> openResult());
        findViewById(R.id.result_share).setOnClickListener(v -> shareResult());

        if (savedInstanceState != null) {
            restore(savedInstanceState);
            render();
            for (Photo photo : photos) loadThumbnail(photo);
        } else {
            // Files from an earlier visit are already in Downloads.
            worker.execute(() -> Converter.clearOutput(getApplicationContext()));
            render();
            addFromShare(getIntent());
        }
    }

    /** Keep the list when the screen is rebuilt, e.g. after switching to dark mode. */
    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        ArrayList<Uri> uris = new ArrayList<>();
        String[] names = new String[photos.size()];
        long[] sizes = new long[photos.size()];
        for (int i = 0; i < photos.size(); i++) {
            uris.add(photos.get(i).uri);
            names[i] = photos.get(i).name;
            sizes[i] = photos.get(i).size;
        }
        state.putParcelableArrayList("uris", uris);
        state.putStringArray("names", names);
        state.putLongArray("sizes", sizes);
        state.putInt("counter", photoCounter);
    }

    @SuppressWarnings("deprecation")
    private void restore(Bundle state) {
        ArrayList<Uri> uris = state.getParcelableArrayList("uris");
        String[] names = state.getStringArray("names");
        long[] sizes = state.getLongArray("sizes");
        photoCounter = state.getInt("counter");
        if (uris == null || names == null || sizes == null) return;
        for (int i = 0; i < uris.size() && i < names.length && i < sizes.length; i++) {
            photos.add(new Photo(uris.get(i), names[i], sizes[i]));
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        addFromShare(intent);
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        details.shutdownNow();
        thumbs.shutdownNow();
        worker.shutdown(); // let a file that is being made finish
        super.onDestroy();
    }

    // ---- Adding photos ----

    private void pick() {
        if (busy) return;
        Intent intent;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent = new Intent(MediaStore.ACTION_PICK_IMAGES);
            intent.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MediaStore.getPickImagesMaxLimit());
        } else {
            intent = galleryIntent();
        }
        try {
            startActivityForResult(intent, REQUEST_PICK);
        } catch (ActivityNotFoundException e) {
            try {
                startActivityForResult(galleryIntent(), REQUEST_PICK);
            } catch (ActivityNotFoundException again) {
                Toast.makeText(this, R.string.no_picker, Toast.LENGTH_LONG).show();
            }
        }
    }

    private static Intent galleryIntent() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        return intent;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK || resultCode != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri uri = clip.getItemAt(i).getUri();
                if (uri != null) uris.add(uri);
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        addPhotos(uris);
    }

    @SuppressWarnings("deprecation")
    private void addFromShare(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        List<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(action)) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) uris.add(uri);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Uri> list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (list != null) {
                for (Uri uri : list) {
                    if (uri != null) uris.add(uri);
                }
            }
        }
        if (!uris.isEmpty()) addPhotos(uris);
    }

    private void addPhotos(List<Uri> uris) {
        Set<Uri> known = new HashSet<>();
        for (Photo photo : photos) known.add(photo.uri);
        List<Uri> fresh = new ArrayList<>();
        for (Uri uri : uris) {
            if (known.add(uri)) fresh.add(uri);
        }
        if (fresh.isEmpty()) return;
        int firstNumber = photoCounter + 1;
        photoCounter += fresh.size();

        ContentResolver resolver = getContentResolver();
        details.execute(() -> {
            List<Photo> found = new ArrayList<>();
            for (int i = 0; i < fresh.size(); i++) {
                found.add(describe(resolver, fresh.get(i), firstNumber + i));
            }
            main.post(() -> {
                if (destroyed) return;
                photos.addAll(found);
                hideMessages();
                render();
                for (Photo photo : found) loadThumbnail(photo);
            });
        });
    }

    /** Read the photo's file name and size from the app that shared it. */
    private static Photo describe(ContentResolver resolver, Uri uri, int number) {
        String name = null;
        long size = -1;
        try (Cursor cursor = resolver.query(uri,
                new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (nameColumn >= 0 && !cursor.isNull(nameColumn)) name = cursor.getString(nameColumn);
                if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) size = cursor.getLong(sizeColumn);
            }
        } catch (RuntimeException ignored) {
            // Some apps share photos without these details.
        }
        if (name == null && "file".equals(uri.getScheme())) name = uri.getLastPathSegment();

        String type = null;
        try {
            type = resolver.getType(uri);
        } catch (RuntimeException ignored) {
            // Unknown type: the name decides.
        }
        String extension = type == null ? null : MimeTypeMap.getSingleton().getExtensionFromMimeType(type);
        if ("jpeg".equals(extension)) extension = "jpg";
        String fallback = String.format(Locale.US, "photo-%d", number);
        name = Names.withExtension(Names.safeName(name, fallback), extension);
        return new Photo(uri, name, size);
    }

    private void loadThumbnail(Photo photo) {
        ContentResolver resolver = getContentResolver();
        thumbs.execute(() -> {
            Bitmap bitmap = null;
            try {
                bitmap = ImageLoader.load(resolver, photo.uri, THUMB_SIDE);
            } catch (IOException | RuntimeException | OutOfMemoryError ignored) {
                // The row shows a plain tile instead.
            }
            Bitmap result = bitmap;
            main.post(() -> {
                if (destroyed) return;
                photo.thumbnail = result;
                photo.thumbnailFailed = result == null;
                View row = photoList.findViewWithTag(photo);
                if (row != null) bindThumbnail(row, photo);
            });
        });
    }

    // ---- The list ----

    private void render() {
        boolean empty = photos.isEmpty();
        emptyCard.setVisibility(empty ? View.VISIBLE : View.GONE);
        listHeader.setVisibility(empty ? View.GONE : View.VISIBLE);
        photoList.setVisibility(empty ? View.GONE : View.VISIBLE);

        long total = 0;
        boolean sizeKnown = true;
        for (Photo photo : photos) {
            if (photo.size < 0) sizeKnown = false;
            else total += photo.size;
        }
        String count = getResources().getQuantityString(R.plurals.photo_count, photos.size(), photos.size());
        countText.setText(sizeKnown && !empty
                ? getString(R.string.two_parts, count, Formatter.formatShortFileSize(this, total))
                : count);

        photoList.removeAllViews();
        LayoutInflater inflater = getLayoutInflater();
        for (int i = 0; i < photos.size(); i++) {
            View row = inflater.inflate(R.layout.item_photo, photoList, false);
            bindRow(row, photos.get(i), i);
            photoList.addView(row);
        }
        updateEnabled();
    }

    private void bindRow(View row, Photo photo, int index) {
        row.setTag(photo);
        ((TextView) row.findViewById(R.id.number)).setText(String.format(Locale.getDefault(), "%d", index + 1));
        ((TextView) row.findViewById(R.id.name)).setText(photo.name);
        TextView size = row.findViewById(R.id.size);
        if (photo.size >= 0) {
            size.setText(Formatter.formatShortFileSize(this, photo.size));
            size.setVisibility(View.VISIBLE);
        } else {
            size.setVisibility(View.GONE);
        }
        bindThumbnail(row, photo);

        ImageButton up = row.findViewById(R.id.move_up);
        ImageButton down = row.findViewById(R.id.move_down);
        ImageButton remove = row.findViewById(R.id.remove);
        up.setContentDescription(getString(R.string.move_up, photo.name));
        down.setContentDescription(getString(R.string.move_down, photo.name));
        remove.setContentDescription(getString(R.string.remove, photo.name));
        setUsable(up, !busy && index > 0);
        setUsable(down, !busy && index < photos.size() - 1);
        setUsable(remove, !busy);
        up.setOnClickListener(v -> move(photo, -1));
        down.setOnClickListener(v -> move(photo, 1));
        remove.setOnClickListener(v -> {
            photos.remove(photo);
            hideMessages();
            render();
        });
    }

    private static void bindThumbnail(View row, Photo photo) {
        ImageView thumb = row.findViewById(R.id.thumb);
        thumb.setClipToOutline(true); // round corners from the background shape
        if (photo.thumbnail != null) {
            thumb.setImageBitmap(photo.thumbnail);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        } else {
            thumb.setImageResource(photo.thumbnailFailed ? R.drawable.ic_broken : R.drawable.ic_image);
            thumb.setScaleType(ImageView.ScaleType.CENTER);
        }
    }

    private void move(Photo photo, int step) {
        int from = photos.indexOf(photo);
        int to = from + step;
        if (busy || from < 0 || to < 0 || to >= photos.size()) return;
        photos.remove(from);
        photos.add(to, photo);
        hideMessages();
        render();
        // Keep the moved photo's button under the finger so it can be tapped again.
        View row = photoList.getChildAt(to);
        if (row != null) {
            View button = row.findViewById(step < 0 ? R.id.move_up : R.id.move_down);
            if (button.isEnabled()) button.requestFocus();
        }
    }

    private void updateEnabled() {
        boolean ready = !busy && !photos.isEmpty();
        setUsable(toPdf, ready);
        setUsable(toZip, ready);
        setUsable(addMore, !busy);
        setUsable(clearAll, !busy);
        emptyCard.setEnabled(!busy);
    }

    private static void setUsable(View view, boolean usable) {
        view.setEnabled(usable);
        view.setAlpha(usable ? 1f : 0.4f);
    }

    // ---- Converting ----

    private void convert(String kind) {
        if (busy || photos.isEmpty()) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
            waitingKind = kind;
            requestPermissions(new String[] {Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
            return;
        }
        start(kind);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_STORAGE || waitingKind == null) return;
        String kind = waitingKind;
        waitingKind = null;
        start(kind); // without the permission the file is still made, and can be shared
    }

    private void start(String kind) {
        boolean pdf = "pdf".equals(kind);
        List<Photo> list = new ArrayList<>(photos);
        busy = true;
        hideMessages();
        render();
        progressBar.setMax(list.size());
        showProgress(pdf, 0, list.size());
        progressCard.setVisibility(View.VISIBLE);
        scrollToBottom();

        Context app = getApplicationContext();
        worker.execute(() -> {
            Converter.Progress progress = (done, total) ->
                    main.post(() -> showProgress(pdf, done, total));
            Converter.Result result = null;
            String savedName = null;
            boolean failed = false;
            try {
                result = pdf ? Converter.toPdf(app, list, progress) : Converter.toZip(app, list, progress);
                if (result.file != null) {
                    main.post(() -> progressText.setText(R.string.saving));
                    try {
                        savedName = Saver.saveToDownloads(app, result.file);
                    } catch (IOException | RuntimeException e) {
                        savedName = null; // still shareable from the app
                    }
                }
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                failed = true;
            }
            Converter.Result finalResult = result;
            String finalName = savedName;
            boolean finalFailed = failed;
            main.post(() -> finished(pdf, finalResult, finalName, finalFailed));
        });
    }

    private void showProgress(boolean pdf, int done, int total) {
        if (destroyed) return;
        progressBar.setProgress(done);
        progressText.setText(getString(pdf ? R.string.progress_pdf : R.string.progress_zip,
                Math.min(done + 1, total), total));
    }

    private void finished(boolean pdf, Converter.Result result, String savedName, boolean failed) {
        if (destroyed) return;
        busy = false;
        progressCard.setVisibility(View.GONE);
        render();

        if (failed || result == null) {
            showError(getString(R.string.error_write));
            return;
        }
        if (result.file == null) {
            showError(getString(pdf ? R.string.error_none_pdf : R.string.error_none_zip));
            return;
        }

        lastFile = result.file;
        resultTitle.setText(savedName != null ? R.string.saved_title : R.string.not_saved_title);
        resultName.setText(savedName != null ? savedName : result.file.getName());
        String amount = pdf
                ? getResources().getQuantityString(R.plurals.page_count, result.added, result.added)
                : getResources().getQuantityString(R.plurals.photo_count, result.added, result.added);
        String details = getString(R.string.two_parts, amount,
                Formatter.formatShortFileSize(this, result.file.length()));
        if (savedName == null) details = details + "\n" + getString(R.string.not_saved_hint);
        resultDetails.setText(details);

        if (result.skipped.isEmpty()) {
            resultSkipped.setVisibility(View.GONE);
        } else {
            String names = TextUtils.join(getString(R.string.list_separator), result.skipped);
            resultSkipped.setText(getResources().getQuantityString(
                    pdf ? R.plurals.skipped_pdf : R.plurals.skipped_zip,
                    result.skipped.size(), result.skipped.size(), names));
            resultSkipped.setVisibility(View.VISIBLE);
        }
        resultCard.setVisibility(View.VISIBLE);
        scrollToBottom();
        if (savedName != null) {
            Toast.makeText(this, getString(R.string.saved_toast, savedName), Toast.LENGTH_SHORT).show();
        }
    }

    private void showError(String message) {
        errorText.setText(message);
        errorText.setVisibility(View.VISIBLE);
        scrollToBottom();
    }

    private void hideMessages() {
        resultCard.setVisibility(View.GONE);
        errorText.setVisibility(View.GONE);
    }

    private void scrollToBottom() {
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    // ---- Open and share ----

    private Uri lastUri() {
        if (lastFile == null || !lastFile.isFile()) {
            Toast.makeText(this, R.string.file_gone, Toast.LENGTH_LONG).show();
            return null;
        }
        return OutputProvider.uriFor(lastFile);
    }

    private void openResult() {
        Uri uri = lastUri();
        if (uri == null) return;
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, OutputProvider.mimeFor(lastFile.getName()));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_app, Toast.LENGTH_LONG).show();
        }
    }

    private void shareResult() {
        Uri uri = lastUri();
        if (uri == null) return;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(OutputProvider.mimeFor(lastFile.getName()));
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.setClipData(ClipData.newRawUri(lastFile.getName(), uri));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.share_title)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_app, Toast.LENGTH_LONG).show();
        }
    }
}

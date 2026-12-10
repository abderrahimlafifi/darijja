# Photo Pack (Android)

A small Android app that puts your photos into **one PDF** or **one ZIP**.

1. Tap **Tap to add photos** (or share photos to Photo Pack from your gallery).
2. Put them in order with the up and down arrows, or remove the ones you don't want.
3. Tap **Convert to PDF** or **Convert to ZIP**. The file is saved to **Downloads** as
   `converted-YYYY-MM-DD.pdf` or `converted-YYYY-MM-DD.zip`, and you can open or share it right away.

Works on Android 7 and newer, offline, with no ads and no internet permission. The screens are in English,
and in Arabic when the phone is set to Arabic. Light and dark mode follow the phone.

## Download

Every push that changes `photo-pack/` builds the app on GitHub Actions and publishes it as a release named
**Photo Pack 1.0.N** with the file `PhotoPack.apk`. Open the
[releases page](https://github.com/abderrahimlafifi/darijja/releases) on your phone, download `PhotoPack.apk`
and open it. Android asks once to allow installs from your browser or Files app.

## How it works

| Part | What it does |
| --- | --- |
| PDF | One photo per page on A4, turned to landscape for wide photos, fit inside a quarter-inch margin and centered. Photos are turned upright from their EXIF orientation, shrunk to at most 2560 px on the long side, and transparent areas become white. `SimplePdfWriter` writes the PDF itself, streaming one JPEG at a time, so memory use stays low. |
| ZIP | The original files, byte for byte, with their original names. Duplicates become `photo (1).jpg`, `photo (2).jpg`. |
| Skipped photos | A photo the phone can't read (for example HEIC on Android 8 and older) is left out of the PDF and listed, with a tip to use ZIP instead. |
| Saving | Android 10 and newer: `MediaStore.Downloads`, no permission needed. Android 7 to 9: asks once for storage permission; if refused, the file can still be shared. |

## Build locally

You need JDK 17 and the Android SDK (platform 34, build tools 34.0.0).

```bash
cd photo-pack
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew testDebugUnitTest lintDebug assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

`app/debug.keystore` is a standard debug key (passwords `android`) so every build has the same signature
and updates install over the previous version. It is not meant for Play Store publishing.

## Project layout

```
app/src/main/java/com/photopack/app/
  MainActivity.java      screen, photo list, picking, sharing
  Converter.java         builds the PDF or ZIP on a background thread
  SimplePdfWriter.java   minimal PDF writer, one JPEG per page
  ImageLoader.java       decodes photos upright and scaled
  Saver.java             copies the result into Downloads
  OutputProvider.java    lets other apps open or share the result
  Names.java             output names and duplicate renaming
app/src/main/res/        layouts, English and Arabic text, light and dark colors, icons
app/src/test/            unit tests for the PDF writer and names
.github/workflows/photo-pack.yml (repo root)   builds the APK and publishes the release
```

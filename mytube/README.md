# MyTube

A personal YouTube client for Android, installed from an APK (not from Google Play).

- **No ads.** Streams are read directly with [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor). The official YouTube player and the YouTube Data API are not used.
- **Browse.** Trending kiosks on Home, search with suggestions, channel pages, playlists, and a video page with description, views, likes, comments and related videos.
- **Player (Media3 / ExoPlayer).** Quality selector (separate video and audio streams merged with `MergingMediaSource`), playback speed, captions, fullscreen landscape, double tap to seek 10 seconds, resume from the last position.
- **Background playback.** A `MediaSessionService` with a media notification (play/pause, next, previous, seek bar) and lock screen controls. Audio keeps playing with the screen off or the app minimized. There is also an **Audio only** mode (loads only the audio stream) and **Picture in Picture**.
- **Your own account.** Email and password sign-up with email verification, sign-in, password reset and sign-out (Firebase Authentication). This is a MyTube account, not a Google account. You can also use the app without an account.
- **Sync.** Subscriptions (with a subscriptions feed), playlists, watch history, liked videos and Watch later are stored in Room on the phone, work offline, and sync to Cloud Firestore when online.
- **Import from YouTube.** Brings your YouTube subscriptions and the last 1000 videos of your watch history over from a [Google Takeout](https://takeout.google.com/takeout/custom/youtube) export (*Settings → Import from YouTube*, or the button on an empty Subscriptions tab). The file is read on the phone; MyTube never asks for your Google password.
- **For you.** Home opens on suggestions made on the phone: new uploads from your subscriptions mixed with videos related to what you watched recently.
- **Settings.** Default quality, dark/light theme, trending region and language, autoplay, resume, Picture in Picture, clear history, sign out.

Package name: `com.mytube.app` · minSdk 24 (Android 7.0) · targetSdk 37

---

## Contents

1. [What you need on your Mac](#1-what-you-need-on-your-mac)
2. [Create the Firebase project](#2-create-the-firebase-project)
3. [Create your signing key](#3-create-your-signing-key)
4. [Build the APK](#4-build-the-apk)
5. [Install the APK on your phone](#5-install-the-apk-on-your-phone)
6. [Build on GitHub Actions](#6-build-on-github-actions)
7. [When YouTube changes break playback: update NewPipeExtractor](#7-when-youtube-changes-break-playback-update-newpipeextractor)
8. [How it works](#8-how-it-works)
9. [Troubleshooting](#9-troubleshooting)

---

## 1. What you need on your Mac

All commands run from the `mytube/` folder of this repository.

**JDK 21** (17 or newer works):

```sh
brew install --cask temurin@21
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"   # add this line to ~/.zshrc
java -version
```

**Android SDK** with platform 37.2. Pick one option:

- **Android Studio** (easiest). Install it, open it once, and let it install the SDK. Then in *Settings → Languages & Frameworks → Android SDK* tick **Android 17 (API 37.2)**. The SDK lives in `~/Library/Android/sdk`.
- **Command line only:**

  ```sh
  brew install --cask android-commandlinetools
  export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools   # add to ~/.zshrc
  sdkmanager --licenses
  sdkmanager "platforms;android-37.2" "build-tools;37.0.0" "platform-tools"
  ```

Tell Gradle where the SDK is. Either export `ANDROID_HOME` as above, or create `mytube/local.properties` (it is git ignored):

```properties
sdk.dir=/Users/YOUR_NAME/Library/Android/sdk
```

You don't need to install Gradle. `./gradlew` downloads the right version (9.9.3) on first use.

---

## 2. Create the Firebase project

Firebase provides the email accounts and the cloud copy of your library. The free **Spark** plan is enough.

> You can skip this section. Without `google-services.json` the app still builds and works fully, but without accounts or sync: your library stays on the phone.

### 2.1 Create the project

1. Open <https://console.firebase.google.com> and sign in with any Google account. That account only administers the project; app users never see it.
2. Click **Create a project** (or **Add project**). Name it, for example `mytube`.
3. Google Analytics is not needed. Turn it off and click **Create project**.

### 2.2 Register the Android app and download `google-services.json`

1. On the project overview page, click the **Android** icon (*Add app*).
2. **Android package name:** `com.mytube.app` (it must match exactly).
3. Nickname: anything. **Debug signing certificate SHA-1:** leave empty (email/password sign-in doesn't need it).
4. Click **Register app**, then **Download google-services.json**.
5. Put the file here:

   ```
   mytube/app/google-services.json
   ```

   It is git ignored, so it is never committed.
6. Skip the remaining "Add Firebase SDK" steps in the console. The project is already set up for them.

### 2.3 Turn on Email/Password sign-in

1. In the left menu: **Build → Authentication → Get started**.
2. Open the **Sign-in method** tab and choose **Email/Password**.
3. Turn on **Email/Password** (leave *Email link (passwordless sign-in)* off) and click **Save**.
4. Optional: in the **Templates** tab you can change the sender name and text of the verification and password reset emails.

### 2.4 Create the Firestore database

1. In the left menu: **Build → Firestore Database → Create database**.
2. Choose a **location** close to you. It can't be changed later.
3. Choose **Start in production mode** and click **Create**.

### 2.5 Publish the security rules

The rules in [`firestore.rules`](firestore.rules) let each signed-in user read and write only their own data (`users/{their uid}/…`), and only after verifying their email address. Everything else is denied.

```
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /users/{userId}/{document=**} {
      allow read, write: if request.auth != null
                         && request.auth.uid == userId
                         && request.auth.token.email_verified == true;
    }
    match /{document=**} {
      allow read, write: if false;
    }
  }
}
```

To publish them, use the console or the CLI:

- **Console:** **Firestore Database → Rules**, replace everything with the contents of `firestore.rules`, then click **Publish**.
- **CLI:**

  ```sh
  npm install -g firebase-tools
  firebase login
  firebase use --add            # pick your project
  firebase deploy --only firestore:rules
  ```

No indexes need to be created; the app only uses single-field queries.

### 2.6 Rebuild

Build again (section 4). The app now opens on a sign-in screen. Create an account, open the link in the verification email, then tap **I've verified my email**.

---

## 3. Create your signing key

Android only installs an update over an existing app when both are signed with the same key. Create the key once:

```sh
cd mytube
./scripts/create-keystore.sh
```

This creates two files, both git ignored:

| File | Contents |
| --- | --- |
| `mytube/mytube-release.jks` | the signing key |
| `mytube/keystore.properties` | its path, alias and passwords (random, generated by the script) |

`app/build.gradle.kts` reads `keystore.properties` in its `signingConfigs` block. See `keystore.properties.example` for the format if you'd rather write the file yourself.

**Back up both files** (a password manager works). If you lose them, you'll have to uninstall the app (losing anything not synced) before you can install builds signed with a new key.

Without `keystore.properties` the release build still works, but it is signed with the debug key and Gradle prints a warning.

---

## 4. Build the APK

```sh
cd mytube
./gradlew assembleRelease
```

The signed APK is written to:

```
mytube/app/build/outputs/apk/release/app-release.apk
```

The first build downloads Gradle and the dependencies and takes a few minutes. The release build is minified with R8 and passes Android Lint's release checks.

For a quicker build while trying things out, use `./gradlew assembleDebug`. The debug APK is `app/build/outputs/apk/debug/app-debug.apk`; it is signed with the debug key, so uninstall it before installing a release build (or the other way around).

The version code is the number of git commits, so every new commit produces an APK that installs as an update.

---

## 5. Install the APK on your phone

### Option A: USB cable with adb (recommended)

1. On the phone, enable **Developer options**: *Settings → About phone*, tap **Build number** seven times.
2. In *Settings → System → Developer options*, turn on **USB debugging**.
3. On the Mac, install adb:

   ```sh
   brew install --cask android-platform-tools
   ```

4. Connect the phone with a USB cable. On the phone, accept **Allow USB debugging?** (tick *Always allow from this computer*).
5. Check that the phone is listed as `device` (not `unauthorized`), then install:

   ```sh
   adb devices
   adb install -r mytube/app/build/outputs/apk/release/app-release.apk
   ```

   `-r` replaces an existing install and keeps its data. Use the same command for every update.

Wireless also works on Android 11 and newer: *Developer options → Wireless debugging → Pair device with pairing code*, then `adb pair IP:PORT` and `adb connect IP:PORT`.

### Option B: copy the file to the phone

1. Get the APK onto the phone, for example:
   - upload it to Google Drive (or email it to yourself) and download it on the phone, or
   - connect the phone by USB, choose **File transfer** in the USB notification, and copy the APK into `Download` with [OpenMTP](https://openmtp.ganeshrvel.com) or Android File Transfer. AirDrop doesn't work with Android.
2. On the phone, open **Files → Downloads** and tap the APK.
3. When asked, allow **Install unknown apps** for that app (Files, Chrome or Drive), go back and tap **Install**.
4. Google Play Protect may warn that the app is from an unknown developer. Tap **More details → Install anyway**. It warns because the app isn't from the Play Store.

### After installing

- On Android 13 and newer, allow notifications when the app asks (on the first video you play). They show the playback controls in the notification shade.
- MyTube can open YouTube links. In Android settings, open *Apps → MyTube → Open by default*, choose **Add link**, and tick the YouTube links. You can also use **Share → MyTube** from the YouTube app or a browser.

---

## 6. Build on GitHub Actions

[`.github/workflows/mytube.yml`](../.github/workflows/mytube.yml) builds the signed release APK on every push that touches `mytube/` and uploads it as an **artifact**. You can also run it by hand from the **Actions** tab (*Run workflow*).

Add these **repository secrets** (*Settings → Secrets and variables → Actions → New repository secret*):

| Secret | Value |
| --- | --- |
| `MYTUBE_KEYSTORE_BASE64` | the key file as one line of base64: `base64 < mytube/mytube-release.jks \| tr -d '\n' \| pbcopy` copies it to the clipboard |
| `MYTUBE_KEYSTORE_PASSWORD` | `storePassword` from `keystore.properties` |
| `MYTUBE_KEY_ALIAS` | `keyAlias` from `keystore.properties` (`mytube`) |
| `MYTUBE_KEY_PASSWORD` | `keyPassword` from `keystore.properties` |
| `MYTUBE_GOOGLE_SERVICES_JSON` | the whole content of `google-services.json`: `pbcopy < mytube/app/google-services.json` |

To download the APK, open the finished run in the **Actions** tab and click the `MyTube-1.0.N` artifact under *Artifacts*. GitHub delivers it as a zip; unzip it to get the APK, then install it as in section 5.

If the signing secrets are missing, the run still succeeds but shows a warning, and the artifact is named `…-debug-key`. That APK can't update a build signed with your key. If `MYTUBE_GOOGLE_SERVICES_JSON` is missing, the APK has no accounts or sync.

The secrets are written to files only for the duration of the build and deleted at the end.

The repository's other workflow (`build.yml`, for Talk Translate) ignores changes under `mytube/`, so MyTube pushes don't trigger its release.

---

## 7. When YouTube changes break playback: update NewPipeExtractor

YouTube changes its site regularly, and old extractor versions stop working. Typical signs:

- Videos show **"Update the app"** ("YouTube changed something and this version can no longer read it").
- Playback fails with **HTTP 403**, or every video says it is unavailable.
- Home, search or channels stay empty or fail with a parsing error.

The NewPipe team usually ships a fix within days. To pick it up:

1. **Find the new version.** Check the [NewPipeExtractor releases](https://github.com/TeamNewPipe/NewPipeExtractor/releases) and the [JitPack page](https://jitpack.io/#TeamNewPipe/NewPipeExtractor). Releases are tags like `v0.27.2`. If the fix isn't released yet, you can also use a commit hash from the `dev` branch (the first 10 characters are enough on JitPack).
2. **Change one line** in `mytube/gradle/libs.versions.toml`:

   ```toml
   newpipeExtractor = "v0.27.1"    # change to the new tag or commit hash
   ```

3. **Build:**

   ```sh
   cd mytube
   ./gradlew assembleRelease --refresh-dependencies
   ```

   The first JitPack build of a new version can take a few minutes. If Gradle times out on it, run the command again.
4. **If it doesn't compile**, the extractor's API changed. All code that touches it is in a few files:
   - `app/src/main/java/com/mytube/app/data/extractor/`: `YouTubeRepository.kt` (kiosks, search, channels, playlists, comments), `Mappers.kt` (converts extractor items to app models), `OkHttpDownloader.kt` (HTTP requests) and `ExtractorManager.kt` (initialization, region and language).
   - `app/src/main/java/com/mytube/app/player/`: `StreamSelector.kt` (choosing streams), `MediaSourceBuilder.kt` (DASH and HLS manifests) and `StreamDataSources.kt` (request headers for video data).

   When unsure how to adapt, look at how the [NewPipe app](https://github.com/TeamNewPipe/NewPipe) changed in the commit that bumped the same extractor version; it uses the same APIs.
5. **Test** a normal video, a live stream, search and a channel. Then install the new APK over the old one (`adb install -r …`, or a new GitHub Actions build). Your data stays.

If streams still return 403 after updating, compare the request headers in `StreamDataSources.kt` (and the `USER_AGENT` in `OkHttpDownloader.kt`) with NewPipe's current player code. YouTube sometimes changes what it expects there too.

The current extractor version is shown in *Settings → About*.

---

## 8. How it works

```
app/src/main/java/com/mytube/app/
├── data/
│   ├── extractor/   NewPipeExtractor: OkHttp Downloader, repository (runs on Dispatchers.IO), mappers
│   ├── local/       Room: library tables and DAOs
│   ├── library/     LibraryRepository (history, likes, Watch later, subscriptions, playlists)
│   ├── auth/        Firebase email/password authentication
│   ├── sync/        Firestore sync, WorkManager worker and scheduler
│   ├── importer/    Google Takeout import (subscriptions, watch history)
│   ├── recommend/   the "For you" home feed
│   ├── settings/    DataStore preferences
│   └── network/     connectivity
├── player/          PlaybackService (MediaSessionService), PlaybackManager (queue), stream selection
├── ui/              Compose screens (MVVM with Hilt view models), player UI, navigation
├── domain/          app models and error types
├── di/              Hilt modules
└── util/            formatting and YouTube link parsing
```

- **Architecture.** MVVM with Hilt, coroutines and Flow, Navigation Compose with typed routes, and Coil for thumbnails.
- **Errors.** Extractor exceptions are mapped to four clear states: *no internet*, *video unavailable*, *age-restricted* and *extractor broken* (shown as "Update the app").
- **Playback.** `PlaybackManager` fetches the stream info, picks streams for the chosen quality (H.264, then VP9 or AV1 if the phone can decode them), and builds a `MergingMediaSource` of the video-only stream, the audio stream and optional captions. The ExoPlayer lives in `PlaybackService`, so it keeps playing when the activity is gone. While the app is in the background (and not in Picture in Picture) the video track is disabled, so only audio is decoded. Expired stream URLs (HTTP 403) are refreshed once automatically.
- **Sync.** Room is the source of truth. Every change sets `updatedAt` and a `dirty` flag; deletions keep a tombstone row. A WorkManager job (with a network constraint) pushes dirty rows, then pulls documents whose server timestamp is newer than the last sync. On a conflict the newest change wins. Sync runs a few seconds after each change, when the app opens or goes to the background, and every 4 hours. Firestore layout:

  ```
  users/{uid}/history/{videoId}
  users/{uid}/liked/{videoId}
  users/{uid}/watchLater/{videoId}
  users/{uid}/subscriptions/{channelId}
  users/{uid}/playlists/{playlistId}     (videos stored in an array)
  ```

  What you saved while signed out moves into your account when you sign in.

---

## 9. Troubleshooting

| Problem | Fix |
| --- | --- |
| **App not installed** / "package conflicts with an existing package" | The installed app was signed with a different key (for example a debug build). Uninstall it first. Sync covers your library if you were signed in. |
| Gradle says **SDK location not found** | Set `ANDROID_HOME` or create `mytube/local.properties` (section 1). |
| Build fails with a JitPack timeout | Run it again. JitPack builds new versions on first request. |
| Sign-in works, but nothing syncs | Publish the rules (2.5) and make sure the email is verified. The rules reject unverified accounts. |
| No playback notification | Allow notifications for MyTube in Android settings (Android 13+). Playback still continues without it. |
| Playback stops in the background | Some phones (Xiaomi, Huawei, Samsung and others) kill background apps aggressively. Set battery usage for MyTube to *Unrestricted*. |
| "Age-restricted video" | These need a signed-in Google account on YouTube, which this app deliberately doesn't use. |
| "YouTube is limiting requests" | YouTube asked to confirm you're not a bot. Wait a while or switch between Wi-Fi and mobile data. |
| Everything fails with "Update the app" | See section 7. |

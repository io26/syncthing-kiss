# Syncthing KISS

Unmodified [Syncthing](https://syncthing.net) for Android, in the thinnest possible wrapper:
a background service that runs the syncthing binary, and a WebView that shows Syncthing's own web GUI.
Everything is configured in that GUI, as on a desktop.

New stable Syncthing releases are built and published here automatically, usually within a day.

## Why KISS

KISS stands for *keep it simple, stupid*. Android apps for Syncthing tend to stall:
every Syncthing feature needs a native screen, every Android release needs fixes, and a fork drifts further from upstream with each patch.
This project avoids all of that by doing as little as possible:

- **Upstream does the work.** The syncthing binary is built from the release tag with no patches.
  The GUI is Syncthing's own, so new Syncthing features show up without any change here.
- **No native UI.** There are no settings screens that duplicate Syncthing's configuration, and so nothing to keep in sync with it.
- **No dependencies.** The app uses only the Android framework: no AndroidX, no Kotlin, no libraries.
  The only versions to bump are the Android SDK and the Android Gradle plugin.
- **Small enough to read.** About 300 lines of Java in three classes.
- **Releases are automatic.** A daily workflow notices a new stable Syncthing release, builds it, signs it and publishes it.
  Version numbers are derived from Syncthing's, so there is nothing to edit.
- **No Play Store.** Releases go to GitHub only, for Obtainium. That avoids store review of the all-files access permission and Play's yearly deadlines for raising `targetSdk`.

The trade-offs are deliberate:

- Folder paths are typed into the GUI; there is no Android folder picker.
- There are no run conditions such as "only on Wi-Fi" or "only while charging"; Syncthing runs until you shut it down.
- The GUI is the desktop one. It works on a phone, but it isn't designed for one.
- One universal APK of about 45 MB instead of one per architecture.

## Install and update

Use [Obtainium](https://github.com/ImranR98/Obtainium): add this repository's URL as an app.
Alternatively, download the APK from [Releases](../../releases).

Releases are signed with this certificate; you can check it with [AppVerifier](https://github.com/soupslurpr/AppVerifier):

```
io.github.io26.syncthingkiss
27:3E:97:F9:69:A7:65:0F:B3:05:65:33:80:B8:52:AF:3E:E1:5B:C6:4A:7A:E2:DD:90:E2:23:CB:02:9E:93:D2
```

On first start the app asks for:

- **All files access**, so Syncthing can sync any folder. In the GUI, `~` means the shared storage root, so `~/DCIM` is `/storage/emulated/0/DCIM`.
- **Notifications**, for the persistent "Syncthing is running" notification. It is a silent one: it sits in the notification shade without a status bar icon.
- **Unrestricted battery use**, so Android doesn't suspend syncing in the background.

Each permission is requested only once. If you decline one, grant it later in Android's app settings.

Syncthing starts at boot and keeps running until you choose *Actions → Shutdown* in the GUI.
Opening the app starts it again.
After a reboot, give it a minute: Android delivers the boot event to apps one after another, so the start can take 20 seconds or more after unlocking.

Don't run another Syncthing app at the same time: both would need the same ports (8384 for the GUI, 22000 for syncing).
Uninstalling an app deletes its Syncthing identity, so the next install gets a new device ID that you pair again.

Tested on a Pixel 9 with Android 17.

## How it works

| File | Purpose |
|---|---|
| `build-syncthing.sh` | Builds syncthing from the upstream release tag for arm64, armv7 and x86_64 with the Android NDK (`GOOS=android`, so DNS and network interfaces work). The output goes to `src/main/jniLibs/<abi>/libsyncthing.so`; Android only allows apps to execute files from the native library folder. |
| `SyncthingService.java` | Foreground service. Runs `syncthing generate` (creates keys and config, sets the GUI login), then `syncthing serve`. Syncthing's own monitor process handles restarts. |
| `MainActivity.java` | WebView that waits for the GUI port and logs in automatically. |
| `BootReceiver.java` | Starts the service after boot and after app updates. |
| `.github/workflows/build.yml` | Checks daily for a new stable Syncthing release, then builds, signs and publishes it. |

The GUI listens on `127.0.0.1:8384` only. It is protected by a random password that only this app knows, so other apps on the phone cannot control Syncthing.
If you change the GUI user or password in Syncthing's settings, the app resets them the next time it starts.

## One-time repository setup

1. Create a signing key. Keep it safe: without it, existing installs cannot be updated.

   ```sh
   keytool -genkeypair -keystore release.jks -alias release \
     -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Syncthing KISS"
   base64 -w0 release.jks > release.jks.b64
   ```

2. In the repository go to *Settings → Secrets and variables → Actions* and add:

   | Secret | Value |
   |---|---|
   | `KEYSTORE_BASE64` | contents of `release.jks.b64` |
   | `KEYSTORE_PASSWORD` | the password you entered |
   | `KEY_ALIAS` | `release` |
   | `KEY_PASSWORD` | the same password (PKCS12 keystores use one password) |

3. Run the *Build* workflow manually once (*Actions → Build → Run workflow*) to publish the first release.

## Maintenance

- **New Syncthing version:** nothing to do.
- **Changes to the app itself:** run the workflow manually with the same Syncthing version and `revision` set to 1, 2, …
  This publishes, for example, `v2.2.0-1`.
- **Now and then:** raise `compileSdk`/`targetSdk` and the Android Gradle plugin version in `build.gradle`.
  Outside the Play Store this is never urgent: Android only refuses to install apps that target very old versions.
  Update Gradle with `./gradlew wrapper --gradle-version <version>`.

The version code is derived from the Syncthing version (`2.2.0` → `2020000`, plus the revision), so updates always install over older ones.

If the scheduled build fails, the cause is almost always an upstream change:

- Syncthing changed the flags of its `build.go` (`-goos`, `-cc`, `-version`, `-no-upgrade`, `-build-out`, `EXTRA_LDFLAGS`).
- A Go update broke the `-checklinkname=0` workaround needed by the `wlynxg/anet` library.
- The GitHub runner image changed its preinstalled NDK, Go or Android SDK.

If a release builds but Syncthing doesn't start, check whether Syncthing changed a command-line flag or environment variable the app relies on:
`generate --gui-user/--gui-password`, `serve --home/--no-browser/--log-file`, `STGUIADDRESS`.
Syncthing's log is `Android/data/io.github.io26.syncthingkiss/cache/syncthing.log` on the phone's storage, reachable from a PC over USB.

## Building locally

Requires JDK 21, the Android SDK with the NDK, and Go.

```sh
git clone --depth 1 --branch v2.2.0 https://github.com/syncthing/syncthing syncthing-src
ANDROID_NDK_HOME=$ANDROID_HOME/ndk/<version> ./build-syncthing.sh syncthing-src v2.2.0
./gradlew assembleRelease -PsyncthingVersion=2.2.0
# Without the SIGNING_* environment variables the APK is signed with the debug key.
adb install build/outputs/apk/release/*.apk
```

Syncthing is a trademark of the Syncthing Foundation. This project is not affiliated with it.

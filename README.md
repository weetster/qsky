# QSky

A Bluesky client for the **BlackBerry Q10**, packaged as an Android APK that runs
in the BlackBerry 10 Android runtime.

As of late 2026 there's no known Bluesky client for BlackBerry 10, and none for
Android 4.x either. QSky aims to fill that gap for the fun of it.

## Target device

| | |
|---|---|
| Device | BlackBerry Q10 |
| OS | BlackBerry 10.2.1.3247 |
| Android runtime | Jelly Bean 4.2.2 (API 17) |
| Screen | 720×720, square |
| Input | Physical QWERTY keyboard + touch |
| Google Play Services | Not available |

BlackBerry 10.2.1 and later can install `.apk` files directly.

## Status

**Step 1: TLS test app.** The `tlstest` module is a one-screen app that checks
whether the Q10 can reach Bluesky over HTTPS. Nothing else is built yet.

### Current status (2026-11-15)

- The `tlstest` APK builds on GitHub Actions
  ([run 1](https://github.com/weetster/qsky/actions/runs/43668780482), artifact
  `qsky-tlstest-apk`).
- **On the Q10 it fails with "Unable to install this app."** BB10 rejected the
  package before the app ever ran, so the TLS checks haven't run yet.
- APK inspected (2026-11-14, CI run 43675419503, build-tools 36.0.0):
  - `apksigner verify`: passes for minSdk 17. Signed v1 + v2 (no v3/v4) with
    the Android debug key. Two `META-INF/` files are **not covered by the v1
    signature**: `com/android/build/gradle/app-metadata.properties` and
    `version-control-info.textproto`.
  - `aapt2 dump badging`: `minSdkVersion 17`, `targetSdkVersion 17`, one
    launcher activity, framework Holo theme. **No app icon** (`icon=''`).
    `native-code: 'armeabi-v7a' 'x86'`.
  - `unzip -l`: resource paths are shortened by AGP (`res/v9.xml` instead of
    `res/layout/activity_main.xml`). Native libs are stored uncompressed under
    `lib/`. `zipalign -c 4` passes.

**Fix attempt 1 (2026-11-14, CI run 43675997028):** adds a launcher icon,
leaves the VCS info file out, strips `app-metadata.properties` in CI, keeps
normal `res/` paths, and signs v1 + v2 with the committed test key. `apksigner`
now gives no warnings. Not yet tried on the Q10. If it still fails, try the
remaining items below (v1-only signing, then no native libs).

Suspected causes, roughly in order of likelihood:

0. **Things the inspection turned up.** Each is harmless on real Android 4.2,
   but BB10's APK-to-BAR converter may be stricter:
   - No launcher icon. BB10 builds its home-screen entry from it.
   - Unsigned files in `META-INF/`. Remove with `vcsInfo { include false }`
     and `packaging.resources.excludes`.
   - Shortened resource paths. Turn off with
     `android.enableResourceOptimizations=false`.
1. **Signature format.** AGP 8 signs with APK Signature Scheme v1 + v2 (maybe
   v3). BB10 converts APKs to its own BAR format and may not cope with the
   newer schemes. Try **v1-only** signing (`enableV1Signing true`, v2/v3/v4
   `false`).
2. **Native libraries.** The APK includes Conscrypt's `.so` files for
   `armeabi-v7a` and `x86`. BB10's converter may reject them, or reject the x86
   copy. Try a build with no native libraries, and one with `armeabi-v7a` only.
3. **minSdk.** `minSdk 17` assumes the runtime reports API 17. If it reports
   less, install fails. Try a minimal "hello" APK with `minSdk 14` that shows
   `Build.VERSION.SDK_INT` and `Build.CPU_ABI`.
4. **Phone settings.** Check that BB10 allows installing apps from other
   sources, and try turning off "Inspect apps before installing." Also check
   whether any other APK installs on this Q10.

Planned next step: have CI build a small set of APKs that each change one of
the above (hello v1-only, hello v1+v2, tlstest v1-only, tlstest without native
libs). It should also print `aapt2 dump badging`, `apksigner verify -v`, and
`unzip -l` for each into the build log, then try each APK on the Q10. Use one
committed test keystore for all of them so builds can update each other.

## Why HTTPS is the first hurdle

Checks against Bluesky's servers in November 2026 found:

| Host | Used for | Certificate chains to | Accepts Android 4.2's ciphers? |
|---|---|---|---|
| `bsky.social` | Login | Amazon Root CA 1 (via Starfield G2) | **No.** Only TLS 1.2 ECDHE + AES-GCM |
| `public.api.bsky.app` | Public reads | ISRG Root X1 (Let's Encrypt) | Yes (CBC suites accepted) |

Android 4.2 has three problems here:

1. **TLS 1.2 is off by default.** It has to be turned on per socket.
2. **No AES-GCM cipher suites.** These arrived in Android 5.0, so `bsky.social`
   rejects the device's own TLS stack no matter what.
3. **Stale root certificates.** The device's trust store is from about 2014
   and lacks the roots these hosts chain to.

QSky's answer:

- Bundle **Conscrypt 2.5.2**, the last release that supports Android 4.x (2.6+
  need API 21). It brings its own BoringSSL with modern ciphers. BB10 10.2.1
  supports native code, and Conscrypt includes an ARMv7 build.
- Turn on TLS 1.2 on every socket.
- Ship current root certificates in `assets/certs/` and trust them alongside
  the system store. Certificate checks stay fully on.

## The TLS test app

`tlstest` tries three setups against every Bluesky host QSky will need:

| Mode | What it is |
|---|---|
| Conscrypt + bundled roots | The planned approach. Expected to pass. |
| Stock TLS 1.2 + bundled roots | Device TLS with 1.2 turned on. Expected to fail on `bsky.social`. |
| Stock defaults | An unmodified client, as a baseline. |

Hosts checked, in order. Later ones are discovered from earlier responses.

1. **AppView:** `public.api.bsky.app` (profile of `bsky.app`)
2. **Entryway:** `bsky.social` (`describeServer`)
3. **PLC directory:** `plc.directory` (resolves the DID to its server)
4. **PDS:** the server found in step 3 (`_health`)
5. **CDN:** the avatar image URL from step 1

The report also lists the device model, Android version, clock (TLS fails if
it's wrong), the stock TLS protocols and ciphers, and whether Conscrypt's
native library loaded.

Keyboard: **R** runs the checks, **C** copies the report, **S** shares it (by
email, for example).

### Getting the APK

Every push to `main` builds the APK with GitHub Actions:

1. Open the repo's **Actions** tab, then the latest **Build APK** run.
2. Download the **qsky-tlstest-apk** artifact (a zip containing
   `qsky-tlstest.apk`).

To build locally with the Android SDK installed:

```sh
./gradlew :tlstest:assembleRelease
# tlstest/build/outputs/apk/release/tlstest-release.apk
```

The release APK is signed with a test key committed at
`tlstest/qsky-test.keystore` (password `android`), so every build has the same
signature and can install over the previous one. CI also strips AGP's unsigned
`META-INF/com/android/build/gradle/app-metadata.properties` and re-signs, so a
local build still contains that file.

### Installing on the Q10

1. Copy the APK to the Q10 (USB, email attachment, or browser download). For
   USB from Linux, see [Copying files to the Q10 over USB](#copying-files-to-the-q10-over-usb).
2. Open it from the File Manager to install.
3. Make sure the phone's date and time are correct.
4. Open **QSky TLS Test**, press **R**, then **S** to send yourself the report.

### Copying files to the Q10 over USB

BB10 doesn't show up as a USB drive. Over USB it creates a small network link
and shares its storage over SMB (Windows file sharing), using the old SMB1
protocol. Modern Linux disables SMB1 by default, so it has to be switched on
for the session. These steps are for a Linux PC with GNOME's `gio`/gvfs.

**1. Plug in the phone and find its address.**

```sh
ip -br addr | grep enx
```

Look for an `enx...` interface with a `169.254.x.x/30` address (this PC). The
phone is the other address in that /30, normally one lower. Last time:

- PC: `169.254.240.162`
- Phone: `169.254.240.161`

Check the phone is reachable:

```sh
ping -c2 169.254.240.161
```

**2. Enable SMB1 for your user.**

```sh
mkdir -p ~/.smb
cat > ~/.smb/smb.conf <<'EOF'
[global]
   client min protocol = NT1
   client max protocol = NT1
   client lanman auth = yes
   client ntlmv2 auth = no
EOF
```

Without this, listing shares fails with
`Failed to retrieve share list from server: Software caused connection abort`.

While this file exists, SMB connections to newer servers (a NAS, for example)
won't work. Remove it when you're done (step 6).

**3. Set up the phone.** In **Settings → Storage and Access**, make sure USB
access is on and that a storage access password is set. (On most BB10 versions
the password is created when you turn on **Access Using Wi-Fi**. A lock-screen
device password may also work.)

List the shares to confirm it's working:

```sh
gio mount -a smb://169.254.240.161/
gio list smb://169.254.240.161/
```

Shares: `media` (internal storage) and `removable_SDCARD` (microSD card).

**4. Mount.** Run this in a normal terminal so you can type at the prompts:

```sh
gio mount smb://169.254.240.161/media
```

- **User:** anything (e.g. `blackberry`)
- **Domain:** leave blank
- **Password:** the phone's storage access password

For the SD card, use `smb://169.254.240.161/removable_SDCARD`.

To run it without prompts (e.g. inside Claude Code with `!`), pipe the answers
in. The password will end up in your shell history:

```sh
printf 'blackberry\n\nYOUR_PASSWORD\n' | gio mount smb://169.254.240.161/media
```

**5. Copy files.** The share appears as "media" in the file manager, and at:

```
/run/user/1000/gvfs/smb-share:server=169.254.240.161,share=media/
```

Folders: `music`, `photos`, `videos`, `documents`, `downloads`, `books`,
`camera`, `voice`, `misc`, `print`. For an APK, `downloads` is a good place:

```sh
cp qsky-tlstest.apk "/run/user/1000/gvfs/smb-share:server=169.254.240.161,share=media/downloads/"
```

**6. Clean up.**

```sh
gio mount -u smb://169.254.240.161/media
rm ~/.smb/smb.conf
```

Troubleshooting:

- **`Anonymous access denied`**: you need to give a password (step 4).
- **`Software caused connection abort`**: `~/.smb/smb.conf` is missing (step 2).
  If you just created it, a gvfs SMB daemon that was already running may still
  have the old settings; log out and back in, or run `pgrep -a gvfsd-smb` and
  kill those processes by PID.
- **Phone address is different**: re-check step 1 and substitute the new IP
  everywhere.

## Planned features

1. Log in with a Bluesky **app password**, with automatic token refresh
2. Home timeline with paging
3. Post, like, repost, reply
4. Threads, profiles, notifications (polled, since there's no push)
5. Image thumbnails and image posts
6. Q10 keyboard shortcuts in the style of native BB10 apps

## Technical approach

- **Language and UI:** Java with plain Android framework widgets. No AndroidX,
  since current releases need a newer API level.
- **Networking:** OkHttp 3.12.x (the last line that supports old Android) on top
  of Conscrypt 2.5.2.
- **JSON:** the built-in `org.json`.
- **Auth:** `com.atproto.server.createSession` with an app password. Bluesky's
  OAuth login needs DPoP and a modern browser, which this device can't provide.

### Bluesky API at a glance

All calls are XRPC (HTTP + JSON) at `/xrpc/<method>`. Logged-in calls send
`Authorization: Bearer <accessJwt>` to the user's PDS (the server listed in the
session's `didDoc`).

| Purpose | Method |
|---|---|
| Log in / refresh | `com.atproto.server.createSession`, `com.atproto.server.refreshSession` |
| Timeline | `app.bsky.feed.getTimeline` |
| Thread / author feed | `app.bsky.feed.getPostThread`, `app.bsky.feed.getAuthorFeed` |
| Profile | `app.bsky.actor.getProfile` |
| Notifications | `app.bsky.notification.listNotifications` |
| Post / like / repost / follow | `com.atproto.repo.createRecord` (`app.bsky.feed.post`, `.like`, `.repost`, `app.bsky.graph.follow`) |
| Undo | `com.atproto.repo.deleteRecord` |
| Image upload | `com.atproto.repo.uploadBlob` |

Unauthenticated reads can use `https://public.api.bsky.app`.

## Repository layout

```
tlstest/                      TLS test app (module)
  src/main/java/app/qsky/net/   Networking code to reuse in the real app
  src/main/java/app/qsky/tlstest/  Test screen and checks
  src/main/assets/certs/        Bundled root certificates (PEM)
.github/workflows/build.yml   Builds the APK on every push to main
```

## References

- Bluesky developer docs: https://docs.bsky.app
- AT Protocol specs: https://atproto.com/specs
- BB10 Android runtime announcement:
  https://devblog.blackberry.com/2013/11/the-blackberry-runtime-for-android-apps-just-got-a-whole-lot-sweeter
- Conscrypt: https://github.com/google/conscrypt

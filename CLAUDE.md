# CLAUDE.md

Guidance for Claude Code when working in this repository.

## Git workflow (always follow)

- **Always commit to `main` and push to `main`** unless the user says otherwise.
- **No branches.** Don't create feature branches or session branches.
- **No pull requests.** Don't open PRs.

## Project

QSky is a Bluesky client for the BlackBerry Q10 (BlackBerry OS 10.2.1.3247),
delivered as an Android APK that runs in the BB10 Android runtime. See
`README.md` for the full plan.

## Naming

- In prose, docs, and UI text, the name is **QSky** (capital Q, capital S).
- Use lowercase `qsky` only in code identifiers, package names (`app.qsky.*`),
  file names, and the repository name.

## Layout and build

- `app/` is the QSky app, `tlstest/` the TLS test app. Shared networking
  (`app.qsky.net`, bundled root certs) is the `net/` library module; both
  apps depend on it. Get HTTP clients only from `HttpClients.shared()`.
- Build APKs with `scripts/build-apk.sh` (it strips and re-signs; CI runs it).
- GitHub Actions (`.github/workflows/build.yml`) builds the APK on every push to
  `main`. Check that run after pushing.
- Cloud sessions may not have the Android SDK, and Maven Central may rate-limit
  them. Without the SDK, compile-check Java against the
  `org.robolectric:android-all:4.2.2_r1.2-robolectric-r1` jar on the classpath
  (with `javac --release 8`), and rely on CI for the real build.

## Hard platform constraints

- **`minSdkVersion 17`** (Android 4.2.2 Jelly Bean). Don't use any API above 17
  without a runtime version check and a fallback.
- **Java only**, language level compatible with the build tools used for API 17.
  Don't add Kotlin unless the user asks.
- **No AndroidX / AppCompat / Material Components.** Use framework widgets only.
- **No Google Play Services** (no FCM, no Play-based APIs). Poll instead of push.
- **Networking: OkHttp 3.12.x only.** Newer OkHttp versions need a higher API
  level.
- **JSON: `org.json`.** Avoid large reflection-based libraries.
- Keep the APK and memory use small. The Q10 has 2 GB RAM and runs Android apps
  in a compatibility layer.

## TLS (critical)

- `bsky.social` accepts only TLS 1.2 ECDHE + AES-GCM, which Android 4.2's own
  TLS stack lacks. Use **Conscrypt 2.5.2** (`org.conscrypt:conscrypt-android`)
  as the TLS provider. Don't upgrade it: 2.6+ require API 21.
- Enable TLS 1.2 explicitly on every `SSLSocket` (wrap the socket factory).
  It's off by default before API 20.
- Ship current root CAs (ISRG Root X1, Google Trust Services roots) in the app
  and trust them **in addition to** the system store. Never disable certificate
  checks or hostname verification.
- Every HTTP client in the app, including image loading, must use the same
  configured OkHttp client.

## Bluesky / AT Protocol rules

- Log in with **app passwords** via `com.atproto.server.createSession`. Refresh
  with `com.atproto.server.refreshSession`. Don't attempt OAuth.
- After login, send requests to the PDS from the session's `didDoc`, not a
  hard-coded `bsky.social`.
- Store tokens only in private app storage. Never log tokens or passwords.
- Rich-text facet offsets are **UTF-8 byte offsets**. Java strings are UTF-16,
  so convert explicitly.
- Posts are limited to 300 graphemes.
- Prefer the thumbnail URLs in feed responses over full-size images.

## UI

- Design for a **720×720 square screen**.
- Support the physical keyboard: single-key shortcuts in the style of native
  BB10 apps, and full use without touch where practical.

## Testing

- The real target is the Q10 itself. An API 17 emulator works for quick checks
  but doesn't reproduce BB10 runtime quirks, especially around TLS.

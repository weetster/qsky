# CLAUDE.md

Guidance for Claude Code when working in this repository.

## Git workflow (always follow)

- **Always commit to `main` and push to `main`** unless the user says otherwise.
- **No branches.** Don't create feature branches or session branches.
- **No pull requests.** Don't open PRs.

## Project

qsky is a Bluesky client for the BlackBerry Q10 (BlackBerry OS 10.2.1.3247),
delivered as an Android APK that runs in the BB10 Android runtime. See
`README.md` for the full plan.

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

# qsky

A Bluesky client for the **BlackBerry Q10**, packaged as an Android APK that runs
in the BlackBerry 10 Android runtime.

As of late 2026 there's no known Bluesky client for BlackBerry 10, and none for
Android 4.x either. qsky aims to fill that gap for the fun of it.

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

Early planning. Nothing is built yet.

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
- **Networking:** OkHttp 3.12.x, the last line that supports old Android.
- **JSON:** the built-in `org.json`.
- **TLS:** Android 4.2 supports TLS 1.2 but doesn't turn it on by default, and
  its trusted root certificates date from around 2014. qsky turns on TLS 1.2
  itself and ships current root certificates (ISRG Root X1, Google Trust
  Services) inside the app.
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

## Installing on the Q10

Once there's a build:

1. Build the APK.
2. Copy it to the Q10 (USB, email, or download through the browser).
3. Open it from the File Manager to install.
4. In Bluesky (on any device), go to **Settings → Privacy and security → App
   passwords**, create one, and use it to log in to qsky.

## References

- Bluesky developer docs: https://docs.bsky.app
- AT Protocol specs: https://atproto.com/specs
- BB10 Android runtime announcement:
  https://devblog.blackberry.com/2013/11/the-blackberry-runtime-for-android-apps-just-got-a-whole-lot-sweeter

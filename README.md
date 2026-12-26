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

**Step 1: TLS test app — done.** The `tlstest` module is a one-screen app
that checks whether the Q10 can reach Bluesky over HTTPS. It passed on the
Q10 (details below).

**Step 2: QSky app with login — done.** It logs in and shows the home
timeline on the Q10 (confirmed 2026-11-15). The `app` module is the real
client. So far it can:

- Log in with a handle (or email) and an **app password**, via
  `com.atproto.server.createSession` on `bsky.social` (or another server you
  name). If Bluesky emails a sign-in code, a code field appears.
- Send every logged-in request to the account's own PDS, taken from the
  `didDoc` in the login response. The header shows which PDS it's using.
- Keep the session (tokens, never the password) in private app storage, and
  refresh it with `refreshSession` when the server says the access token has
  expired. If the refresh token is dead too, it goes back to the login screen.
- Show your profile name and the home timeline (`getTimeline`), 30 posts at a
  time, loading more as you scroll (up to 600). Pictures, link cards and
  quotes show with thumbnails (step 5).
- Log out from the menu (`deleteSession`, then forget the tokens).

Timeline keys: **R** refresh, **T** top, **B** bottom, **Space** /
**Shift+Space** page down / up, **J** / **K** next / previous post, **M** load
more, **Enter** open the post's thread, **C** new post, **P** photo post (step
5b), **E** reply, **L** like, **S** repost (see step 4). On the login screen, **Enter** in the
password field logs in.

Still to check on the Q10: leave the app for a few hours (the access token
lasts about 2 hours) and press **R** to check the token refresh.

**Step 3: threads — working on the Q10.** Tap a post, or press
**Enter**, to open its thread (`getPostThread`, 6 reply levels, up to 40
parents):

- The posts it replies to come first, oldest at the top, then the post itself
  (highlighted, with its full date), then its replies, indented by depth.
  Replies more than 5 levels deep stop indenting and say who they reply to.
- Choosing any other post opens its thread on top; Back returns.
- Where the server stopped (too deep, or too many replies), a grey
  "N more replies" row opens that post's thread. Deleted and blocked posts
  show as grey notes. A thread is capped at 400 rows.

Thread keys: **Enter** open post, **C** new post, **P** photo post, **E** reply, **L** like, **S** repost,
**F** back to the focused post, **R** refresh, **Backspace** back, plus
**T** / **B** / **Space** / **Shift+Space** / **J** / **K** as in the
timeline. Keys act on the post at the top of the
screen.

To check on the Q10: open a reply from the timeline and confirm its parents
show above it; open a post with many replies and follow a "more replies" row;
check **J**/**K** then **Enter** opens the post you expect.

**Step 4: post, like, repost, reply — working on the Q10** (confirmed
2026-11-23).
All four write records to your own repo with `com.atproto.repo.createRecord`,
and undoing a like or repost uses `deleteRecord`.

- **New post** (**C**, or the menu) and **reply** (**E**) open a compose
  screen. A counter shows how many of Bluesky's 300 characters are left
  (counted as graphemes, so an emoji counts as one); it turns orange near
  the limit and red past it. **Alt+Enter** or the Post button sends it.
  Back asks before throwing away text.
- Replies quote the post you're answering and point at the thread's root,
  so they land in the right thread.
- `@handle` mentions, `https://` links and `#tags` become rich-text
  facets, with UTF-8 byte offsets. Mentions are resolved to DIDs with
  `resolveHandle`; a handle that doesn't resolve stays plain text.
- **Like** (**L**) and **repost** (**S**) show straight away and are
  rolled back if the server says no. Press the key again to undo. Your own
  likes and reposts show in bold blue in the counts line.
- Long-press any post for a menu: open thread, reply, like, repost.
- In a thread, the menu's **Reply** answers the focused post; after
  replying, the thread reloads to show it. In the timeline, a reply bumps
  the reply count and keeps your place; a new post refreshes the timeline.
- If the author limits who can reply, QSky says so instead of opening
  the compose screen.

To check on the Q10: post, then reply to it from its thread and confirm the
reply appears under it; like and repost a post, then undo both; post text
with an emoji, an `@mention`, a link and a `#tag` and check all three are
clickable in the official app; check **Alt+Enter** sends (if the BB10
runtime eats it, use the Post button and tell me). Grapheme counting uses
Android 4.2's `BreakIterator`, which may count newer emoji sequences (like
👨‍👩‍👧) as more than one, so the counter could be stricter than Bluesky.

**Step 5a: image thumbnails — working on the Q10** (confirmed 2026-11-23).
Posting images is step 5b, below.

- Posts show their pictures as thumbnails: one picture at its own shape
  (kept between a wide strip and 60% of the width tall), two or three side
  by side, four in a 2×2 grid. A video shows its poster frame with a
  **VIDEO** badge; it can't be played.
- Link cards and quoted posts get a small thumbnail beside their text (the
  link's image, or the quoted post's first picture).
- Lists only ever fetch the feed's `thumb` URLs. The full-size picture is
  fetched only in the viewer.
- **I** (or tapping a picture, or the long-press menu) opens the post's
  pictures full screen, or the quoted post's if it has none of its own. In
  the viewer: **Space** / **N** next, **Shift+Space** / **P** previous,
  **A** show or hide the alt text, **Backspace** back. Tapping the right or
  left third of the screen also goes forward or back.
- Menu → **Hide images** turns thumbnails off (posts go back to text
  placeholders like `[2 images]`) and frees the image memory. It's remembered.
- Memory: images are downloaded with the app's one OkHttp client, decoded
  straight to the size they're shown at in RGB_565 (2 bytes a pixel), and
  kept in an LRU cache of at most 12 MB (an eighth of the heap if that's
  smaller), which is emptied when Android says memory is low. There's no
  disk cache yet, so images download again after the app restarts. Rows
  scrolled past stop loading; the newest rows load first.

To check on the Q10: scroll the timeline quickly up and down for a while
and watch for blank thumbnails that never fill in, a picture on the wrong
post, stutter, or a crash; open a thread with pictures; press **I** on a
post with 4 pictures and step through them with alt text; open a quote of a
post with a picture; try **Hide images**, then **Show images**. If the app
gets slow or closes after long scrolling, tell me (memory).

**Step 5b: posting pictures — built, not yet tried on the Q10.**

- **Photo post** (**P** in the timeline or a thread, or the menu) opens the
  camera straight away. Take the picture, and the compose screen opens with it
  attached and the cursor in the text field. Type a caption (or don't) and
  press **Alt+Enter**. Cancelling the camera goes back to where you were.
- In the compose screen, **Camera** and **Photo** in the action bar add up to
  four pictures, to a new post or a reply. A post with pictures doesn't need
  any text.
- Tap a thumbnail to add **alt text** (an **ALT** badge shows it has some) or
  to remove the picture.
- Before uploading, each picture is resized to at most 1600 px on the long
  side, turned upright from its EXIF orientation, and saved as a JPEG under
  Bluesky's 1 MB limit (quality is lowered, then the size, until it fits).
  Re-encoding removes all EXIF data, **including GPS location**. Animated GIFs
  become still pictures.
- Pictures upload one by one with `com.atproto.repo.uploadBlob` (the button
  shows "Uploading 1 of 2…"), then the post is created with an
  `app.bsky.embed.images` embed carrying the alt text and aspect ratio.
- Camera photos are saved to `Pictures/QSky/` and added to the gallery, so you
  keep them. The resized copies go in the app's private cache and are deleted
  when the compose screen closes.
- The app now asks for storage access (`WRITE_EXTERNAL_STORAGE`) to save
  camera photos and read picked ones.

To check on the Q10: press **P**, take a photo, add a caption and post it;
check it shows the right way up and the right shape in the official app. Post
four pictures from **Photo** with alt text on one, and check the alt text in
the official app. Reply with a picture. Press **P** and cancel the camera.
Rotate the phone while in the camera, then take the photo, and check it's
still attached (Android may close QSky while the camera is open). If the
camera returns nothing or only a tiny picture, tell me what QSky's message
says: BB10's camera may not save where QSky asks it to, and there's a
fallback for that.

**Step 6: profiles, follows, mentions and links — built, not yet tried on
the Q10.**

- **U** on a post (in the timeline, a thread or a profile), or **Profile of
  @handle** in the long-press menu, opens the author's profile. **Y**, or
  **Your profile** in the timeline menu, opens your own.
- The top of the profile shows the banner, avatar (the CDN's small
  thumbnail), name, handle, bio, follower / following / post counts and when
  the account joined, plus how you relate to it: "Follows you", "You follow",
  "You follow each other", "This is you", muted, or a block. It scrolls away
  with the posts, so it doesn't take up the square screen. Tap the avatar or
  banner (or press **I** with the header on screen) to see them full size.
  The banner is decoded at screen width (about 340 KB in the image cache) and
  hidden, like all pictures, by **Hide images**.
- Below it are the account's posts (`getAuthorFeed`, with the pinned post
  first, marked "Pinned"), 30 at a time, loading more as you scroll (up to
  600). **V** (or tapping the "Showing:" line) switches between **Posts**,
  **Posts and replies** and **Media**.
- **Follow / unfollow:** **F**, the **Follow** / **Following** button, or the
  menu. It writes or deletes an `app.bsky.graph.follow` record, shows at once,
  and is rolled back if the server says no. Unfollowing with the button asks
  first; **F** doesn't, but says how to undo it.
- **Followers and following:** **W** / **G**, or tap the counts. The list
  shows each account's avatar, name, handle, relation and two lines of bio,
  50 at a time (up to 1000). **Enter** opens a profile, **F** follows or
  unfollows the selected account, long-press gives both.
- **Mentions and links** in post text (from the post's rich-text facets, with
  UTF-8 byte offsets converted to Java's UTF-16) are blue and tappable: a
  mention opens the profile, a link the browser. **O** lists a post's
  mentions and links, its link card and the quoted post's author, so it all
  works without touch (also in the long-press menu). In a bio, `@handles` and
  `https://` links are found by pattern (bios carry no facets); **O** with the
  header on screen lists them. Tags are coloured but don't open anything yet.
- If either side blocks the other, the profile still shows, with a note
  instead of posts. A deleted, deactivated or suspended account says so.

Profile keys: **F** follow / unfollow, **V** posts / replies / media, **W**
followers, **G** following, **Enter** open thread, **O** mentions and links,
**U** the current post's author (for reposts; on the profile's own posts it
jumps back to the top), **R** refresh, **M** load more, **Backspace** back,
plus **C**, **P**, **E**, **I**, **L**, **S**, **Y** and **T** / **B** /
**Space** / **Shift+Space** / **J** / **K** as in the timeline. **O** works in
the timeline and threads too.

To check on the Q10: press **U** on a post and check the profile, banner and
avatar; press **V** three times and check each view; follow and unfollow
someone with **F** and with the button, and check in the official app; press
**W** and **G** and scroll the lists; tap an `@mention` and a link in a post,
and check a tap elsewhere on the post still opens the thread and a long-press
still gives the menu; press **O** on a post with a link card; press **Y**.
If the browser doesn't open from a link, tell me.

### Current status (2026-11-14)

- **The `tlstest` APK installs and runs on the Q10, and the planned TLS
  approach works.** Conscrypt + bundled roots passed 5/5 hosts. Full report:
  [`docs/tls-report-q10-2026-11-14.txt`](docs/tls-report-q10-2026-11-14.txt).
- The Q10 has no email or SMS set up, so the app saves the report to the
  shared Downloads folder (**W**) for copying off over USB/SMB.

#### TLS results on the Q10 (2026-11-14)

Device: RIM Q10, Android 4.2.2 (API 17), Dalvik 1.6.0, clock correct. Stock
TLS supports TLS 1.2 but enables only SSLv3 and TLSv1, with no GCM ciphers.
Conscrypt's native library loaded fine.

| Host | Conscrypt + bundled roots | Stock TLS 1.2 + bundled roots | Stock defaults |
|---|---|---|---|
| AppView `public.api.bsky.app` | PASS (ECDHE AES-256-GCM) | PASS (ECDHE AES-256-CBC) | FAIL: untrusted root |
| Entryway `bsky.social` | PASS (ECDHE AES-128-GCM) | FAIL: handshake closed | FAIL: protocol version |
| PLC `plc.directory` | PASS (ECDHE AES-128-GCM) | FAIL: handshake closed | FAIL: protocol version |
| PDS `puffball.us-east.host.bsky.network` | PASS (ECDHE ChaCha20-Poly1305) | PASS (ECDHE AES-256-CBC) | FAIL: protocol version |
| CDN `cdn.bsky.app` | PASS (ECDHE AES-256-GCM) | PASS (ECDHE AES-256-CBC) | FAIL: internal error |

Takeaways:

- Conscrypt 2.5.2 + bundled roots is the way forward. Requests took about
  200 ms each (the first, about 600 ms, includes Conscrypt setup).
- `plc.directory` also needs Conscrypt, not just `bsky.social`.
- Stock defaults fail everywhere, because TLS 1.2 is off and the roots are
  stale. This confirms that every client, including image loading, must use
  the configured OkHttp client.

#### Solved: "Unable to install this app"

The first build (CI run 43668780482) was rejected by BB10 before it ran.
`apksigner verify` and `aapt2 dump badging` showed a valid APK for Android 4.2
with three oddities. Fixing all three at once made it install, so it's not yet
known which one BB10 objected to:

- **No launcher icon** (`icon=''`). Now in `res/drawable-*/ic_launcher.png`.
- **Files in `META-INF/` not covered by the v1 signature:**
  `version-control-info.textproto` (now off via `vcsInfo { include false }`)
  and `com/android/build/gradle/app-metadata.properties` (AGP always adds it;
  `scripts/build-apk.sh` deletes it and re-signs).
- **Shortened resource paths** (`res/v9.xml` instead of
  `res/layout/activity_main.xml`). Now off via
  `android.enableResourceOptimizations=false` in `gradle.properties`.

Things that were fine and are unchanged: v1 + v2 signing (no v3/v4), native
libs for `armeabi-v7a` and `x86` (compressed, `extractNativeLibs=true`),
`minSdk`/`targetSdk` 17, debug-style self-signed key.

Keep these in mind for the real app: give it an icon, and build it through the
same strip-and-re-sign script.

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
email, for example), **W** saves it to the shared Downloads folder as
`qsky-tls-report-<date>-<time>.txt`. Over USB/SMB that's the `downloads`
folder in the `media` share.

### Getting the APKs

Every push to `main` builds both APKs with GitHub Actions:

1. Open the repo's **Actions** tab, then the latest **Build APK** run.
2. Download the **qsky-apk** artifact (a zip containing `qsky.apk`, the app)
   or **qsky-tlstest-apk** (`qsky-tlstest.apk`, the TLS test).

To build locally with the Android SDK installed:

```sh
scripts/build-apk.sh            # both
scripts/build-apk.sh app        # dist/qsky.apk
scripts/build-apk.sh tlstest    # dist/qsky-tlstest.apk
```

The script is what CI runs. It builds with Gradle, deletes AGP's unsigned
`META-INF/com/android/build/gradle/app-metadata.properties`, re-signs
(v1 + v2), and prints `apksigner verify`, `aapt2 dump badging` and `unzip -l`.
It uses `$ANDROID_HOME`, defaulting to `~/Android/Sdk`, and needs `python3`.
Don't install the raw `./gradlew` output on the Q10; it still has the
unsigned file.

Both APKs are signed with a test key committed at
`signing/qsky-test.keystore` (password `android`), so every build has the same
signature and can install over the previous one.

### Installing on the Q10

1. Copy the APK to the Q10 (USB, email attachment, or browser download). For
   USB from Linux, see [Copying files to the Q10 over USB](#copying-files-to-the-q10-over-usb).
2. Open it from the File Manager to install.
3. Make sure the phone's date and time are correct.
4. Open **QSky TLS Test** and press **R**. Then press **W** to save the report
   to Downloads (or **S** to send it, if the phone has email set up).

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
app/                          QSky app (module, package app.qsky)
  src/main/java/app/qsky/atproto/  XRPC client, session, login/refresh, feed and thread parsing
  src/main/java/app/qsky/ui/       Login, timeline and thread screens
  src/main/java/app/qsky/util/     Background thread, time formatting, image loading and resizing
net/                          Shared networking (library module, app.qsky.net)
  src/main/java/app/qsky/net/      OkHttp + Conscrypt client, TLS 1.2, trust roots
  src/main/assets/certs/           Bundled root certificates (PEM)
tlstest/                      TLS test app (module)
  src/main/java/app/qsky/tlstest/  Test screen and checks
signing/qsky-test.keystore    Committed test signing key
scripts/build-apk.sh          Builds, strips, re-signs and inspects the APKs
.github/workflows/build.yml   Builds both APKs on every push to main
```

## References

- Bluesky developer docs: https://docs.bsky.app
- AT Protocol specs: https://atproto.com/specs
- BB10 Android runtime announcement:
  https://devblog.blackberry.com/2013/11/the-blackberry-runtime-for-android-apps-just-got-a-whole-lot-sweeter
- Conscrypt: https://github.com/google/conscrypt

# Harbour

Harbour is a lightweight Android client for Discord, built to use as little battery as possible. You sign in on discord.com itself, so Harbour never sees your password or token. The release app is about 60 KB, with no third-party libraries, no analytics and no tracking.

Harbour is an independent project and is not affiliated with Discord Inc.

## Features

| Area | What Harbour does |
| --- | --- |
| **Battery** | Discord is frozen as soon as you leave the app, unless a call is running. You can also choose a delay of 1 or 5 minutes. Discord's background analytics and crash-report uploads never leave the phone. Optional reduced image loading. Dark interface throughout. |
| **Voice** | Calls keep running with the screen off. An **End call** button sits in the top bar and in the notification. Volume keys control call volume. |
| **Video** | Camera video, with your approval each time. Other people's cameras and Go Live streams play inline and can go fullscreen. |
| **Chat** | Attach files from your phone. Save Discord attachments to *Downloads/Harbour*. Web links open in your browser, and `discord.gg` invites open in Harbour. The keyboard never covers the message box. |
| **Layout** | Discord's full desktop layout, fitted to the phone screen. One tap switches between fitted and actual size. A right-click tool opens Discord's context menus for moderation. |
| **Reliability** | An offline banner appears when you lose connection, and Discord reloads by itself when the network returns. Harbour recovers by itself if Discord stops unexpectedly. Rotating, switching dark mode, changing font size or folding the phone doesn't reload Discord or drop a call. |
| **Privacy** | Harbour doesn't read or change pages, cookies or messages, and keeps no logs. It only opens discord.com over HTTPS. Sign-in data is excluded from cloud backup and device transfer. |

### Limitations

- **No screen sharing** on Android. Camera video and watching other people's streams work.
- **No Discord notifications.** Use Discord's official app or desktop client if you need them.
- **The camera turns off when Harbour is in the background.** This is deliberate, to save battery. Voice continues.
- Discord doesn't officially support mobile browsers, so some steps, such as certain verification checks, may fail.

## Using Harbour

1. Open Harbour and tap **Sign in to Discord**. After that, Harbour opens straight into Discord. You can turn this off in **Settings → Open Discord on launch**.
2. **Top bar**, from left to right:
   - a status label: *Discord*, *Voice active*, *Camera on* or *Offline*
   - **Fit / Actual size**
   - the **Right-click tool**
   - a red **End call** button, shown during calls
   - **More**: Reload, Open Discord link, Connection status, Settings, Battery tips and Close Discord
3. **Calls:** join voice in Discord. Harbour asks before giving Discord the microphone or camera, then Android asks for its own permission. When you're done, use **End call** in the top bar or in the notification.
4. **Back** moves back within Discord. At the start of the history, Back sends Harbour to the background without closing it.

### Moderation

Tap the **Right-click tool**, then tap a member or message once. Discord shows its own menu, and decides which actions your role allows.

| Action | Discord permission |
| --- | --- |
| Server mute or unmute | Mute Members |
| Server deafen or undeafen | Deafen Members |
| Disconnect from voice | Move Members |
| Apply or remove a timeout | Time Out Members |
| Delete another member's message | Manage Messages |

### Battery tips

- Keep **Pause in background** on *Immediately*, the default.
- End calls with **End call**, so the microphone service stops.
- In Discord's settings, turn on reduced motion. Turn off automatic GIF playback and animated emoji.
- Camera video uses far more power than voice. Turn it off when you don't need it.

## Building

You need JDK 17 or later, and the Android SDK with Platform 36 and Build Tools 36.0.0. Harbour supports Android 8.0 and later.

```bash
bash build.sh
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

### Signed release

Create `keystore.properties` in the project root:

```properties
storeFile=/absolute/path/to/harbour.jks
storePassword=…
keyAlias=harbour
keyPassword=…
```

This file is ignored by git, so it can't be committed by accident.

Then run `gradle :app:assembleRelease`. The release build is minified and resource-shrunk. Without `keystore.properties`, the release APK is unsigned.

Keep your key safe. Android only installs updates signed with the same key.

The package id is `dev.harbour.app`, so it installs alongside the earlier 0.x test builds. You'll need to sign in again once.

### Checks

```bash
bash check.sh             # source guard + unit tests
bash check.sh --screens   # + simulated screen tests
```

The checks cover:

- URL and origin rules
- link, invite, telemetry and download handling
- permission handling
- background pausing
- keyboard layout and fitting
- consent dialogs
- ending calls
- start-up behaviour

The source guard fails the build if the code starts:

- reading or changing page content, cookies or headers
- logging
- holding wake locks
- opening other apps anywhere except `Outside.kt`

Before each release, test on a real phone: sign-in, a voice call, camera, watching a stream, and attaching a file.

## Project layout

```
app/src/main/kotlin/dev/harbour/client/
  MainActivity.kt   screens, session lifecycle, background pausing, uploads, downloads, fullscreen
  SiteClient.kt     navigation rules, telemetry blocking, links, crash recovery
  CaptureGate.kt    microphone and camera consent
  VoiceService.kt   call service and End call notification
  WebPolicy.kt      URL and state rules shared with the tests
  Outside.kt        the only place a link is handed to another app (the browser)
  NetworkWatch.kt   offline banner and automatic reload
  Prefs.kt, Ui.kt   settings and the design system
  PageFrame.kt, PageScale.kt, SiteView.kt   desktop fitting and the right-click tool
```

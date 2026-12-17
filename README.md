# Harbour Test 0.4

Harbour Test opens Discord's own site in an Android WebView. Its Android activity, WebView controls, microphone service, permission handling and tests are written in Kotlin. The web client inside the page is supplied by Discord. This experimental project has no bot, account token field or separate Discord installation requirement.

## Try this build

Install `Harbour-0.4-test.apk` and open **Harbour Test**, identified by the blue waveform. The package name is `dev.harbour.client.preview`. It can coexist with the mint-coloured 0.3 build. The previous test signing key was unavailable for this build, so they have separate storage. Sign in again in the new app. Keep 0.3 installed while testing. Avoid joining the same voice call from both copies.

1. Leave **Request desktop site** and **Fit desktop chat to the screen** enabled. Keep **Reduce image loading** off during sign-in. Choose **Open discord.com**.
2. Open a text channel with known messages before joining voice. The fitted view gives Discord space for the sidebars and the conversation. Use **1:1** to return to normal width, and **Fit** to show the desktop again. These controls resize the existing page without requesting a reload. Rotate to landscape for larger text.
3. Tap the message box and type a few characters without sending. Check that the draft and messages stay visible with the keyboard open. Delete the draft after checking.
4. If the pane is blank, use **Menu → Chat status → Reset**, switch to a different channel with messages and reopen **Chat status**. The short status lines are enough for troubleshooting. Never share credentials, tokens or private messages. A request with no reported error does not prove that messages arrived. WebView may omit network events, and Discord may serve a channel from its own cache.
5. Outside a media session, **Menu → Retry page** requests a fresh copy for that load without clearing account data. Save drafts before reloading. **Menu → Open channel or message link** accepts a Discord server link including an optional message ID. Full reloads and direct links are blocked during capture sessions. Use Discord's own channel list to navigate during a call.

## Voice and camera

Join a voice room in the page. Harbour asks for microphone access when discord.com requests it. Allow the optional notification if you want a quick way to end the session. Voice-only requests do not require camera access.

Select Discord's video camera control in the call. When prompted, review Harbour's request and Android's permission dialog. Only a visible, trusted page on discord.com can obtain a new camera grant. A combined request needs both microphone and camera permissions. Denying a camera-only request leaves an existing voice session running. Camera capture depends on WebView, device settings and Discord. There is no background camera service or screen-sharing support.

The labels **Voice**, **Camera** and **Mic + cam** describe access granted to the page. They do not confirm that a call is connected, a stream is live, or another person can hear or see you. Use Discord's own video control to stop video before leaving the app. Use **End → Close session** after finishing a call to destroy the page, release access and stop the voice service. The **End session** notification action does this immediately. Unsent work may be lost.

Disconnecting inside Discord alone may leave the microphone foreground service running. Harbour cannot reliably detect call membership from a WebView permission grant. Idle pages pause while hidden unless a voice session or permission request is active. The voice service does not restart itself after Android kills it. This build has no battery monitoring or comparisons. Battery use has not been measured.

## Moderation

Use the member or message menu on Discord. In desktop layout choose **Mod → Right-click**, then tap a member or message once. A drag or Cancel disarms the tool. Harbour requests a secondary click. Discord decides whether to show a context menu, whether the role can act, and how an action is applied.

| Action | Discord permission |
| --- | --- |
| Server mute or unmute | Mute Members |
| Server deafen or undeafen | Deafen Members |
| Disconnect from voice | Move Members |
| Apply or remove a timeout | Time Out Members |
| Delete another member's message | Manage Messages |

Confirm the target and server first. Deleting a message is permanent.

## Privacy and limitations

The host app does not inject JavaScript, add a JavaScript bridge, collect page content, inspect authentication headers or copy cookies. The local chat report classifies selected request paths in memory and keeps only a counter, a failure code and a script error flag. It sends no diagnostics. Discord manages site storage, authentication, server connections and content. Logging out in Discord is the way to end sign-in.

Top-level navigation is limited to HTTPS on discord.com. External apps, pop-ups and downloads are disabled. Some verification flows can fail. Discord does not officially support mobile browsers. No live Discord sign-in, video transmission, message rendering or power measurements were verified on a physical phone during preparation.

## Build on Ubuntu x86-64

Extract the archive and open a terminal inside `Harbour-Kotlin`.

```bash
bash build.sh --java27
```

The first build requires internet access, Bash, curl, tar, gzip, unzip, awk and sha256sum. The script checks downloaded archives and uses a private cache under `~/.cache/harbour-client` or the equivalent location in XDG_CACHE_HOME. Review the [Google SDK licence](https://developer.android.com/studio/terms) if prompted. The setup leaves system Java settings alone. If you already have a suitable JDK and Android SDK, use `bash build.sh`.

Gradle 9.9.4 runs on Temurin JDK 27. Android Gradle plugin 9.5.3 provides built-in Kotlin with JVM target 17. The project uses SDK Platform 36, Build Tools 36.0.0 and Android 8 or later. Gradle configuration uses Kotlin DSL. The test APK is signed with the local debug key and written to `app/build/outputs/apk/debug/app-debug.apk`. Keep your local signing key for updates. A different signing key cannot update an installed build of the same package in place.

The build runs the source checks and Kotlin unit tests. To repeat them offline after the first successful build, run `bash check.sh`.

To include six simulated Android screen tests, use `bash check.sh --screens`. This fetches Robolectric and a simulated Android 15 runtime on first use. The tests cover screen sizing when the keyboard opens, fit controls, permission prompts, ending sessions and keeping voice when camera permission is denied. The simulated WebView cannot render live Discord content or start a real call.

## References

- [Discord system requirements](https://support.discord.com/hc/en-us/articles/213491697-What-are-the-OS-system-requirements-for-Discord)
- [Android WebView insets](https://developer.android.com/develop/ui/views/layout/webapps/understand-window-insets)
- [WebView permission requests](https://developer.android.com/reference/android/webkit/PermissionRequest)
- [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types)
- [Built-in Kotlin support](https://developer.android.com/build/migrate-to-built-in-kotlin)

# Ping

Ping is a people-first inbox for messages and calls. Android is the first client; the desktop and Pixel design study is in [`mockups/ping.html`](mockups/ping.html).

[Download the latest Android release](https://github.com/everyonesoftware/ping/releases/latest) · The release page has the current APK and SHA-256 checksum.

## Relay artwork

The [original Relay artwork](android/app/src/main/assets/branding) is checked in and bundled as vector SVGs: a 94 px rounded square, 36 px circle, 24 px compact mark, and 24 px lavender variant. Android uses a separate adaptive icon: a white Relay mark on solid purple for launcher masks, plus a monochrome layer that lets supported launchers choose their own theme colors. The lavender SVG is a design export, not a fixed Android theme color.

## Android foundation


**Gmail pilot:** On the signed Android build, open **Settings → Connect Gmail** and approve Google's read-only request with an enrolled test account. Ping shows one row per email, grouped by date. Tap a row to read that message and see its details; Back returns to your place in the inbox. Ping loads a bounded set of recent messages directly from Gmail, and loads a message's plain text only when you open it. Email with no plain-text version shows Gmail's short preview instead. Ping does not render HTML, load attachments or images, send messages, or change the mailbox. Ping remembers only the connected account address in private device storage so it can reopen the inbox; Ping does not save OAuth tokens, mail previews, or message text to disk. If Google requires approval again, tap **Try again**. **Disconnect Gmail** forgets the account, clears the previews, and asks Google to revoke access; you can also manage the approval in your Google Account after closing Ping.

The Gmail API must be enabled in the pilot project, the account enrolled as an OAuth test user, and the Android OAuth client registered for the exact package and signing certificate of the installed APK. Local debug builds use a different package and certificate. No OAuth client secret or Ping server is used. Live consent, reading, and revocation must be checked on an enrolled Pixel; synthetic instrumentation does not establish access to a live mailbox.

SMS, phone call-log access, personal WhatsApp history, and desktop sync are not implemented.

With JDK 21 and Android SDK 36/build-tools 36.0.0:

```sh
bash android/gradlew -p android :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

GitHub Actions uses the shared native release workflow. Pull requests validate and build a debug APK without access to signing credentials. On `main`, the workflow compares Android inputs against the last verified release and publishes only if Android needs a new build. The signed APK uses `com.everyonesoftware.ping`, version `0.1.N`, and build code `N`, where `N` counts every commit reachable from the exact build SHA, including merged branches. It installs separately from the earlier `com.everyonesoftware.ping.debug` test APK.

### Android updates

Settings shows the installed version without requiring a Gmail connection. Signed releases check Ping's public release feed and use Android Common's `updates-ui` from public Maven. The `.debug` build shows the version only and cannot request APK installation.

Download and installation are separate actions. If Android asks you to allow installs from Ping, return to Ping afterward and tap **Install update** explicitly. An in-place update requires the same signing identity as the installed app. To build and lint the unsigned release locally without production signing credentials:

```sh
bash android/gradlew -p android :app:lintRelease :app:assembleRelease
```

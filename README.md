# Ping

Ping is a people-first inbox for messages and calls. Android is the first client; the desktop and Pixel design study is in [`mockups/ping.html`](mockups/ping.html).

[Download the latest Android release](https://github.com/everyonesoftware/ping/releases/latest) · The release page has the current APK and SHA-256 checksum.

## Relay artwork

The [original Relay artwork](android/app/src/main/assets/branding) is checked in and bundled as vector SVGs: a 94 px rounded square, 36 px circle, 24 px compact mark, and 24 px lavender variant. Android uses a separate adaptive icon: a white Relay mark on solid purple for launcher masks, plus a monochrome layer that lets supported launchers choose their own theme colors. The lavender SVG is a design export, not a fixed Android theme color.

## Android foundation

Open the sample inbox to explore a conversation that spans email, SMS, calls, and WhatsApp. Search and source filters narrow the inbox results; opening a person still shows their full conversation. The Calls tab shows call history only. No accounts are connected, samples are opt-in and in-memory, and the app does not send, call, or request sensitive permissions.

The next integration milestone is verified email and SMS on a Pixel, including explicit account and recipient routing. Phone call-log access, personal WhatsApp history, and desktop sync are not implemented.

With JDK 21 and Android SDK 36/build-tools 36.0.0:

```sh
bash android/gradlew -p android :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

GitHub Actions uses the shared native release workflow. Pull requests validate and build a debug APK without access to signing credentials. On `main`, the workflow compares Android inputs against the last verified release and publishes only if Android needs a new build. The signed APK uses `com.everyonesoftware.ping` and the version and build code come from the workflow run number. It installs separately from the earlier `com.everyonesoftware.ping.debug` test APK.

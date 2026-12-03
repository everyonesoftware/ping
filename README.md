# Ping

Ping is a people-first inbox for messages and calls. Android is the first client; the desktop and Pixel design study is in [`mockups/ping.html`](mockups/ping.html).

## Android foundation

Open the sample inbox to explore a conversation that spans email, SMS, calls, and WhatsApp. Search and source filters narrow the inbox results; opening a person still shows their full conversation. The Calls tab shows call history only. No accounts are connected, samples are opt-in and in-memory, and the app does not send, call, or request sensitive permissions.

The next integration milestone is verified email and SMS on a Pixel, including explicit account and recipient routing. Phone call-log access, personal WhatsApp history, and desktop sync are not implemented.

With JDK 21 and Android SDK 36/build-tools 36.0.0:

```sh
bash android/gradlew -p android :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

GitHub Actions calls EveryoneSoftware's shared Android build workflow. Its debug APK is retained as a run artifact, not a signed distribution release. Android CI uses the workflow run number for the `0.1.N` validation version and build code.

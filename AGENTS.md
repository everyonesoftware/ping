# Ping

- `android/`: native Kotlin/Compose app. Keep aggregation Android-free and test provider rules independently of UI.
- `mockups/`: standalone design studies, not shipped app screens or provider evidence.
- `scripts/`: consumer entry points for the EveryoneSoftware reusable workflows. Keep the workflow validation-only until signing and releases are explicitly configured.
- Validate with `bash android/gradlew -p android :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest`. Use an explicitly owned emulator serial for instrumentation.
- Keep samples opt-in. Never log message bodies, contact identifiers, OAuth tokens, or phone numbers from real data. Do not merge on display name. Preserve each source/account/message key and never send on an alternate channel without an explicit choice.

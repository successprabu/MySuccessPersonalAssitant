# MySuccess Voice · Phase 1

Android 8.0+ (API 26), Kotlin, Android platform views. The launcher is MySuccess Voice.

## Try it
With a speech recognition service enabled, choose English (India) or Tamil (India). Tap the microphone and grant access while using the app. Wait for Listening, speak a short sentence and pause. Tap to stop early, or tap again during processing to cancel. The device's recognizer determines language support, spelling and whether partial results are available. Mixed-language speech is experimental.

Only the language selection is saved. A new listening session replaces the previous text. Rotation or closing the activity can clear the transcript. The app requests only RECORD_AUDIO. The system speech provider may transmit audio for recognition. No calls, messages, email, wake word or AI actions are enabled.

## Build on Windows
Open this folder in Android Studio with JDK 17 or 21 and Android SDK Platform 35. Allow Gradle to sync. Use Run with an Android device, or run the following in PowerShell from the project folder with JAVA_HOME and ANDROID_HOME configured.

    .\gradlew.bat :app:assembleDebug

Output is app/build/outputs/apk/debug/app-debug.apk. The supplied preview was compiled with Kotlin 2.1.10 and Android SDK build tools 35 directly and signed with a temporary test certificate. Keep a stable signing key for future builds. A differently signed build requires uninstalling the preview first, which resets preferences.

## Phone test checklist
- Deny microphone permission. Verify the app shows the settings shortcut. Allow permission and retry.
- English: say “Today is a good day”. Check the final text, then Clear.
- Tamil: say “இன்று ஒரு நல்ல நாள்”. Check the transcription and reopen to check language preference.
- Stay silent, then try again. Verify that errors allow another attempt.
- Press Home while listening. Verify capture stops and returning does not silently restart it.
- Test with Wi-Fi and mobile data off. Record whether the installed provider supports offline recognition.
- Say “Call Amma”. Verify the app only transcribes the words.

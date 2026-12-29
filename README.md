# MySuccess Voice · Phase 2

Android 8+ • Kotlin • Android SDK 35 • version 0.2

Choose English (India) or Tamil (India), tap the microphone and speak one command. Wait for recognition to finish or tap to stop. During processing tap again to cancel. “Hey Success” is optional after tapping. There is no background wake word. Turn off **Run voice commands** to use the original transcription mode.

| Action | English | Tamil or mixed speech |
| --- | --- | --- |
| Launch an app | Open YouTube / Open WhatsApp | யூடியூப் திற / வாட்ஸ்அப் ஓபன் பண்ணு |
| Camera | Open camera | கேமரா திற |
| Media volume | Increase volume / Volume down | சத்தம் கூட்டு / சத்தம் குறை |
| Flashlight | Turn on flashlight / Torch off | டார்ச் ஆன் / டார்ச் ஆஃப் |
| Alarm | Set alarm for 6:30 AM | காலை 7 மணிக்கு அலாரம் வை |
| Contacts | Open contacts / Find Ravi | தொடர்புகள் திற / ரவி தேடு |
| Phone | Call Amma | அம்மா கால் பண்ணு |

Only final results are matched against local rules. Use AM/PM for 12-hour times. Check the requested alarm in Clock, where behavior depends on the installed app. Media volume changes by one step. WhatsApp Business is a fallback. Search uses the phone's contact filter and shows up to 20 phone numbers. Use the saved spelling or a shorter name if Tamil and English transliterations differ. Select the intended number and confirm in the phone dialer. The app never directly places calls.

## Privacy and permissions

- Microphone for speech. The device recognition service may use online processing. Offline support and mixed-language accuracy depend on the device.
- Camera permission for the flashlight and camera commands. Contacts permission for searching by name. Both are requested on demand. You can decline them and continue using other features.
- Android also grants audio settings and alarm permissions at installation. No call log, SMS or direct calling permission is requested.
- The app stores only language and command-mode preferences. Contact results and speech text are held in memory. This build has no email access or remote AI service.

## Build and test

Open the root in Android Studio using JDK 17 or 21 with SDK 35. Sync and run, or use Windows PowerShell with JAVA_HOME and ANDROID_HOME set.

    .\gradlew.bat :app:assembleDebug

The debug APK is under app/build/outputs/apk/debug/. Local builds use your own signing key and may require uninstalling the preview. Keep signing keys private.

Run the standalone parser checks with Kotlin 2.1 and JDK 17+ from the repository root.

    kotlinc app/src/main/java/com/mysuccessai/voice/Commands.kt tests/CommandChecks.kt -include-runtime -d checks.jar
    java -jar checks.jar

On a phone, try each command above. Verify permission denial, missing apps, multiple contact matches and an ambiguous alarm time. Test “Open YouTube” with commands off, then on. Press Home while listening and verify the app stops listening. Confirm that the dialer waits for a tap. Delete any test alarm afterward.

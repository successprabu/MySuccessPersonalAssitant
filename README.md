# MySuccess Voice · Phase 3

Android 8+ • Kotlin • Android SDK 35 • version 0.3

Install **MySuccess Voice 3** alongside v0.2. It uses a separate app ID and has its own permissions. The earlier app is unchanged.

## Spoken assistant

Tap the mode selector above the language buttons. The app starts in Phone commands. Choose English or Tamil, enable Speak, then tap the mic for each turn. Tap again to interrupt an answer. If text appears without speech, check your phone’s text-to-speech language and voice data.

- **Phone commands** works without an AI account. Try “What time is it?”, “Battery level”, “இன்று என்ன தேதி”, “Could you open WhatsApp?” or “Wake me up at 7 AM”. Time, date, battery and greetings have spoken responses. Phone commands use local rules.
- **Laptop** uses Ollama via USB. The default is gemma3:4b. See the setup below.
- **Ollama Cloud** uses the [hosted chat API](https://docs.ollama.com/api/authentication). Enter your own [Ollama key](https://ollama.com/settings/keys) only in the app. Use an available model, initially gemma4:31b. Limits and charges depend on your account. Starting this mode sends questions to Ollama Cloud. No automatic cloud fallback.

In either chat mode, select **Start new session**. Ask “Explain microservices in simple terms”, then tap the mic and ask “Give me an example from loan management”. Try “செயற்கை நுண்ணறிவு என்றால் என்ன?” in Tamil. Chat answers are displayed and optionally read aloud. They cannot run phone commands. Switch to Phone commands to control the phone.

The app sends the recognized text and up to four prior exchanges to the selected AI endpoint. The cloud key and chat history stay in app memory only. Clear conversation discards local context. Changing language or starting another session also clears it. Switch to Phone commands to forget the cloud key. This does not erase anything already sent to a provider. Speech recognition and synthesis may use online services independently of chat mode. Avoid sensitive details.

## Windows laptop with Ollama

1. Start Ollama, run `ollama list` and confirm the model is installed. If necessary run `ollama pull gemma3:4b`.
2. Connect your phone by USB to your own computer with Android Platform Tools installed. Enable USB debugging and accept only your own computer.
3. In PowerShell from this repository run `.\tools\Connect-Ollama.ps1`, or run `adb -d reverse tcp:11434 tcp:11434` directly. No LAN listener or firewall change is needed.
4. Select Laptop and enter the installed model name. Use a local model for local inference. The app contacts 127.0.0.1 on the phone, forwarded to the laptop. Use only a trusted device because other phone apps may reach the forwarded service.
5. When done, run `.\tools\Connect-Ollama.ps1 -Disconnect` or `adb -d reverse --remove tcp:11434` and disable debugging. Reconnect after unplugging.

## Phone controls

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
- The app saves only language, command-mode and speech-output preferences. Contact results and speech text are held in memory. This build has no email access or remote AI service.

## Build and test

Open the root in Android Studio using JDK 17 or 21 with SDK 35. Sync and run, or use Windows PowerShell with JAVA_HOME and ANDROID_HOME set.

    .\gradlew.bat :app:assembleDebug

The debug APK is under app/build/outputs/apk/debug/. Local builds use your own signing key and may require uninstalling the preview. Keep signing keys private.

Run the standalone parser checks with Kotlin 2.1 and JDK 17+ from the repository root.

    kotlinc app/src/main/java/com/mysuccessai/voice/Commands.kt tests/CommandChecks.kt -include-runtime -d checks.jar
    java -jar checks.jar

For conversation tests use Kotlin 2.1 with the JVM org.json:json:20240303 jar on the classpath. Stop any local Ollama server on the test machine before running the mock HTTP checks. Example for Linux or macOS with the jar in the current directory:

    kotlinc app/src/main/java/com/mysuccessai/voice/{Commands,Conversation}.kt tests/ChatChecks.kt -cp json-20240303.jar -include-runtime -d chat-tests.jar
    java -cp chat-tests.jar:json-20240303.jar com.mysuccessai.voice.ChatChecksKt

On a phone, try each command above. Verify permission denial, missing apps, multiple contact matches and an ambiguous alarm time. Test “Open YouTube” with commands off, then on. Press Home while listening and verify the app stops listening. Confirm that the dialer waits for a tap. Delete any test alarm afterward.

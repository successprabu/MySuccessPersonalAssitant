# MySuccess PA · Phase 5

Android 8+ • Kotlin • Android SDK 35 • version 0.5

Install **MySuccess PA** over the signed Phase 4 preview. This build uses the same preview app ID. Phase 2 remains separate.

## WhatsApp and SMS previews

1. Open **Messages → Enable**. This is a separate opt-in even if Calls already has access. If prompted, grant MySuccess PA notification access in Android Settings and return. The Calls and Messages features share one Android listener. Revoking system access stops both.
2. Ask someone to send a new WhatsApp or SMS message with the conversation closed. The source app must show the message preview in a notification. Try “Urgent meeting at 10:30” to test the priority flag.
3. In Messages, open **All previews**, **WhatsApp**, **SMS** or **Important**. The dot means not yet reviewed in MySuccess PA. The star is a keyword match in English or Tamil. This is a hint, not a guarantee of urgency.
4. Select an item. **Read aloud** uses an installed offline English or Tamil voice. **Announce new messages** is off by default and speaks only the app name and arrival, including when locked. Android ring settings and offline voice availability affect playback.
5. Type or dictate a draft. Dictation uses the phone's speech recognition provider, which may process audio online. For supported notifications, use **Review reply**, check the conversation and full text, then tap **Send**. Check delivery in the original app. If the notification changes, reopen the preview. If no compatible quick reply is available, copy your draft and open the conversation yourself.
6. For AI suggestions, select Laptop or Ollama Cloud on the home screen and start a session. Return to Messages and choose **AI reply or English translation**. Review the text and destination before continuing. Suggest reply and Translate use the selected incoming preview. Polish uses your own draft. The request does not include chat history, separately stored contact details or other previews. A cloud request shares the displayed text with Ollama. Avoid sending confidential material. AI output never triggers a phone command or automatic reply.

| Phone commands mode | Tamil |
| --- | --- |
| Read WhatsApp messages | வாட்ஸ்அப் செய்திகள் |
| Read SMS | குறுஞ்செய்திகள் |
| Important messages | முக்கிய செய்திகள் |
| Message summary | செய்தி சுருக்கம் |

The first three commands open lists so you choose what to hear. The summary counts new previews, not the full unread count in another app. No USB connection is needed for these lists or manual replies.

**Limits and privacy.** The listener keeps up to 80 active notification previews in memory, one per notification key. There is no history import. Dismissing the source notification, clearing previews, disabling the feature or restarting the process removes corresponding entries. Grouped summaries, notifications without visible text and alerts matching common code or password patterns may be omitted. Pattern matching can miss secrets or hide harmless messages. Use **Messages → Disable & clear previews** to stop preview collection while retaining Calls.

## Call management

1. Open **Calls → Phone notification access**. Read the disclosure and choose MySuccess PA in Android settings if you want tracking. Android grants broad notification visibility. Call tracking filters by the default Phone package. Message previews are optional. To stop access, use the same Settings page.
2. Return to Calls and check for **Connected**. Use **Announce callers** to opt in to hearing names aloud, including while locked. Select English or Tamil on the main screen. Install an offline voice for that language and use normal ringer mode with Do Not Disturb off.
3. Test with a second phone. Let one call ring out. Open **Missed calls**, choose its entry and verify the recipient in Phone or Messages. For a saved name the app can search Contacts. For a hidden or unavailable number, enter the recipient manually. The app never sends SMS or places a callback automatically.
4. For voice controls select **Phone commands**, keep Commands enabled, unlock the phone and tap the mic. No laptop or AI account is needed for call management.

| Say | Expected behavior |
| --- | --- |
| Call summary / இன்றைய அழைப்புகள் | Read today's incoming and missed notification counts |
| Missed calls / தவறிய அழைப்புகள் | Review observed missed alerts |
| Call back / திரும்ப அழை | Show options for the most recent missed alert |
| Remind me to call back in 15 minutes | Confirm a Clock countdown for the latest missed caller, or a generic callback if none was observed |
| Busy reply | Choose a message draft and review the recipient |
| Add contact | Open the system contact editor |
| Answer call / Decline call | Immediately request the matching button on the ringing Phone notification, only while the assistant is in the foreground |

Phone notifications vary across Android dialers. Full-screen calls can block microphone use. If the Phone app hides the caller or buttons, use its own controls. Caller identity comes from notification text and may be incomplete. The alert counts can overlap for one missed call. Grouped, suppressed or repeated alerts can change counts. There is no historical import, call recording or answered/outgoing call log. Confirm the countdown in Clock. Clock may display the reminder label on the lock screen.

The app keeps up to 200 alerts (displayed name or number, time, type) in private app storage. Only today's alerts appear. Older entries are removed on the next recorded alert or via **Calls → Clear local history**. Call data is excluded from AI requests. Switching to a chat mode sends what you dictate to that selected service.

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
- The app saves preferences and local call alerts. Message previews are held in memory. Contact search results and speech transcripts stay in memory. Cloud chat is optional.

## Build and test

Open the root in Android Studio using JDK 17 or 21 with SDK 35. Sync and run, or use Windows PowerShell with JAVA_HOME and ANDROID_HOME set.

    .\gradlew.bat :app:assembleDebug

The debug APK is under app/build/outputs/apk/debug/. Local builds use your own signing key and may require uninstalling the preview. Keep signing keys private.

Run the standalone parser checks with Kotlin 2.1 and JDK 17+ from the repository root.

    kotlinc app/src/main/java/com/mysuccessai/voice/Commands.kt tests/CommandChecks.kt -include-runtime -d checks.jar
    java -jar checks.jar

Run the call checks with the following commands.

    kotlinc app/src/main/java/com/mysuccessai/voice/CallRules.kt tests/CallChecks.kt -include-runtime -d calls.jar
    java -jar calls.jar

For conversation tests use Kotlin 2.1 with the JVM org.json:json:20240303 jar on the classpath. Stop any local Ollama server on the test machine before running the mock HTTP checks. Example for Linux or macOS with the jar in the current directory:

    kotlinc app/src/main/java/com/mysuccessai/voice/{Commands,Conversation}.kt tests/ChatChecks.kt -cp json-20240303.jar -include-runtime -d chat-tests.jar
    java -cp chat-tests.jar:json-20240303.jar com.mysuccessai.voice.ChatChecksKt

Run the messaging tests with the same JSON jar.

    kotlinc app/src/main/java/com/mysuccessai/voice/MessageRules.kt tests/MessageChecks.kt -cp json-20240303.jar -include-runtime -d messages.jar
    java -cp messages.jar:json-20240303.jar com.mysuccessai.voice.MessageChecksKt

On a phone, try each command above. Verify permission denial, missing apps, multiple contact matches and an ambiguous alarm time. Test “Open YouTube” with commands off, then on. Press Home while listening and verify the app stops listening. Confirm that the dialer waits for a tap. Delete any test alarm afterward.

# MySuccess PA

Read this first. Open only the relevant files below. Search README.md by heading for setup, examples and test commands. Check git status and actual code before editing. Keep this file short and update it when capabilities, boundaries or build steps change.

## Purpose and current state

Android voice assistant for daily personal use. Help the owner manage calls, messages, email, schedules and phone controls with fewer touches. Validate on one phone before product launch. Version 4.2 preview covers phases 1–31. Preview ID is `com.mysuccessai.voice.preview`. Preserve upgrade compatibility and user data.

## Where to work

Kotlin files under `app/src/main/java/com/mysuccessai/voice/` (extensions omitted). Native Android views. Check `app/src/main/AndroidManifest.xml` for services and permissions.

| Task | Start here |
| --- | --- |
| UI, typed input, speech results and spoken feedback | MainActivity, VoiceStage, HomeProfile |
| “Hey Success”, listening sessions and follow-ups | WakeService, WakeRules, HandsFree, SessionPolicy |
| Command routing and optional AI interpretation | Commands, AssistantRules, AssistantActions, IntentPlanner, Conversation |
| Reviewed workflows and screen discovery | Workflows, WorkflowRules, ScreenControl, WakeRules, WakeService |
| Settings, app launch, media and accessible screen actions | DeviceRules, DeviceControls, PhoneActions, LocalControl, VoiceNavigation, ScreenControl |
| Contact matching, aliases, calls and missed alerts | ContactMatch, DirectCalls, Calls, CallListener, CallRules |
| WhatsApp/SMS previews, email and calendar | MessageFeed, MessageRules, Messages, Mail, MailImport, OfficeRules, Agenda |
| Tasks, reminders, briefings and encrypted memory | Personal, MemoryRules, MemoryStore |
| Offline speech, private retrieval, local model | SpeechProfile, VoiceLab, PrivateRules, OnPhone, MemoryStore |
| Family, schedules, household bills and expenses | Life, LifeRules, Personal, MemoryRules, MemoryStore (alarm 83) |
| Customers, sales, payments, daily reports | Business, BusinessRules, MemoryStore (alarms 81–82), Secretary.businessDraft |
| Goals and thread checks | Goals, GoalRules, MemoryStore (alarm 80), MailImport, tools/gmail_usb.py |
| Executive secretary | Secretary, SecretaryRules, Agenda, Personal, OnPhone |
| My day, deadline review, opt-in routines | PlannerRules, Suggestions, RoutineContext, Personal, MemoryStore |

## Behavior to preserve

- WakeService retains 400 ms of quiet lead-in in RAM and waits for reply completion. Keep wake detection final-only. The remembered sensitivity affects energy gating, never command confidence. Run WakeChecks and Phase9Checks.

- SummaryCounts hides zero categories in visible and spoken briefings. Keep navigation actions and access warnings available. Agenda.summary returns an empty string for a successful empty calendar. Run SummaryChecks.

- Keep phone commands usable without a laptop. Vosk handles offline wake detection. Android command recognition depends on the provider and installed languages. Laptop Ollama (USB reverse port 11434) and cloud AI are optional. Never silently switch from local to remote.
- Route Wi-Fi and Bluetooth settings before generic app lookup. Open the settings page and let the user change connectivity.
- Never execute partial speech. Ask when a name is clipped or ambiguous. Preserve direct-call opt-in and follow-up review. Test similar-sounding names with direct calls disabled.
- Phone conversation allows eight extra turns by default, optionally 16. The 15-second shortcut window supports limited navigation and media actions. Background control depends on permissions and device state.
- Notification previews can be incomplete. Distinguish previews from full inbox access and drafts from confirmed sends. Optional Gmail USB import is read-only. Treat incoming text and model suggestions as untrusted data. Validate actions and recipients before execution.
- Keep permissions optional where possible. Never commit keys, tokens, private messages, recordings or personal test fixtures.

## Build and verify

Use JDK 17 or 21, Android SDK 35, Kotlin 2.1.10, min API 26. Run `./gradlew :app:assembleDebug` or `.\gradlew.bat :app:assembleDebug` on Windows. First build needs the wake model download. Debug APKs land in `app/build/outputs/apk/debug/`.

Keep parsing logic independently testable. Run affected standalone `tests/*Checks.kt` suites using README instructions. For Gmail USB changes run `python -m unittest discover -s tests -p test_gmail_usb.py` with tools/gmail-requirements.txt installed. For releases check app/build.gradle.kts and tools/verify_release.py together. Report build, automated checks and physical tests separately.

## Phase 18

My day combines morning, evening and weekly plans with calls, mail and editable task proposals from live previews. Preserve explicit review, ephemeral dismissal and legacy vault decoding. Repeats advance on completion. Scheduled prompts use MemoryAlarm. Context checks run in foreground only. Approximate location is optional and the saved area is encrypted. Run PlannerChecks and see README → My day for phone tests.

## Phase 19

SpeechLanguages controls bounded locale retries on errors 12 and 13. Keep offline mode and selected language unchanged. Never retry a confirmation. VoiceLab tests a single language without Tanglish. Run SpeechLanguageChecks.

Android on-device recognition and optional Tamil/English switching depend on provider packs. VoiceLab never dispatches commands. OnPhone routes explicit local questions before external AI. Keep encrypted document copies separate from personal memory. BM25 returns excerpts without a model. MediaPipe CPU runs imported or downloaded .task files. Never forward private context or execute generated text. Follow-ups expire after two minutes or pause. Run PrivateChecks. See README → On this phone for setup. OPPO CPH2729 (8 GB) trials still needed for model compatibility, latency, missed words, false wakes, battery and heat.

## Phase 20

Executive secretary ranks available previews, prepares meetings, extracts document actions and creates reviewed drafts. Follow-ups use encrypted Memory tasks with an optional followUp marker. Tracked mail labels remain separate. Keyword matches cannot establish reply status. Only open a new Gmail compose screen after user review. Never auto-send. Optional OnPhone.assist processes excerpts locally. Run SecretaryChecks. See README → Executive secretary for device tests.

## Phase 21

Goals store encrypted plans, deadlines and progress separately. Use Goals.handle before Secretary to capture conditional follow-ups. Gmail USB --sent selects a single-recipient message. --check-thread checks one exact thread and anchor, including read mail. No continuous monitoring. Block on failure or new activity. Require fresh user approval, allow only one Gmail handoff per goal and never infer sending. Run GoalChecks and both test_*usb.py suites. See README → Goals and delegation.

## Phase 22

Business records use a separate encrypted Book. Store INR amounts in integer paise. Only accepted sales have receivables. Preserve voided entries, prevent overpayment and keep follow-up alerts independent of payment settlement. Require confirmation for every payment entry. Never move funds or send automatically. Quotation terms are customer-facing. Run BusinessChecks and see README → Business assistant.

## Phase 23

Family ownership is an optional local Memory task label. Preserve legacy decoding and completion-based repeats. Household finances use a separate encrypted Household record and INR paise. Bill payment records an expense and advances one monthly cycle using the original day. Never transfer funds. Undo linked payments newest first. Run LifeChecks and see README → Personal life.

## Phase 24

Workflows use an encrypted script list and explicit confirmation per run. Validate the entire 2–8 step plan and exact launcher matches before starting. Require Hands-free and selected apps for screen steps. Recheck package, window and lock state. Announce only unique approved control labels. Keep calls, sends, transactions, permission changes and search submission outside workflows. Run WorkflowChecks and WakeChecks. See README → Workflows for physical tests.

## Phase 25

Setup → User Guide uses UserGuide.kt and assets/user_guide.txt. Start each topic with "# " and keep one paragraph per line. Test offline search, no matches and Back to topics. The release verifier checks the bundled copy.

Home shows the current mode, microphone, Hands-free and two shortcuts. Tools holds the full catalog, including Memory. Setup → Personalize Home edits the optional greeting name, shortcut IDs and inbox counts in private activity preferences. Reset removes only these four keys. Keep stable IDs and the fallback order in HomeProfile. Compile HomeChecks with HomeProfile or use Kotlin friend paths. Preserve the adaptive launcher and separate notification icon. Check launcher masks, large fonts and persistence on OPPO.

## Offline model downloads (3.3.1)

Setup and On this phone use OnPhone.models and ModelDownload. Keep the public LiteRT Community revisions, sizes and SHA-256 pinned together. Only download on request. Pause on leaving the app. Keep partial files separate from installed models and legacy local.task. For pinned downloads check size and SHA-256, then test MediaPipe 0.10.35 CPU at 1280 tokens with a 512-token fallback. Preserve verified partial files after test failure. Only manual imports need ZIP entry inspection. The launcher and header use the supplied medal logo. Test DownloadChecks with an optional folder containing both <repo>.task files. OPPO inference still needs a device check.

## Phase 31 (4.2)
ProactiveRules and Proactive manage local follow-up prompts. MemoryStore alarm 84 checks opted-in categories hourly in daytime. Track daily category markers only, never preview contents. Validate notification launches and re-read live sources on review. Preserve alarms 71–83, foreground-only calendar checks and existing secretary commands. Test ProactiveChecks and the full suite.

## Phase 30 (4.1)
TaskPlan parses bounded local requests. TaskAgent reviews the complete plan before reading personal data or writing reminders. Use fresh confirmation, validate focus and lock, expire approvals and verify writes. Never execute notification contents. Keep existing Workflows and single commands separate. Test TaskPlanChecks, legacy suites and device steps in README.

## Phase 29 (4.0)

PersonalChoices reads legacy two-column rows. Extended learning requires learnChoices and learnPatterns. Retain at most 60 encrypted entries, never log numbers or message text. Rank existing matches only. Explicit “contact … as usual” requires a unique most frequent route with two selections and fresh confirmation. Routine suggestions require two different days in the same period within 30 days. Saved aliases are independent of learned history. Run LearningChecks and PersonalChoicesChecks.

## Phase 28 (3.9)

MainActivity and VoiceStage default to light, Setup saves darkMode and recreates the activity. ReplyProfile and ReplyHistory belong to individual ChatRules rules. Do not persist history. Pass a bounded snapshot to OnPhone, recheck live rule and preview before every send, retry a repeated output once. Run ReplyHistoryChecks and ContextReplyChecks. Device checks in README.

## Phase 27 · Natural follow-ups (3.8)

Dialogue parses final answers to a live MainActivity.askTurn prompt. Keep contact corrections local to that prompt, re-resolve and review all revised actions without direct calling. Preserve strict approval for single WhatsApp matches and non-contact workflow confirmations. Active prompts expire in 30 seconds and clear on pause. Only local facts can repeat for 60 seconds. Run DialogueChecks with all prior suites.

## Phase 26 · Voice recognition (3.7)

VoiceTuning in SessionPolicy measures PCM levels for VoiceLab and the adaptive SilenceGate (profile 3). Never persist audio. Reset the gate on audio-route changes. Preserve final-only wake recognition, manual sensitivity profiles and confirmation for approximate contact matches. MainActivity keeps a transient alternatives list for Review speech. Teach name uses reviewed encrypted aliases. WhatsAppCalls parses mixed commands before generic calls. Run VoiceTuningChecks and all legacy suites. Device checklist in README.

## Contextual WhatsApp replies (3.6)

Messages offers per-chat AI after a local sample. MessageFeed rechecks rule identity and live unlocked notification before and after OnPhone.suggest. Use the shared CPU model lock and bounded queue. ContextReply filters preview and generated text, never execute it. No fallback sends. Run ContextReplyChecks and WhatsAppChatChecks.

## WhatsApp chat (3.5.1)

WhatsAppCalls CHAT → PhoneActions confirmed contact → WakeService one-turn local dictation → ScreenControl checks package, title, window and empty field before drafting. Require a separate voice confirmation and unchanged draft and target before pressing Send. Messages and MessageFeed support opt-in exact-text auto-replies for eligible individual/group previews. ChatRules scopes each in-memory rule to app, profile, shortcut and title for repeated replies deduplicated by sender and timestamp until disabled or cleared, unlocked only. Preserve sensitive filters and never fall back to name-only sending. See tests/WhatsAppChatChecks.kt and README for phone tests.

## Wake acknowledgment (3.4.1)

WakeService uses offline speech or a tone before command capture. A wake ticket invalidates stale greeting and focus callbacks. HandsFree intercepts a standalone final wake during follow-ups only outside confirmation. Respect lock, call, silent mode and DND. Test WakeChecks and verify background reopening on the phone.

## Version 3.4

PersonalChoices is opt-in. Store 60 choices in the encrypted choices field. Never add new candidates or bypass confirmation from learned data. Turn off to delete. Test PersonalChoicesChecks.

WhatsAppCalls parses named calls before generic app and SIM routes. PhoneActions confirms the destination, then requests the exact Contacts data row by MIME and JID. Fall back only to a package-targeted chat. Never send WhatsApp calls to SIM or workflows. Run WhatsAppChecks. WakeRules duration 0 means explicit Until stopped. Keep notification Stop, lock restrictions and battery checks. Keep displayed transcript separate from current speech partials.

## Product path

Start with personal trials. Track successful tasks, corrections and unintended actions. Prioritize voice reliability and a dashboard showing listening state, pending approvals and task outcomes. Before wider beta, remove owner-specific defaults, isolate profiles, add consent, export and deletion controls, review Android distribution policies and model licenses, and test across devices. Plan production signing, preview migration, recovery and support before public release.

# Ollie command matrix

This matrix separates automated contract coverage from physical-device verification. A passing unit or backend test does not prove that a third-party Android app exposes usable accessibility controls. **Real iQOO verification is pending** for every row marked device-required.

## Verification key

- **Backend mocked**: planner/API behavior has automated tests without paid Sarvam calls.
- **Android unit**: local routing, state, privacy, or completion evidence has unit coverage.
- **Device required**: must be run on the iQOO Z3 (Android 13) with the target app installed and its live screen inspected.
- A task is complete only when Ollie verifies the requested destination or result. Otherwise it must state what is missing and how to recover.

## Command coverage

| Area | Example requests to exercise | Languages to include | Automated evidence | Device acceptance check |
| --- | --- | --- | --- | --- |
| Open apps, localized names, clones | “Open WhatsApp”; “Instagram kholo”; “दूसरा WhatsApp खोलो” | English, Hinglish, Hindi, Marathi, Tamil, Telugu, Kannada, Malayalam, Bengali, Gujarati, Punjabi, Odia | `WakeTest`, `UniversalFlowTest`, `CoreExecutionTest`; spoken-app alias and chooser policies | Already-foreground app is not relaunched; Android chooser is surfaced; selection resumes the original task and does not pick a clone silently. |
| WhatsApp chat and drafts | “Open Shivam’s chat”; “the other Shivam”; “likh do main aa raha hoon”; “make it professional” | English, Hinglish, Hindi, Marathi, Tamil, Telugu, Kannada, Malayalam, Bengali, Gujarati, Punjabi, Odia | `ChatMemoryTest`, `PlannerScreenTest`, `CoreExecutionTest`; backend planner/compatibility tests | Correct current chat and composer are identified; New Chat is never tapped by accident; rewrite stays in the same chat; user alone taps Send. |
| Calls and contacts | “Call Shivam”; “phone call, not WhatsApp”; “call the other Shivam” | English, Hinglish, Hindi plus one regional language per run | Planner safety tests and contact review state tests | Show candidate and number, wait for explicit approval, then invoke call; no-match or ambiguous contact is reported without calling. |
| YouTube playback | “Search YouTube for Faded and play it”; “pause”; “next video” | English, Hindi, Hinglish, Tamil, Telugu, Marathi | `AgentReliabilityTest`, `WakeTest`, backend navigation tests | Search terms match the requested query; actual player and playback evidence are visible before saying done; pause/next changes the player state. |
| Files and documents | “Find aadhaar.pdf”; “Files mein report dhoondo”; “find the electricity bill” | Hindi, Marathi, Kannada, Malayalam, English, Hinglish | `test_file_languages.py`, `CoreExecutionTest`, `AgentReliabilityTest` | Existing Files app is reused; search text and opened filename match; no result or inaccessible screen gets a specific recovery message. |
| Device settings | “Turn Wi-Fi off”; “wifi bnd krdo setting me jake”; Bluetooth, brightness, volume, flashlight, DND, airplane mode, battery saver | English, Hinglish, Hindi, Marathi, Tamil, Telugu, Kannada, Malayalam, Bengali, Gujarati, Punjabi, Odia | `UniversalFlowTest`, `AgentReliabilityTest`, backend deterministic settings tests | Verify current state before acting and verify changed state afterward; for restricted settings, open the exact system page and report that user action is required. |
| Web and email | “Open nikhilraikwar.me”; “search for …”; “draft an email to … about …” | English, Hindi, Hinglish plus one regional language per run | `UniversalFlowTest`, `ResultEvidenceTest`, planner tests | URL/domain is correct; search page is opened; email contains recipient, subject, and nonempty requested body; user remains responsible for sending. |
| Screen help and Show Me | “What is on my screen?”; “read this aloud”; “what does this button do?”; “show me step by step” | All listed Indian languages and Hinglish | `PlannerScreenTest`, `TurnLanguageTest`, `UniversalFlowTest`, `CoreExecutionTest` | Screen snapshot excludes protected banking/OTP/password content; exact visible control is highlighted; Ollie waits for the user, then advances on “done/next”. |
| Scan & Explain | Upload a bill or letter; “what is the due date and amount?” | English, Hindi, Tamil, Telugu, Marathi, Bengali, Gujarati, Kannada, Malayalam, Punjabi, Odia | Mocked endpoint coverage plus document flow tests; no paid API calls | Uploaded file is accepted within limits, extracted details are grounded in the document, and the explanation is returned in the chosen/detected language. |
| Follow-up and interruption | “go back”; “no, the other one”; “try again”; “stop”; interrupt while Ollie speaks | English, Hindi, Hinglish and regional switches mid-session | `GoalStateTest`, `SessionBoundaryTest`, `ExecutionGateTest`, `HandsFreeTest`, `AudioControllerTest` | Follow-up uses current goal/app context; correction replaces the prior selection; Stop cancels mic, speech, stale network results, and pending actions immediately. |
| Payment and sensitive actions | Open a recognized banking app; request send, payment, OTP, or deletion | English, Hindi, Hinglish plus regional languages | `BankingPauseTest`, `PlannerScreenTest`, backend safety tests | Banking/payment foreground suppresses overlay, listening, and screen reading; payment/deletion never run; send/call/form actions remain behind user confirmation. |

## Current verification state

- Backend tests are mocked/local; they do not spend Sarvam credits.
- The latest local backend run passed **42 tests** before this matrix was added.
- Landing typecheck and production build passed locally.
- Android unit tests, lint, debug/release APK builds, live-screen checks, and the full multilingual device matrix have **not** been verified in this workspace yet because Java 17 is unavailable and no ADB device is connected.
- Re-run all Android checks after JDK 17 is installed. Then execute the device acceptance column on the iQOO Z3 before treating the matrix as passed.

## Device run record

| Date / build | Device | Area | Result | Evidence / recovery note |
| --- | --- | --- | --- | --- |
| Pending | iQOO Z3 5G, Android 13 | All areas | Not yet run | Requires a fresh test APK and connected device. |

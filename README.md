<p align="center">
  <img src="landing/public/assets/ollie-og-banner.jpg" width="100%" alt="Meet Ollie, your voice-first Android companion" style="border-radius: 16px" />
  <br />
  <img src="landing/public/assets/ollie-plushie.gif" width="84" alt="Ollie plushie" />
</p>

<h1 align="center">Ollie</h1>

<p align="center">
  <strong>Talk to your phone. Ollie does the rest.</strong><br/>
  10 Indian Languages · Powered by Sarvam AI
</p>

<p align="center">
  <a href="https://github.com/NikhilRaikwar/ollie/releases/latest/download/ollie.apk"><img src="https://img.shields.io/github/v/release/NikhilRaikwar/ollie" alt="Download the latest Android release" /></a>
  <img src="https://img.shields.io/badge/Sarvam%20Year--End%20Hackathon-Resolution%2005-7C3AED" alt="Sarvam Year-End Hackathon · Resolution 05" />
  <img src="https://img.shields.io/badge/Android-8.0%2B-16A34A" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Powered%20by-Sarvam%20AI-D97706" alt="Powered by Sarvam AI" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-64748B" alt="License: MIT" /></a>
</p>

<p align="center">
  <a href="https://ollie.nikhilraikwar.me/">Interactive preview (ollie.nikhilraikwar.me)</a> ·
  <a href="https://github.com/NikhilRaikwar/ollie/releases/latest/download/ollie.apk">Download latest APK</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#local-development-setup">Local Setup</a>
</p>

## One small task, in your own words

You have a message to write, a PDF to find and a bill you keep putting off. Ollie helps you take the next step on your Android phone. Speak in your own language, watch what changes and take over whenever you want.

Built for **Sarvam AI Year-End Hackathon · Resolution 05 · Stop Procrastinating**.

> **Ollie v1.1.0** · [Download the signed Android APK](https://github.com/NikhilRaikwar/ollie/releases/download/v1.1.0/ollie.apk) or [try the browser simulation](https://ollie.nikhilraikwar.me/). No Ollie account is required. The Android app needs internet access for voice and document requests.

### Try a conversation

Open a test chat, tap the floating mascot and try these requests in order.

| Say | Watch for |
| --- | --- |
| “Likh do main das minute mein aa raha hoon.” | A draft appears in the current chat. |
| “English mein kar do.” | Ollie rewrites the same draft in English. |
| “Thoda professional bana do.” | Review the new wording. You tap **Send** yourself. |

Tap the bubble to start each request. The microphone stays off until you tap the bubble, including for follow-ups. There is no background “Hey Ollie” wake listener. Tap the bubble to interrupt speech, or tap **Stop** to cancel a task.

### Three more ways to try Ollie

- **Find a file.** Save a sample PDF named report.pdf and ask “Files mein report.pdf dhundho.” Check the viewer title.
- **Learn a step.** Choose **Show Me** and ask for help with a visible button. Follow the blue ring and tap the control yourself.
- **Understand a notice.** Open **Scan & Explain**, choose a sample bill and ask for dates and amounts. Check important details against the original.

## Command coverage

Ollie routes requests to open installed apps, search and play YouTube videos, find named files, navigate supported Android settings, draft or rewrite text in the current chat, prepare calls for your review, open URLs, and explain selected documents. It also supports screen questions and **Show Me** guidance on visible controls. Sending messages, placing calls, payments, and deletion stay behind explicit user review or are blocked.

See the [command matrix](docs/command-matrix.md) for representative utterances, test coverage, and the iQOO live-screen checklist. Automated coverage does not guarantee that every third-party app exposes controls to Android Accessibility; device-specific failures must be reported with the missing screen/control.

## What Ollie Does

| Mode | What it does |
| --- | --- |
| **Show Me Mode** | Highlights the exact on-screen control with a glowing ring and guides you through the next step in your language. |
| **Do It For Me** | Opens apps and can complete multi-step tasks on visible screens using Android Accessibility, with confirmation when needed. |
| **Scan & Explain** | Reads images, bills, forms, and PDFs with Sarvam Document AI and explains them simply in your chosen language. |

## Architecture

```mermaid
flowchart LR
    A["Android App<br/>Floating Ollie · Accessibility Service · Spotlight Ring"]:::android
    W["Interactive Landing Demo<br/>Vercel"]:::web
    B["FastAPI Backend Proxy<br/>Render · Task progress & language matching"]:::proxy
    A --> B
    subgraph Stack["Sarvam AI Stack"]
        S["Saaras v4<br/>Speech-to-Text"]:::sarvam
        P["Sarvam 105B<br/>Action Planner & Explainer"]:::sarvam
        T["Bulbul v4-flash<br/>Natural TTS"]:::sarvam
        D["Sarvam Vision<br/>Document AI"]:::sarvam
        M["Mayura<br/>Translation"]:::sarvam
    end
    B --> S
    B --> P
    B --> T
    B --> D
    B --> M
    classDef android fill:#E0F2FE,stroke:#0284C7,color:#1c1917,stroke-width:2px
    classDef web fill:#FEF3C7,stroke:#D97706,color:#1c1917,stroke-width:2px
    classDef proxy fill:#DCFCE7,stroke:#16A34A,color:#1c1917,stroke-width:2px
    classDef sarvam fill:#EDE9FE,stroke:#7C3AED,color:#1c1917,stroke-width:2px
    style Stack fill:#F5F3FF,stroke:#7C3AED,color:#1c1917
```

The proxy holds the Sarvam API key. Android sends a compact snapshot of visible controls when you request help. The app can include the last four short turns and the active app for follow-ups.

## Sarvam AI Stack

| Component | Sarvam model | Role in Ollie |
| --- | --- | --- |
| Speech recognition | `saaras:v4` | Transcribes voice requests and detects language. |
| Planning and explanation | `sarvam-105b-conversations` | Proposes the next action and explains documents. |
| Speech synthesis | `bulbul:v4-flash` | Speaks replies aloud. |
| Document AI | `sarvam-vision-v1` | Parses uploaded images and PDFs. |
| Translation | `mayura:v1` | Translates English text into a selected language. |

## Supported Languages

Hindi, Tamil, Telugu, Marathi, Bengali, Gujarati, Kannada, Malayalam, Punjabi and Odia, plus English. Ollie also handles natural Hindi–English (Hinglish) code-mixing and matches conversational register.

## Quick Install on Android

1. Download `ollie.apk` from [GitHub Releases](https://github.com/NikhilRaikwar/ollie/releases/latest). Keep Play Protect on. Allow installation from your browser or file manager only for a trusted download. If Android blocks installation or flags the file as harmful, stop and use the browser preview.
2. Install it, grant microphone and overlay access, and enable **Ollie screen helper** in Android Accessibility settings.
3. Open Ollie, grant the permissions you choose, tap **Wake Ollie**, then tap the floating bubble to speak. The microphone is not left listening for a wake phrase in the background.

### Try a draft without sending

Open your WhatsApp self-chat with an empty message box. Select **Do it for me** and tap the floating Ollie. Say “Likh do main 5 baje aaunga.” Check the draft, then say “Make it professional” and “Hindi mein likho” on separate turns. Tap the bubble before each turn. Check that the time and chat stay the same. You control Send.

For a named recipient, enable saved contact lookup and review the name and number before picking the chat. [See device checks and known gaps](docs/command-matrix.md).

## Local Development Setup

### 1. Backend

Install Python and uv. From the repository root, copy the example environment file and set `SARVAM_API_KEY` in your local `.env`.

```powershell
if (!(Test-Path .env)) { Copy-Item .env.example .env }
# Set SARVAM_API_KEY in .env before starting.
uv venv backend-proxy/.venv
uv pip install --python backend-proxy/.venv/Scripts/python.exe -r backend-proxy/requirements.txt
backend-proxy/.venv/Scripts/python.exe -m uvicorn app.main:app --app-dir backend-proxy --reload
```

The proxy listens on `http://localhost:8000`. For Render, use the root `render.yaml` Blueprint and set `SARVAM_API_KEY` in the service environment.

### 2. Landing page

```powershell
cd landing
npm ci
npm run dev
```

Run `npm run typecheck` and `npm run build` to verify the build.

### 3. Android

Install JDK 17 and Android SDK Platform 35. Set `JAVA_HOME` and `ANDROID_HOME` to those installations. Open `android-app/` in Android Studio, or from the repository root run

```powershell
cd android-app
.\gradlew.bat testDebugUnitTest lint assembleDebug assembleRelease
```

Debug builds connect to http://127.0.0.1:8000 on the device. Start the backend first, then run these commands from android-app with an authorized USB device.

    adb reverse tcp:8000 tcp:8000
    adb install -r app/build/outputs/apk/debug/app-debug.apk

Release builds default to `https://ollie-backend-7bou.onrender.com`. Use `-PollieBackendUrl=https://your-test-host.example` to override either build. A local release build is signed only when the release keystore and signing environment variables are available; GitHub Actions produces the signed testing APK when its release signing secrets are configured. Android requires matching signing certificates for in-place updates.

### If Ollie cannot find a button

1. Open the intended app and unlock the screen. For dual apps, choose the right instance yourself.
2. Check **Settings → Accessibility → Ollie screen helper** on Android. After banking protection disables the service, only you can enable it again.
3. Wait for the screen to load and retry with the visible label. Custom controls may have no accessible label. Use **Explain a screenshot** only with a cropped, non-sensitive image. The image goes to Sarvam for guidance and does not trigger taps.

## Verification and deployment

From the repository root, run the following in PowerShell. The separate smoke script uses real Sarvam credits.

```powershell
uv pip install --python backend-proxy/.venv/Scripts/python.exe pytest httpx
cd backend-proxy
.\.venv\Scripts\python.exe -m pytest tests
# .\.venv\Scripts\python.exe tests/smoke_test.py
```

Use one Uvicorn worker. Per client IP the proxy allows 45 requests per minute, 360 per hour and two simultaneous voice sockets. Counters reset at restart. Trust forwarded addresses only from your hosting proxy. Multiple replicas require shared counters. Audio is limited to 2 MiB and 30 seconds, documents to 10 MiB.

Private deployments can set OLLIE_APP_TOKEN and supply X-Ollie-Client on requests and socket handshakes. Health probes remain public. The public APK has no embedded token. Enabling this option requires a compatible authenticated client.

## Privacy & Accessibility Note

Calls and sending need explicit review. Payments and deletion stay manual. Controls can vary by manufacturer, app version or locked screen. If Ollie cannot verify the result, check the app before repeating a command.


Ollie uses Accessibility to read visible controls when you ask for help. Voice requests and selected documents are processed through the backend and Sarvam. Read the [privacy policy](https://ollie.nikhilraikwar.me/privacy) and [accessibility disclosure](https://ollie.nikhilraikwar.me/accessibility-disclosure) for details.

## License

[MIT](LICENSE)

<p align="center">
  <img src="landing/public/assets/ollie-og-banner.jpg" width="100%" alt="Meet Ollie, your voice-first Android companion" style="border-radius: 16px" />
  <br />
  <img src="landing/public/assets/ollie-plushie.gif" width="84" alt="Ollie plushie" />
</p>

<h1 align="center">Ollie</h1>

<p align="center">
  <strong>Voice-first Android AI companion for India — sees your screen, speaks 10 Indian languages & Hinglish, and helps you act in one tap.</strong>
</p>

<p align="center">
  <a href="https://github.com/NikhilRaikwar/ollie/releases/latest"><img src="https://img.shields.io/badge/Release-v1.0.0-0284C7" alt="Release v1.0.0" /></a>
  <img src="https://img.shields.io/badge/Sarvam%20Year--End%20Hackathon-Resolution%2005-7C3AED" alt="Sarvam Year-End Hackathon · Resolution 05" />
  <img src="https://img.shields.io/badge/Android-8.0%2B-16A34A" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Powered%20by-Sarvam%20AI-D97706" alt="Powered by Sarvam AI" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-64748B" alt="License: MIT" /></a>
</p>

<p align="center">
  <a href="https://ollie.nikhilraikwar.me/">Live Demo (ollie.nikhilraikwar.me)</a> ·
  <a href="https://github.com/NikhilRaikwar/ollie/releases/download/v1.0.0/ollie.apk">Download v1.0.0 APK</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#local-development-setup">Local Setup</a>
</p>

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
    W --> B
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

The proxy holds the Sarvam API key. Android sends a compact snapshot of visible controls when you request help. The landing preview can also use the proxy when configured.

## Sarvam AI Stack

| Component | Sarvam model | Role in Ollie |
| --- | --- | --- |
| Speech recognition | `saaras:v4` | Transcribes voice requests and detects language. |
| Planning and explanation | `sarvam-105b` | Proposes the next action and explains documents. |
| Speech synthesis | `bulbul:v4-flash` | Speaks replies aloud. |
| Document AI | `sarvam-vision-v1` | Parses uploaded images and PDFs. |
| Translation | `mayura:v1` | Translates English text into a selected language. |

## Supported Languages

Hindi, Tamil, Telugu, Marathi, Bengali, Gujarati, Kannada, Malayalam, Punjabi, and English. Ollie also handles natural Hindi–English (Hinglish) code-mixing and matches conversational register.

## Quick Install on Android

1. Download `ollie.apk` from [GitHub Releases](https://github.com/NikhilRaikwar/ollie/releases/latest).
2. Install it, grant microphone and overlay access, and enable **Ollie screen helper** in Android Accessibility settings.
3. Tap the floating Ollie plushie and speak naturally in your language.

## Local Development Setup

### 1. Backend

Install Python and uv. From the repository root, copy the example environment file and set `SARVAM_API_KEY` in your local `.env`.

```powershell
Copy-Item .env.example .env
uv venv backend-proxy/.venv
uv pip install --python backend-proxy/.venv/Scripts/python.exe -r backend-proxy/requirements.txt
backend-proxy/.venv/Scripts/python.exe -m uvicorn app.main:app --app-dir backend-proxy --reload
```

The proxy listens on `http://localhost:8000`. For Render, use the root `render.yaml` Blueprint and set `SARVAM_API_KEY` in the service environment.

### 2. Landing page

```powershell
cd landing
npm ci
Copy-Item .env.example .env.local
npm run dev
```

Set `VITE_API_URL` in `.env.local` to your proxy URL for live planning and speech. Leave it unset for the standalone demo. Run `npm run typecheck` and `npm run build` to verify the build.

### 3. Android

Install JDK 17 and Android SDK Platform 35. Open `android-app/` in Android Studio, or from the repository root run

```powershell
cd android-app
.\gradlew.bat testDebugUnitTest assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk`. The production app uses the hosted proxy by default.

## Privacy & Accessibility Note

Ollie uses Accessibility to read visible controls when you ask for help. Voice requests and selected documents are processed through the backend and Sarvam. Read the [privacy policy](https://ollie.nikhilraikwar.me/privacy) and [accessibility disclosure](https://ollie.nikhilraikwar.me/accessibility-disclosure) for details.

## License

[MIT](LICENSE)

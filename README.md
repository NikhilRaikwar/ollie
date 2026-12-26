# Ollie

![Sarvam Year-End Hackathon · Resolution 05](https://img.shields.io/badge/Sarvam%20Year--End%20Hackathon-Resolution%2005%20%E2%80%94%20Stop%20Procrastinating-38BDF8)

**A voice-first Android helper that turns everyday requests into guided actions.**

[Live demo](https://ollie.nikhilraikwar.me/) · [Download APK](https://github.com/NikhilRaikwar/ollie/releases/latest) · [Source](https://github.com/NikhilRaikwar/ollie)

Tap the floating Ollie, speak naturally, and let it open an app, find a page, or guide you through visible controls. Show Me mode highlights a control for you to tap. Scan & Explain reads images and PDFs in your chosen language.

## Architecture

```mermaid
flowchart LR
    A[Android Accessibility + floating Ollie] --> B[FastAPI proxy on Render]
    L[Landing page demo] --> B
    B --> S[Saaras v4 · speech recognition]
    B --> P[Sarvam 105B · planning and explanations]
    B --> V[Bulbul v4 Flash · speech synthesis]
    B --> D[Document AI · document parsing]
    B --> T[Sarvam Translate · Mayura]
```

The proxy holds the Sarvam API key. The Android app sends a compact snapshot of visible controls when you request help. You can use **Do It For Me** or **Show Me** from the home screen or floating menu.

## Languages

Hindi, Tamil, Telugu, Marathi, Bengali, Gujarati, Kannada, Malayalam, Punjabi, and English. Hindi–English code-mixing is also supported in voice requests.

## Local setup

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

Set `VITE_API_URL` in `.env.local` to your proxy URL to enable live planning and speech. Leave it unset for the standalone demo. Run `npm run typecheck` and `npm run build` to verify the build.

### 3. Android

Install JDK 17 and Android SDK Platform 35. Open `android-app/` in Android Studio, or from the repository root run

```powershell
cd android-app
.\gradlew.bat testDebugUnitTest assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk`. Grant microphone and overlay access, then enable **Ollie screen helper** in Android Accessibility settings. The production app uses the hosted proxy by default.

## Releases and privacy

The APK workflow builds on pushes to `main` and publishes `ollie.apk` for version tags. With `OLLIE_KEYSTORE_BASE64`, `OLLIE_KEYSTORE_PASSWORD`, `OLLIE_KEY_ALIAS`, and `OLLIE_KEY_PASSWORD` configured, it builds a signed release. Otherwise it publishes a debug build. See the app’s Settings for privacy, terms, data safety, and accessibility disclosures.

Sarvam Document AI retains uploads and results for 45 days by default. See the [retention policy](https://docs.sarvam.ai/doc-ai/resources/data-retention).

## License

MIT. See [LICENSE](LICENSE).

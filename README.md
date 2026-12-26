# Ollie

![Sarvam Year-End Hackathon · Resolution 05 — Stop Procrastinating](https://img.shields.io/badge/Sarvam%20Year--End%20Hackathon-Resolution%2005%20%E2%80%94%20Stop%20Procrastinating-38BDF8)

[Live demo](https://ollie.nikhilraikwar.me/) · [Download the latest APK](https://github.com/NikhilRaikwar/ollie/releases/latest) · [Source](https://github.com/NikhilRaikwar/ollie)

Ollie is a voice-first Android helper for everyday tasks people keep putting off. Say what you need in Hindi, Hinglish, English, or another supported Indian language. Ollie reads the visible Android controls, proposes one next step, and asks you before a sensitive action.

## Architecture

```mermaid
flowchart LR
    A[Android app<br/>Accessibility + floating Ollie] -->|audio, screen controls| B[FastAPI backend proxy]
    B --> C[Saaras v4<br/>speech to text]
    B --> D[Sarvam 105B<br/>next action + explanation]
    B --> E[Bulbul v4 Flash<br/>spoken reply]
    B --> F[Sarvam Document AI<br/>bill and form parsing]
    G[Landing page demo] -->|plan + speak| B
    B -->|proposal / WAV / summary| A
```

The Sarvam API key stays on the backend. The Android app and browser demo only talk to Ollie’s proxy. Ollie opens apps, websites, and searches directly, uses Accessibility for visible in-app steps, and asks before sending, submitting, paying, using a verification code, or deleting. Scan & Explain accepts camera images, gallery images, and PDFs.

## Backend setup

Copy the root `.env.example` to `.env` and set `SARVAM_API_KEY` there. `.env` is ignored by Git. Install dependencies and start the proxy from the repository root:

```powershell
uv venv backend-proxy/.venv
uv pip install --python backend-proxy/.venv/Scripts/python.exe -r backend-proxy/requirements.txt
backend-proxy/.venv/Scripts/python.exe -m uvicorn app.main:app --app-dir backend-proxy --reload
```

The local server listens on `http://localhost:8000`. It exposes `/health`, `/api/stt`, `/api/plan`, `/api/tts`, `/api/doc`, and `/api/voice-step`. Saaras detects the spoken language automatically. For Render, create a Blueprint from the root [`render.yaml`](render.yaml) and enter `SARVAM_API_KEY` in Render’s environment settings. GitHub Actions pings the free Render service every ten minutes; this uses most of the shared monthly free instance-hour allowance.

The smoke check makes real Sarvam requests for speech recognition, planning, TTS, Document AI, and the combined voice step. It writes the generated WAV to the ignored `sarvam-output/` folder and may use API credits.

```powershell
backend-proxy/.venv/Scripts/python.exe backend-proxy/tests/smoke_test.py
```

## Android setup

Open `android-app/` in Android Studio with JDK 17 and Android SDK Platform 35. The production backend is built into the app as `https://ollie-backend-7bou.onrender.com`; users do not need to enter a URL. The client warms `/health`, waits up to 60 seconds, and retries once after a two-second delay for a timeout or HTTP 502/503.

Build locally on Windows:

```powershell
cd android-app
.\gradlew.bat assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk`, grant microphone and overlay access, then enable **Ollie screen helper** in Android Accessibility settings. Wake Ollie to show the draggable bubble. Tap to record a short request; long-press for screen reading, the home screen, or hide. Review the confirmation card before Ollie executes a sensitive step.

GitHub Actions builds an APK on pushes to `main` and manual runs. When the four `OLLIE_KEYSTORE_*` signing secrets are configured it builds a non-debuggable signed release; until then it publishes a debug APK fallback. Pushing a `v*` tag also publishes the APK to a GitHub Release.

The app’s Settings and the landing page include the privacy policy and terms. Sarvam Document AI retains uploaded documents and results for 45 days by default; see Sarvam’s [data retention policy](https://docs.sarvam.ai/doc-ai/resources/data-retention).

## Landing page

```powershell
cd landing
npm install
Copy-Item .env.example .env.local
npm run dev
```

`VITE_API_URL` is optional. Leave it unset for the standalone illustration, or set it to the backend origin to make the demo call `/api/plan` and `/api/tts`. The demo never sends a real message.

Build and type-check:

```powershell
npm run typecheck
npm run build
```

## Sarvam products

- **Saaras v4** transcribes short voice commands.
- **Sarvam 105B** proposes a schema-validated Android action and explains documents.
- **Bulbul v4 Flash** returns playable WAV speech.
- **Document AI / Sarvam Vision** parses bills, forms, and notices before the explanation step.

The integration follows Sarvam’s [AI agent instructions](https://docs.sarvam.ai/api/developer-tools/build-with-ai.md), [SDK guide](https://docs.sarvam.ai/api/getting-started/sdks.md), [Chat Completions V2 reference](https://docs.sarvam.ai/api-reference/chat/chat-completions-v2.md), [speech-to-text guide](https://docs.sarvam.ai/api/api-guides-tutorials/speech-to-text/overview.md), [text-to-speech guide](https://docs.sarvam.ai/api/api-guides-tutorials/text-to-speech/overview.md), and [Document AI parse reference](https://docs.sarvam.ai/api-reference/doc-ai/job/parse.md).

## License

MIT. See [LICENSE](LICENSE).

# Ollie

Ollie is a voice-first Android helper for Indian languages, built for the Sarvam Year-End Hackathon — Resolution 05: Stop Procrastinating. Ollie turns a spoken goal into one small next step and keeps the person in control of sensitive actions.

## Day 1 architecture

- **Saaras v4** transcribes Hindi, Hinglish, English, and other supported Indian languages.
- **Sarvam 105B** plans a strict next action from the spoken goal and Android accessibility tree.
- **Bulbul v4 Flash** speaks Ollie’s friendly response.
- **Sarvam Document AI** parses bills, forms, and notices; Sarvam 105B explains the extracted text in the user’s language.
- **Android AccessibilityService and overlay** provide the screen tree and a floating sky-blue Ollie. The app only runs a proposed sensitive action after a separate human confirmation.
- **FastAPI backend proxy** keeps the Sarvam key on the server. The Android app and landing demo call this proxy; the key is never shipped to either client.

## Set up the backend

From the repository root, copy `.env.example` to `.env` and enter your Sarvam API key in `.env`. Keep that file local.

```powershell
uv venv backend-proxy/.venv
uv pip install --python backend-proxy/.venv/Scripts/python.exe -r backend-proxy/requirements.txt
backend-proxy/.venv/Scripts/python.exe -m uvicorn app.main:app --app-dir backend-proxy --reload
```

The local API listens at `http://localhost:8000`. Available routes are `GET /health` and `POST /api/stt`, `/api/plan`, `/api/tts`, and `/api/doc`.

Run the live Sarvam smoke check with the same environment:

```powershell
backend-proxy/.venv/Scripts/python.exe backend-proxy/tests/smoke_test.py
```

The smoke check exercises planner, TTS, STT, health, and route registration. It saves its generated WAV under the ignored `sarvam-output/` folder.

## Set up the Android skeleton

Open `android-app/` in Android Studio with a JDK 17 installation and Android SDK 37. The default backend URL is `http://10.0.2.2:8000` for an Android emulator. For a physical phone, set `ollieBackendBaseUrl=http://<your-computer-LAN-IP>:8000` in your local Gradle properties.

The app contains the floating overlay service, accessibility service, screen-tree serializer, confirmation-gated action executor, and a small HTTP client for `/api/plan`. Android requires the user to grant overlay and accessibility access in system settings.

## Set up the landing page

```powershell
Copy-Item landing/.env.example landing/.env.local
cd landing
npm install
npm run dev
```

`VITE_API_URL` is optional. If set, the “Take Ollie for a spin” demo calls `/api/plan`; otherwise it works on its own without sending any message. Build and type-check with:

```powershell
npm run build
npm run typecheck
```

The APK link points to [the latest GitHub release](https://github.com/NikhilRaikwar/ollie/releases/latest). The source is at [github.com/NikhilRaikwar/ollie](https://github.com/NikhilRaikwar/ollie).

## Sarvam references

The integration follows the [Sarvam AI agent instructions](https://docs.sarvam.ai/api/developer-tools/build-with-ai.md), [Python SDK docs](https://docs.sarvam.ai/api/getting-started/sdks), [Saaras speech-to-text reference](https://docs.sarvam.ai/api/api-guides-tutorials/speech-to-text/overview), [Bulbul text-to-speech reference](https://docs.sarvam.ai/api/api-guides-tutorials/text-to-speech/overview), [Chat Completions reference](https://docs.sarvam.ai/api/token-factory/chat-completions), and [Document AI overview](https://docs.sarvam.ai/doc-ai/getting-started/overview).

## License

MIT. See [LICENSE](LICENSE).

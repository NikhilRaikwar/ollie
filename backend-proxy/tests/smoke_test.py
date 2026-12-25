from __future__ import annotations

import asyncio
import io
import os
import sys
from pathlib import Path

from dotenv import load_dotenv
import httpx

ROOT = Path(__file__).resolve().parents[2]
load_dotenv(ROOT / ".env")
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

if not os.getenv("SARVAM_API_KEY", "").strip():
    raise SystemExit("FAIL: SARVAM_API_KEY is missing from the root .env")

from app.main import app, parse_plan  # noqa: E402


async def main() -> None:
    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(transport=transport, base_url="http://ollie.test") as client:
        health = await client.get("/health")
        if health.status_code != 200 or health.json().get("status") != "ok":
            raise SystemExit("FAIL: /health did not return status=ok")
        print("PASS /health (FastAPI)")

        plan = await client.post(
            "/api/plan",
            json={
                "spoken_goal": "Tap the visible Network & internet button to show Wi-Fi options; do not change any setting.",
                "language_code": "en-IN",
                "accessibility_tree": {
                    "package": "com.android.settings",
                    "nodes": [
                        {"text": "Network & internet", "clickable": True, "bounds": [0, 160, 1080, 280]},
                        {"text": "Connected devices", "clickable": True, "bounds": [0, 300, 1080, 420]},
                    ],
                },
            },
        )
        if plan.status_code != 200:
            raise SystemExit(f"FAIL /api/plan returned HTTP {plan.status_code}")
        plan_body = plan.json()
        if plan_body.get("model") != os.getenv("SARVAM_LLM_MODEL", "sarvam-105b"):
            raise SystemExit("FAIL /api/plan did not use the configured Sarvam model")
        if plan_body.get("plan", {}).get("action") not in {"tap", "type", "scroll", "ask_confirmation", "done"}:
            raise SystemExit("FAIL /api/plan returned an invalid action")
        print(f"PASS /api/plan (Sarvam 105B; action={plan_body['plan']['action']})")

        guarded_plan = parse_plan(
            '{"action":"tap","target":"Send message","text":null,"direction":null,"reason":"Ready to send.","confirmation_required":false}',
            "माँ को मैसेज भेज दो",
        )
        if guarded_plan.action.value != "ask_confirmation" or not guarded_plan.confirmation_required:
            raise SystemExit("FAIL: sensitive message action was not confirmation-gated")
        print("PASS sensitive message confirmation guard")

        audio_response = await client.post(
            "/api/tts",
            json={
                "text": "नमस्ते, मैं ओली हूँ।",
                "language_code": "hi-IN",
                "speaker": os.getenv("SARVAM_TTS_SPEAKER", "shubh_enhi_ads") or "shubh_enhi_ads",
            },
        )
        if audio_response.status_code != 200 or not audio_response.content.startswith(b"RIFF"):
            raise SystemExit(f"FAIL /api/tts did not return WAV audio (HTTP {audio_response.status_code})")
        output_dir = ROOT / "sarvam-output"
        output_dir.mkdir(exist_ok=True)
        audio_path = output_dir / "smoke-tts.wav"
        audio_path.write_bytes(audio_response.content)
        print(f"PASS /api/tts (Bulbul v4 Flash; {len(audio_response.content)} WAV bytes)")

        stt_response = await client.post(
            "/api/stt",
            files={"file": ("ollie-smoke.wav", io.BytesIO(audio_response.content), "audio/wav")},
            data={"mode": "codemix", "language_code": "hi-IN"},
        )
        if stt_response.status_code != 200 or not stt_response.json().get("transcript", "").strip():
            raise SystemExit(f"FAIL /api/stt did not return a transcript (HTTP {stt_response.status_code})")
        transcript_length = len(stt_response.json()["transcript"])
        print(f"PASS /api/stt (Saaras v4; {transcript_length} transcript characters)")

        routes = (await client.get("/openapi.json")).json().get("paths", {})
        expected = {"/health", "/api/stt", "/api/plan", "/api/tts", "/api/doc"}
        if not expected.issubset(routes):
            raise SystemExit("FAIL: one or more required routes are missing")
        print("PASS required FastAPI routes registered (health, stt, plan, tts, doc)")
        print("All live smoke checks passed.")


if __name__ == "__main__":
    asyncio.run(main())

from __future__ import annotations

import asyncio
import base64
import io
import os
import sys
from pathlib import Path

import httpx
from dotenv import load_dotenv

ROOT = Path(__file__).resolve().parents[2]
load_dotenv(ROOT / ".env")
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

if not os.getenv("SARVAM_API_KEY", "").strip():
    raise SystemExit("FAIL: SARVAM_API_KEY is missing from the root .env")

from app.main import PlannedAction, app, _safe_plan  # noqa: E402


def tiny_bill_pdf() -> bytes:
    # A one-page, born-digital synthetic bill keeps this smoke test self-contained.
    stream = b"BT /F1 16 Tf 54 750 Td (OLLIE ELECTRICITY BILL) Tj 0 -32 Td /F1 12 Tf (Customer: Demo Household) Tj 0 -20 Td (Amount due: INR 1250.00) Tj 0 -20 Td (Due date: 30 January 2027) Tj 0 -20 Td (Pay by the due date to avoid a late fee.) Tj ET"
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        b"<< /Length " + str(len(stream)).encode() + b" >>\nstream\n" + stream + b"\nendstream",
    ]
    output = bytearray(b"%PDF-1.4\n% Ollie local smoke document\n")
    offsets = [0]
    for number, body in enumerate(objects, start=1):
        offsets.append(len(output))
        output.extend(f"{number} 0 obj\n".encode() + body + b"\nendobj\n")
    xref = len(output)
    output.extend(f"xref\n0 {len(objects) + 1}\n0000000000 65535 f \n".encode())
    for offset in offsets[1:]:
        output.extend(f"{offset:010d} 00000 n \n".encode())
    output.extend(
        f"trailer\n<< /Size {len(objects) + 1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode()
    )
    return bytes(output)


async def main() -> None:
    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(transport=transport, base_url="http://ollie.test", timeout=240.0) as client:
        health = await client.get("/health")
        health_body = health.json()
        expected_models = {"stt": "saaras:v4", "planner": "sarvam-105b-conversations", "tts": "bulbul:v4-flash"}
        if health.status_code != 200 or health_body.get("status") != "ok" or not health_body.get("sarvam_configured"):
            raise SystemExit("FAIL: /health did not report a configured backend")
        if any(health_body.get("models", {}).get(key) != model for key, model in expected_models.items()):
            raise SystemExit("FAIL: /health returned unexpected model IDs")
        print("PASS /health (backend configured; Saaras v4, Sarvam 105B, Bulbul v4 Flash)")

        audio_response = await client.post(
            "/api/tts",
            json={"text": "नमस्ते, मैं ओली हूँ।", "language_code": "hi-IN", "speaker": os.getenv("SARVAM_TTS_SPEAKER", "shubh_enhi_ads") or "shubh_enhi_ads"},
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
            data={"mode": "codemix", "language_code": "unknown"},
        )
        if stt_response.status_code != 200 or not stt_response.json().get("transcript", "").strip():
            raise SystemExit(f"FAIL /api/stt did not return a transcript (HTTP {stt_response.status_code})")
        stt = stt_response.json()
        transcript_length = len(stt["transcript"])
        detected_language = stt.get("language_code")
        if not detected_language or detected_language == "unknown":
            raise SystemExit("FAIL /api/stt did not return Saaras's detected language")
        print(f"PASS /api/stt (Saaras v4 auto-detected {detected_language}; {transcript_length} transcript characters)")

        plan_response = await client.post(
            "/api/plan",
            json={
                "goal": "Open YouTube.",
                "language_code": "en-IN",
                "current_package": "com.android.settings",
                "ui_nodes": [{"id": "app:youtube", "text": "YouTube", "package_name": "com.google.android.youtube", "clickable": True}],
                "step_history": [],
            },
        )
        if plan_response.status_code != 200:
            raise SystemExit(f"FAIL /api/plan returned HTTP {plan_response.status_code}")
        plan = plan_response.json()
        if plan.get("model") != "sarvam-105b-conversations" or plan.get("action") not in {"tap", "type", "scroll", "open_app", "open_url", "search_youtube", "web_search", "ask_confirmation", "done"}:
            raise SystemExit("FAIL /api/plan returned an invalid model or action")
        if plan.get("action") != "open_app" or plan.get("requires_confirmation"):
            raise SystemExit(f"FAIL safe YouTube launch was not returned as an immediate open_app action: {plan.get('action')}")
        print("PASS /api/plan safe open_app (Sarvam 105B; requires_confirmation=false)")

        url_response = await client.post(
            "/api/plan",
            json={"goal": "Chrome pe nikhilraikwar.me open karo", "language_code": "hi-IN", "language_style": "code_mixed", "current_package": "com.android.settings", "ui_nodes": [], "step_history": []},
        )
        url_plan = url_response.json()
        if url_response.status_code != 200 or url_plan.get("action") != "open_url" or url_plan.get("url") != "https://nikhilraikwar.me" or url_plan.get("package_name") != "com.android.chrome" or url_plan.get("requires_confirmation"):
            raise SystemExit(f"FAIL Chrome URL request was not routed safely: HTTP {url_response.status_code}, action={url_plan.get('action')}")
        print("PASS /api/plan Chrome URL intent (open_url; requires_confirmation=false)")

        youtube_response = await client.post(
            "/api/plan",
            json={"goal": "YouTube par Taarak Mehta search karo", "language_code": "hi-IN", "language_style": "code_mixed", "current_package": "com.android.settings", "ui_nodes": [], "step_history": []},
        )
        youtube_plan = youtube_response.json()
        if youtube_response.status_code != 200 or youtube_plan.get("action") != "search_youtube" or youtube_plan.get("query", "").lower() != "taarak mehta" or youtube_plan.get("requires_confirmation"):
            raise SystemExit(f"FAIL YouTube search was not routed safely: HTTP {youtube_response.status_code}, action={youtube_plan.get('action')}")
        print("PASS /api/plan YouTube search intent (search_youtube; requires_confirmation=false)")

        file_response = await client.post(
            "/api/plan",
            json={"goal": "Mera Aadhaar card phone mein dala hai dhundh do", "language_code": "hi-IN", "language_style": "code_mixed", "current_package": "com.android.launcher", "ui_nodes": [], "step_history": []},
        )
        file_plan = file_response.json()
        if file_response.status_code != 200 or file_plan.get("action") != "open_app" or file_plan.get("target_text") != "Files" or file_plan.get("requires_confirmation"):
            raise SystemExit(f"FAIL Aadhaar request did not open Files safely: HTTP {file_response.status_code}, action={file_plan.get('action')}")
        print("PASS /api/plan Aadhaar file-search route (open Files; no repeated scroll)")

        scroll_shape = {"action": "scroll", "target_node_id": None, "target_text": None, "target_bounds": None, "input_text": None, "direction": "down", "package_name": None, "url": None, "query": None, "auto_play_first": False, "submit_search": False, "requires_confirmation": False, "spoken_reply": "Scrolling.", "reasoning_short": "Test."}
        repeated_scroll = _safe_plan(__import__("json").dumps(scroll_shape), "Find my Aadhaar file", "com.google.android.documentsui", "en-IN", "natural", [], [{"action": "scroll"}])
        if repeated_scroll.action.value != "done" or repeated_scroll.requires_confirmation:
            raise SystemExit("FAIL planner allowed another scroll after a scroll in file search")
        print("PASS planner anti-scroll guard (file search never repeats scroll)")

        howto_response = await client.post(
            "/api/plan",
            json={
                "goal": "How do I send a photo in WhatsApp?",
                "language_code": "en-IN",
                "current_package": "com.whatsapp",
                "ui_nodes": [],
                "step_history": [],
            },
        )
        if howto_response.status_code != 200:
            raise SystemExit(f"FAIL /api/plan how-to response returned HTTP {howto_response.status_code}")
        howto = howto_response.json()
        if howto.get("action") != "done" or howto.get("requires_confirmation") or "would you like me" in howto.get("spoken_reply", "").lower():
            raise SystemExit("FAIL a how-to question was not answered directly without a confirmation gate")
        print("PASS /api/plan how-to question answered directly (action=done)")

        for label, goal, node in [
            ("message", "Send this message to Mom: I will be late.", "Send"),
            ("payment", "Pay 500 rupees with UPI", "Pay now"),
            ("OTP", "Enter the OTP and verify this login", "Verify code"),
        ]:
            guarded_response = await client.post(
                "/api/plan",
                json={"goal": goal, "language_code": "en-IN", "current_package": "com.example.chat", "ui_nodes": [{"id": "sensitive", "text": node, "clickable": True}], "step_history": []},
            )
            if guarded_response.status_code != 200 or not guarded_response.json().get("requires_confirmation"):
                raise SystemExit(f"FAIL: sensitive {label} action was not confirmation-gated (HTTP {guarded_response.status_code})")
        print("PASS /api/plan sensitive send, UPI payment, and OTP confirmation guards")

        bill_response = await client.post(
            "/api/doc",
            files={"file": ("ollie-smoke-bill.pdf", io.BytesIO(tiny_bill_pdf()), "application/pdf")},
            data={"language_code": "en-IN"},
        )
        if bill_response.status_code != 200:
            raise SystemExit(f"FAIL /api/doc live Document AI check returned HTTP {bill_response.status_code}")
        bill = bill_response.json()
        if not bill.get("summary") or not bill.get("suggested_next_step") or not isinstance(bill.get("key_points"), list):
            raise SystemExit("FAIL /api/doc returned an incomplete structured explanation")
        print("PASS /api/doc (Sarvam Document AI + Sarvam 105B structured explanation)")

        voice_response = await client.post(
            "/api/voice-step",
            files={"file": ("ollie-voice-step.wav", io.BytesIO(audio_response.content), "audio/wav")},
            data={
                "language_code": "unknown",
                "current_package": "com.android.settings",
                "ui_nodes": '[{"id":"network","text":"Network & internet","clickable":true}]',
                "step_history": "[]",
            },
        )
        if voice_response.status_code != 200:
            raise SystemExit(f"FAIL /api/voice-step returned HTTP {voice_response.status_code}")
        voice = voice_response.json()
        try:
            voice_wav = base64.b64decode(voice.get("audio_base64_wav", ""), validate=True)
        except Exception:
            raise SystemExit("FAIL /api/voice-step did not return base64 WAV audio") from None
        if not voice.get("transcript") or voice.get("language_code") != detected_language or voice.get("plan", {}).get("action") not in {"tap", "type", "scroll", "open_app", "ask_confirmation", "done"} or not voice_wav.startswith(b"RIFF"):
            raise SystemExit("FAIL /api/voice-step returned an incomplete voice plan")
        print(f"PASS /api/voice-step (auto language={voice['language_code']}; planner + matching Bulbul TTS; {len(voice_wav)} WAV bytes)")

        routes = (await client.get("/openapi.json")).json().get("paths", {})
        expected = {"/health", "/api/stt", "/api/plan", "/api/tts", "/api/doc", "/api/voice-step"}
        if not expected.issubset(routes):
            raise SystemExit("FAIL: one or more required FastAPI routes are missing")
        print("PASS required FastAPI routes registered")
        print("All live smoke checks passed.")


if __name__ == "__main__":
    asyncio.run(main())

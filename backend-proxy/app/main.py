from __future__ import annotations

import base64
import io
import json
import os
import re
import time
import zipfile
from enum import Enum
from pathlib import Path
from typing import Any

import httpx
from dotenv import load_dotenv
from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import Response
from pydantic import BaseModel, Field
from sarvamai import SarvamAI
from sarvamai.environment import SarvamAIEnvironment

ROOT = Path(__file__).resolve().parents[2]
load_dotenv(ROOT / ".env")

STT_MODEL = os.getenv("SARVAM_STT_MODEL", "saaras:v4")
STT_MODE = os.getenv("SARVAM_STT_MODE", "codemix")
LLM_MODEL = os.getenv("SARVAM_LLM_MODEL", "sarvam-105b")
TTS_MODEL = os.getenv("SARVAM_TTS_MODEL", "bulbul:v4-flash")
TTS_SPEAKER = os.getenv("SARVAM_TTS_SPEAKER", "shubh_enhi_ads") or "shubh_enhi_ads"
DEFAULT_LANGUAGE = os.getenv("OLLIE_DEFAULT_LANGUAGE", "hi-IN")
API_BASE_URL = os.getenv("SARVAM_API_BASE_URL", "https://api.sarvam.ai")
LLM_REASONING_EFFORT = os.getenv("SARVAM_LLM_REASONING_EFFORT", "low")


def sarvam_client() -> SarvamAI:
    key = os.getenv("SARVAM_API_KEY", "").strip()
    if not key:
        raise HTTPException(status_code=503, detail="SARVAM_API_KEY is not configured on the backend.")
    production = SarvamAIEnvironment.PRODUCTION
    environment = SarvamAIEnvironment(
        base=API_BASE_URL.rstrip("/"),
        creative=production.creative,
        production=production.production,
    )
    return SarvamAI(api_subscription_key=key, environment=environment)


class NextAction(str, Enum):
    TAP = "tap"
    TYPE = "type"
    SCROLL = "scroll"
    ASK_CONFIRMATION = "ask_confirmation"
    DONE = "done"


class PlanRequest(BaseModel):
    spoken_goal: str = Field(min_length=1, max_length=2000)
    accessibility_tree: dict[str, Any] | list[Any]
    language_code: str = Field(default=DEFAULT_LANGUAGE, max_length=16)


class PlannedAction(BaseModel):
    action: NextAction
    target: str | None = None
    text: str | None = None
    direction: str | None = None
    reason: str
    confirmation_required: bool = False


class PlanResponse(BaseModel):
    model: str
    plan: PlannedAction


class TTSRequest(BaseModel):
    text: str = Field(min_length=1, max_length=2500)
    language_code: str = Field(default=DEFAULT_LANGUAGE, max_length=16)
    speaker: str | None = None


class DocumentResponse(BaseModel):
    model: str
    language_code: str
    explanation: str
    job_id: str


SENSITIVE_ACTION = re.compile(
    r"\b(send|sending|message|messages|pay|payment|transfer|upi|otp|one.time password|"
    r"verification code|submit|place order|purchase|confirm booking)\b|"
    r"मैसेज|संदेश|भेज|भुगतान|पैसे|पेमेंट|ट्रांसफर|ओटीपी|"
    r"செய்தி|அனுப்பு|பணம்|கட்டணம்|பரிமாற்ற|ஒடிபி|"
    r"సందేశం|పంపు|చెల్లింపు|డబ్బు|ఓటీపీ|"
    r"ಸಂದೇಶ|ಕಳುಹಿಸು|ಪಾವತಿ|ಹಣ|ಒಟಿಪಿ|"
    r"বার্তা|পাঠাও|পেমেন্ট|টাকা|ওটিপি|"
    r"સંદેશ|મોકલો|ચુકવણી|પૈસા|ઓટીપી|"
    r"സന്ദേശം|അയക്ക|പണമടയ്ക്ക|പണം|ഒടിപി|"
    r"ਸੁਨੇਹਾ|ਭੇਜੋ|ਭੁਗਤਾਨ|ਪੈਸੇ|ਓਟੀਪੀ|"
    r"ବାର୍ତ୍ତା|ପଠାଅ|ଦେୟ|ଟଙ୍କା|ଓଟିପି|"
    r"پیغام|بھیج|ادائیگی|رقم|او ٹی پی",
    re.IGNORECASE,
)


def parse_plan(content: str, spoken_goal: str) -> PlannedAction:
    text = content.strip()
    if text.startswith("```"):
        text = re.sub(r"^```(?:json)?\s*|\s*```$", "", text, flags=re.IGNORECASE)
    try:
        raw = json.loads(text)
        if isinstance(raw, dict) and "plan" in raw and isinstance(raw["plan"], dict):
            raw = raw["plan"]
        plan = PlannedAction.model_validate(raw)
    except Exception:
        return PlannedAction(
            action=NextAction.ASK_CONFIRMATION,
            reason="I could not safely validate the next step. Please review the screen and confirm what to do.",
            confirmation_required=True,
        )

    if plan.action == NextAction.ASK_CONFIRMATION or plan.confirmation_required:
        return plan.model_copy(update={"action": NextAction.ASK_CONFIRMATION, "confirmation_required": True})

    sensitive_context = " ".join(filter(None, (spoken_goal, plan.target, plan.text, plan.reason)))
    if SENSITIVE_ACTION.search(sensitive_context):
        return PlannedAction(
            action=NextAction.ASK_CONFIRMATION,
            target=plan.target,
            text=plan.text,
            reason="This step may send, submit, pay, or use a verification code. Ollie needs your explicit confirmation before continuing.",
            confirmation_required=True,
        )
    return plan


def _get_message_content(response: Any) -> str:
    choices = getattr(response, "choices", None) or []
    if not choices:
        raise HTTPException(status_code=502, detail="Sarvam returned no planner response.")
    content = getattr(getattr(choices[0], "message", None), "content", None)
    if not isinstance(content, str) or not content.strip():
        raise HTTPException(status_code=502, detail="Sarvam returned an empty planner response.")
    return content


app = FastAPI(title="Ollie Backend Proxy", version="0.1.0")
origins = [item.strip() for item in os.getenv("ALLOWED_ORIGINS", "http://localhost:5173,http://127.0.0.1:5173").split(",") if item.strip()]
app.add_middleware(
    CORSMiddleware,
    allow_origins=origins,
    allow_credentials=False,
    allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["Content-Type", "Authorization"],
)


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok", "service": "ollie-backend-proxy"}


@app.post("/api/stt")
def speech_to_text(
    file: UploadFile = File(...),
    mode: str = Form(default=STT_MODE),
    language_code: str | None = Form(default=None),
) -> dict[str, Any]:
    allowed_modes = {"transcribe", "translate", "verbatim", "translit", "codemix"}
    if mode not in allowed_modes:
        raise HTTPException(status_code=422, detail="Unsupported Saaras output mode.")
    try:
        audio = file.file.read(25 * 1024 * 1024 + 1)
        if len(audio) > 25 * 1024 * 1024:
            raise HTTPException(status_code=413, detail="Audio must be 25 MiB or smaller.")
        if not audio:
            raise HTTPException(status_code=422, detail="The uploaded audio is empty.")
        stream = io.BytesIO(audio)
        stream.name = file.filename or "audio.wav"
        result = sarvam_client().speech_to_text.transcribe(
            file=stream,
            model=STT_MODEL,
            mode=mode,
            **({"language_code": language_code} if language_code else {}),
        )
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=502, detail="Saaras speech recognition failed. Check the audio format, key, and credits.") from None
    return {
        "model": STT_MODEL,
        "mode": mode,
        "transcript": getattr(result, "transcript", ""),
        "language_code": getattr(result, "language_code", language_code),
    }


@app.post("/api/plan", response_model=PlanResponse)
def plan_next_action(request: PlanRequest) -> PlanResponse:
    tree_json = json.dumps(request.accessibility_tree, ensure_ascii=False, separators=(",", ":"))
    if len(tree_json) > 150_000:
        raise HTTPException(status_code=413, detail="Accessibility tree is too large.")
    schema = {
        "action": "tap | type | scroll | ask_confirmation | done",
        "target": "visible UI node label or null",
        "text": "text to type or null",
        "direction": "up | down | left | right or null",
        "reason": "short explanation in the user's language",
        "confirmation_required": "boolean",
    }
    system = (
        "You are Ollie, a cautious Android task planner. Return exactly one JSON object and no markdown. "
        "Use only action values tap, type, scroll, ask_confirmation, done. Use only controls present in the supplied accessibility tree. "
        "Never invent a target. Never perform an action yourself. Before sending a message, submitting a form, making a payment, "
        "placing an order, or using/entering an OTP or verification code, output ask_confirmation and set confirmation_required true. "
        "If the goal is ambiguous or the tree does not support a safe next step, ask_confirmation. "
        "Use the user's language for reason. Match this JSON shape: " + json.dumps(schema)
    )
    user = json.dumps(
        {"spoken_goal": request.spoken_goal, "language_code": request.language_code, "accessibility_tree": request.accessibility_tree},
        ensure_ascii=False,
    )
    try:
        result = sarvam_client().chat.completions_v2(
            model=LLM_MODEL,
            messages=[{"role": "system", "content": system}, {"role": "user", "content": user}],
            response_format={"type": "json_object"},
            max_tokens=700,
            reasoning_effort=LLM_REASONING_EFFORT,
        )
        plan = parse_plan(_get_message_content(result), request.spoken_goal)
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=502, detail="Sarvam 105B planning failed. Check the model, key, and credits.") from None
    return PlanResponse(model=LLM_MODEL, plan=plan)


@app.post("/api/tts")
def text_to_speech(request: TTSRequest) -> Response:
    try:
        result = sarvam_client().text_to_speech.convert(
            text=request.text,
            language_code=request.language_code,
            model=TTS_MODEL,
            speaker=request.speaker or TTS_SPEAKER,
            output_audio_codec="wav",
        )
        encoded = (getattr(result, "audios", None) or [None])[0]
        if not encoded:
            raise HTTPException(status_code=502, detail="Bulbul returned no audio.")
        audio = base64.b64decode(encoded)
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=502, detail="Bulbul speech synthesis failed. Check the language, speaker, key, and credits.") from None
    return Response(
        content=audio,
        media_type="audio/wav",
        headers={"X-Ollie-Model": TTS_MODEL, "X-Audio-Codec": "wav"},
    )


@app.post("/api/doc", response_model=DocumentResponse)
def explain_document(
    file: UploadFile = File(...),
    language_code: str = Form(default=DEFAULT_LANGUAGE),
) -> DocumentResponse:
    filename = Path(file.filename or "document.pdf").name
    content_type = file.content_type or "application/octet-stream"
    if Path(filename).suffix.lower() not in {".pdf", ".png", ".jpg", ".jpeg", ".tif", ".tiff", ".docx"}:
        raise HTTPException(status_code=415, detail="Upload a PDF, PNG, JPEG, TIFF, or DOCX file.")
    data = file.file.read(25 * 1024 * 1024 + 1)
    if len(data) > 25 * 1024 * 1024:
        raise HTTPException(status_code=413, detail="Document must be 25 MiB or smaller.")
    if not data:
        raise HTTPException(status_code=422, detail="The uploaded document is empty.")

    try:
        client = sarvam_client()
        job = client.doc_ai.parse(
            file=[(filename, io.BytesIO(data), content_type)],
            language=language_code,
            output_format="md",
        )
        job_id = str(job.job_id)
        deadline = time.monotonic() + 120
        terminal = {"completed", "partially_completed", "failed", "rejected"}
        while time.monotonic() < deadline:
            status = client.doc_ai.get_status(job_id=job_id)
            state = str(status.status).lower()
            if state in terminal:
                break
            time.sleep(2)
        else:
            raise HTTPException(status_code=504, detail="Document processing is still running. Please retry with the job id.")
        if state not in {"completed", "partially_completed"}:
            raise HTTPException(status_code=502, detail="Document AI could not process this file.")
        download = client.doc_ai.get_download_url(job_id=job_id)
        archive_response = httpx.get(download.url, timeout=45)
        archive_response.raise_for_status()
        with zipfile.ZipFile(io.BytesIO(archive_response.content)) as archive:
            candidates = [name for name in archive.namelist() if not name.endswith("/") and not name.lower().endswith(".json")]
            if not candidates:
                raise HTTPException(status_code=502, detail="Document AI returned no readable text.")
            extracted = archive.read(candidates[0]).decode("utf-8", errors="replace")[:45_000]
        explanation_result = client.chat.completions_v2(
            model=LLM_MODEL,
            messages=[
                {"role": "system", "content": "Explain the uploaded bill, form, or notice in simple language. Do not infer missing facts. Call out the total, due date, and required next step only when visible in the document. If a field is unclear, say so. Keep the explanation concise and use the requested language."},
                {"role": "user", "content": json.dumps({"language_code": language_code, "document_markdown": extracted}, ensure_ascii=False)},
            ],
            max_tokens=900,
            reasoning_effort=LLM_REASONING_EFFORT,
        )
        explanation = _get_message_content(explanation_result)
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=502, detail="Document AI processing failed. Check the file format, key, and credits.") from None
    return DocumentResponse(model=LLM_MODEL, language_code=language_code, explanation=explanation, job_id=job_id)

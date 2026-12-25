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
from pydantic import BaseModel, ConfigDict, Field, model_validator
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
MAX_UPLOAD_BYTES = 10 * 1024 * 1024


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
    OPEN_APP = "open_app"
    ASK_CONFIRMATION = "ask_confirmation"
    DONE = "done"


class PlanRequest(BaseModel):
    model_config = ConfigDict(extra="ignore")

    goal: str = Field(default="", max_length=2000)
    language_code: str = Field(default=DEFAULT_LANGUAGE, max_length=16)
    current_package: str | None = Field(default=None, max_length=240)
    ui_nodes: list[Any] | dict[str, Any] = Field(default_factory=list)
    step_history: list[Any] = Field(default_factory=list)
    # Accept the Day 1 contract too so older local clients keep working.
    spoken_goal: str | None = Field(default=None, max_length=2000)
    accessibility_tree: dict[str, Any] | list[Any] | None = None

    @model_validator(mode="after")
    def normalize_legacy_fields(self) -> "PlanRequest":
        if not self.goal and self.spoken_goal:
            self.goal = self.spoken_goal
        if not self.goal:
            raise ValueError("goal is required")
        if not self.ui_nodes and self.accessibility_tree is not None:
            tree = self.accessibility_tree
            self.ui_nodes = tree.get("nodes", tree) if isinstance(tree, dict) else tree
            if isinstance(tree, dict) and not self.current_package:
                self.current_package = str(tree.get("package") or "") or None
        return self


class PlannedAction(BaseModel):
    action: NextAction
    target_node_id: str | None = None
    target_text: str | None = None
    input_text: str | None = None
    direction: str | None = None
    package_name: str | None = None
    requires_confirmation: bool = False
    spoken_reply: str
    reasoning_short: str


class PlanResponse(PlannedAction):
    model: str


class TTSRequest(BaseModel):
    text: str = Field(min_length=1, max_length=2500)
    language_code: str = Field(default=DEFAULT_LANGUAGE, max_length=16)
    speaker: str | None = None


class DocumentResponse(BaseModel):
    model: str
    language_code: str
    summary: str
    due_date: str | None
    amount: str | None
    key_points: list[str]
    suggested_next_step: str
    spoken_summary: str
    job_id: str


# The planner is not an authorization boundary. This defense-in-depth guard
# forces a separate confirmation for sensitive goals and proposed UI actions.
SENSITIVE_ACTION = re.compile(
    r"\b(send|sending|bhej|bhejna|post|submit|submission|pay|payments?|upis?|"
    r"transfer|checkout|buy|purchase|order|otp|verify|verification|code|delet(?:e|ing)|remov(?:e|ing)|cancel(?:lation)?)\b|"
    r"मैसेज|संदेश|भेज|पोस्ट|जमा|सबमिट|भुगतान|पैसे|पेमेंट|ट्रांसफर|खरीद|ओटीपी|कोड|मिटा|हटाओ|रद्द|"
    r"செய்தி|அனுப்பு|செலுத்து|பணம்|கட்டணம்|பரிமாற்ற|வாங்கு|நீக்கு|ரத்து|"
    r"సందేశం|పంపు|చెల్లింపు|డబ్బు|ఓటీపీ|కోడ్|తొలగించు|రద్దు|"
    r"ಕಳುಹಿಸು|ಪಾವತಿ|ಹಣ|ಒಟಿಪಿ|ಅಳಿಸು|ರದ್ದು|বার্তা|পাঠাও|পেমেন্ট|টাকা|ওটিপি|মুছ|বাতিল|"
    r"સંદેશ|મોકલો|ચુકવણી|પૈસા|ઓટીપી|કાઢી|રદ|പണമടയ്ക്ക|പണം|ഒടിപി|നീക്കം|റദ്ദ|"
    r"ਸੁਨੇਹਾ|ਭੇਜੋ|ਭੁਗਤਾਨ|ਪੈਸੇ|ਓਟੀਪੀ|ਮਿਟਾਓ|ਰੱਦ|ବାର୍ତ୍ତା|ପଠାଅ|ଦେୟ|ଟଙ୍କା|ଓଟିପି|"
    r"پیغام|بھیج|ادائیگی|رقم|او ٹی پی|حذف|منسوخ",
    re.IGNORECASE,
)

PLAN_JSON_SCHEMA = {
    "type": "object",
    "additionalProperties": False,
    "properties": {
        "action": {"type": "string", "enum": [item.value for item in NextAction]},
        "target_node_id": {"type": ["string", "null"]},
        "target_text": {"type": ["string", "null"]},
        "input_text": {"type": ["string", "null"]},
        "direction": {"type": ["string", "null"], "enum": ["up", "down", "left", "right", None]},
        "package_name": {"type": ["string", "null"]},
        "requires_confirmation": {"type": "boolean"},
        "spoken_reply": {"type": "string"},
        "reasoning_short": {"type": "string"},
    },
    "required": [
        "action", "target_node_id", "target_text", "input_text", "direction",
        "package_name", "requires_confirmation", "spoken_reply", "reasoning_short",
    ],
}

DOC_JSON_SCHEMA = {
    "type": "object",
    "additionalProperties": False,
    "properties": {
        "summary": {"type": "string"},
        "due_date": {"type": ["string", "null"]},
        "amount": {"type": ["string", "null"]},
        "key_points": {"type": "array", "items": {"type": "string"}},
        "suggested_next_step": {"type": "string"},
        "spoken_summary": {"type": "string"},
    },
    "required": ["summary", "due_date", "amount", "key_points", "suggested_next_step", "spoken_summary"],
}


def _get_message_content(response: Any) -> str:
    choices = getattr(response, "choices", None) or []
    if not choices:
        raise HTTPException(status_code=502, detail="Sarvam returned no model response.")
    content = getattr(getattr(choices[0], "message", None), "content", None)
    if not isinstance(content, str) or not content.strip():
        raise HTTPException(status_code=502, detail="Sarvam returned an empty model response.")
    return content


def _safe_plan(content: str, goal: str, current_package: str | None) -> PlannedAction:
    try:
        plan = PlannedAction.model_validate_json(content)
    except Exception:
        return PlannedAction(
            action=NextAction.ASK_CONFIRMATION,
            target_node_id=None,
            target_text=None,
            input_text=None,
            direction=None,
            package_name=current_package,
            requires_confirmation=True,
            spoken_reply="I couldn’t safely validate the next step. Please review the screen and tell me what to do.",
            reasoning_short="Planner output did not match the required action schema.",
        )

    sensitive_context = " ".join(
        filter(None, [goal, plan.target_node_id, plan.target_text, plan.input_text, plan.package_name, plan.spoken_reply])
    )
    if plan.action == NextAction.ASK_CONFIRMATION or SENSITIVE_ACTION.search(sensitive_context):
        plan.requires_confirmation = True
        if SENSITIVE_ACTION.search(sensitive_context) and plan.action != NextAction.ASK_CONFIRMATION:
            plan.spoken_reply = (
                "This step can send, submit, pay, use a verification code, or delete something. "
                "Please review it and confirm before I continue."
            )
            plan.reasoning_short = "Sensitive action held for explicit user confirmation."
    if plan.action == NextAction.OPEN_APP and not plan.package_name:
        return PlannedAction(
            action=NextAction.ASK_CONFIRMATION,
            package_name=current_package,
            requires_confirmation=True,
            spoken_reply="I couldn’t identify that app safely. Please choose the app and try again.",
            reasoning_short="open_app requires a package name.",
        )
    return plan


def _transcribe(client: SarvamAI, audio: bytes, filename: str, mode: str, language_code: str | None) -> dict[str, Any]:
    stream = io.BytesIO(audio)
    stream.name = filename
    result = client.speech_to_text.transcribe(
        file=stream,
        model=STT_MODEL,
        mode=mode,
        **({"language_code": language_code} if language_code else {}),
    )
    transcript = getattr(result, "transcript", "") or ""
    if not transcript.strip():
        raise HTTPException(status_code=422, detail="Saaras did not detect speech in this recording.")
    return {"model": STT_MODEL, "transcript": transcript, "language_code": getattr(result, "language_code", language_code)}


def _synthesize(client: SarvamAI, text: str, language_code: str, speaker: str | None = None) -> bytes:
    result = client.text_to_speech.convert(
        text=text,
        language_code=language_code,
        model=TTS_MODEL,
        speaker=speaker or TTS_SPEAKER,
        output_audio_codec="wav",
    )
    encoded = (getattr(result, "audios", None) or [None])[0]
    if not encoded:
        raise HTTPException(status_code=502, detail="Bulbul returned no audio.")
    try:
        return base64.b64decode(encoded, validate=True)
    except Exception:
        raise HTTPException(status_code=502, detail="Bulbul returned invalid WAV audio.") from None


def _plan(client: SarvamAI, request: PlanRequest) -> PlannedAction:
    nodes_json = json.dumps(request.ui_nodes, ensure_ascii=False, separators=(",", ":"))
    history_json = json.dumps(request.step_history[-6:], ensure_ascii=False, separators=(",", ":"))
    if len(nodes_json) > 150_000 or len(history_json) > 24_000:
        raise HTTPException(status_code=413, detail="The screen snapshot or step history is too large.")
    system = (
        "You are Ollie, a cautious Android accessibility helper. Return exactly one object matching the supplied JSON schema. "
        "Use only node IDs, labels, and app packages present in the input. Never invent a target, package, or input. "
        "Do not execute actions. Mark requires_confirmation true and use ask_confirmation before a message send, form submit, "
        "payment, OTP/verification-code step, delete, removal, or cancellation. Use ask_confirmation for ambiguity or missing UI. "
        "Use the user’s language for spoken_reply. Keep reasoning_short brief. A normal next UI operation should be one action. "
        "For a sensitive operation that has a clear visible control, return that exact action with requires_confirmation=true "
        "so Ollie can show it and wait for the user; use ask_confirmation only when the exact action is still ambiguous."
    )
    user = json.dumps(
        {
            "goal": request.goal,
            "language_code": request.language_code,
            "current_package": request.current_package,
            "ui_nodes": request.ui_nodes,
            "step_history": request.step_history[-6:],
        },
        ensure_ascii=False,
    )
    response = client.chat.completions_v2(
        model=LLM_MODEL,
        messages=[{"role": "system", "content": system}, {"role": "user", "content": user}],
        response_format={
            "type": "json_schema",
            "json_schema": {"name": "ollie_next_action", "strict": True, "schema": PLAN_JSON_SCHEMA},
        },
        max_tokens=1000,
    )
    return _safe_plan(_get_message_content(response), request.goal, request.current_package)


app = FastAPI(title="Ollie Backend Proxy", version="0.2.0")
configured_origins = [
    item.strip()
    for item in os.getenv("ALLOWED_ORIGINS", "https://ollie.nikhilraikwar.me,http://localhost:5173,http://127.0.0.1:5173").split(",")
    if item.strip()
]
app.add_middleware(
    CORSMiddleware,
    allow_origins=configured_origins,
    allow_origin_regex=r"^https?://(?:localhost|127\.0\.0\.1)(?::\d+)?$",
    allow_credentials=False,
    allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["Content-Type", "Authorization"],
)


@app.get("/health")
def health() -> dict[str, Any]:
    return {
        "status": "ok",
        "service": "ollie-backend",
        "sarvam_configured": bool(os.getenv("SARVAM_API_KEY", "").strip()),
        "models": {"stt": STT_MODEL, "planner": LLM_MODEL, "tts": TTS_MODEL, "document_ai": "sarvam-vision-v1"},
    }


@app.post("/api/stt")
def speech_to_text(
    file: UploadFile = File(...),
    mode: str = Form(default=STT_MODE),
    language_code: str | None = Form(default=None),
) -> dict[str, Any]:
    allowed_modes = {"transcribe", "translate", "verbatim", "translit", "codemix"}
    allowed_extensions = {".wav", ".m4a", ".3gp", ".webm", ".ogg"}
    if Path(file.filename or "audio.wav").suffix.lower() not in allowed_extensions:
        raise HTTPException(status_code=415, detail="Upload WAV, M4A, 3GP, WebM, or OGG audio.")
    if mode not in allowed_modes:
        raise HTTPException(status_code=422, detail="Unsupported Saaras output mode.")
    audio = file.file.read(MAX_UPLOAD_BYTES + 1)
    if len(audio) > MAX_UPLOAD_BYTES:
        raise HTTPException(status_code=413, detail="Audio must be 10 MiB or smaller.")
    if not audio:
        raise HTTPException(status_code=422, detail="The uploaded audio is empty.")
    try:
        return _transcribe(sarvam_client(), audio, Path(file.filename or "audio.wav").name, mode, language_code)
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=502, detail="Saaras speech recognition failed. Check the audio format, key, and credits.") from None


@app.post("/api/plan", response_model=PlanResponse)
def plan_next_action(request: PlanRequest) -> PlanResponse:
    try:
        plan = _plan(sarvam_client(), request)
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=502, detail="Sarvam 105B planning failed. Check the model, key, and credits.") from None
    return PlanResponse(model=LLM_MODEL, **plan.model_dump())


@app.post("/api/tts")
def text_to_speech(request: TTSRequest) -> Response:
    try:
        audio = _synthesize(sarvam_client(), request.text, request.language_code, request.speaker)
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=502, detail="Bulbul speech synthesis failed. Check the language, speaker, key, and credits.") from None
    return Response(content=audio, media_type="audio/wav", headers={"X-Ollie-Model": TTS_MODEL, "X-Audio-Codec": "wav"})


@app.post("/api/doc", response_model=DocumentResponse)
def explain_document(
    file: UploadFile = File(...),
    language_code: str = Form(default=DEFAULT_LANGUAGE),
) -> DocumentResponse:
    filename = Path(file.filename or "document.pdf").name
    content_type = file.content_type or "application/octet-stream"
    if Path(filename).suffix.lower() not in {".pdf", ".png", ".jpg", ".jpeg"}:
        raise HTTPException(status_code=415, detail="Upload a PDF, PNG, or JPEG file.")
    data = file.file.read(MAX_UPLOAD_BYTES + 1)
    if len(data) > MAX_UPLOAD_BYTES:
        raise HTTPException(status_code=413, detail="Document must be 10 MiB or smaller.")
    if not data:
        raise HTTPException(status_code=422, detail="The uploaded document is empty.")

    try:
        client = sarvam_client()
        job = client.doc_ai.parse(file=[(filename, io.BytesIO(data), content_type)], language=language_code, output_format="md")
        job_id = str(job.job_id)
        deadline = time.monotonic() + 150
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
            candidates = [
                name for name in archive.namelist()
                if not name.endswith("/") and name.lower().endswith((".md", ".html", ".json")) and "manifest" not in name.lower()
            ]
            if not candidates:
                raise HTTPException(status_code=502, detail="Document AI returned no readable text.")
            extracted = archive.read(candidates[0]).decode("utf-8", errors="replace")[:45_000]
        result = client.chat.completions_v2(
            model=LLM_MODEL,
            messages=[
                {
                    "role": "system",
                    "content": (
                        "Explain a bill, form, or notice in plain, friendly language in the requested language. "
                        "Use only facts visible in the document. If a date or amount is absent or unclear, return null. "
                        "Summarize any important deadline and a practical next step. Return concise structured fields."
                    ),
                },
                {"role": "user", "content": json.dumps({"language_code": language_code, "document_markdown": extracted}, ensure_ascii=False)},
            ],
            response_format={"type": "json_schema", "json_schema": {"name": "ollie_document_summary", "strict": True, "schema": DOC_JSON_SCHEMA}},
            max_tokens=1200,
        )
        summary = json.loads(_get_message_content(result))
        parsed = DocumentResponse.model_validate({"model": LLM_MODEL, "language_code": language_code, "job_id": job_id, **summary})
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=502, detail="Document AI processing failed. Check the file format, key, and credits.") from None
    return parsed


@app.post("/api/voice-step")
def voice_step(
    file: UploadFile = File(...),
    ui_nodes: str = Form(default="[]"),
    current_package: str | None = Form(default=None),
    language_code: str = Form(default=DEFAULT_LANGUAGE),
    step_history: str = Form(default="[]"),
) -> dict[str, Any]:
    allowed_extensions = {".wav", ".m4a", ".3gp", ".webm", ".ogg"}
    if Path(file.filename or "audio.wav").suffix.lower() not in allowed_extensions:
        raise HTTPException(status_code=415, detail="Upload WAV, M4A, 3GP, WebM, or OGG audio.")
    audio = file.file.read(MAX_UPLOAD_BYTES + 1)
    if len(audio) > MAX_UPLOAD_BYTES:
        raise HTTPException(status_code=413, detail="Audio must be 10 MiB or smaller.")
    if not audio:
        raise HTTPException(status_code=422, detail="The uploaded audio is empty.")
    try:
        nodes = json.loads(ui_nodes)
        history = json.loads(step_history)
        if not isinstance(nodes, (list, dict)) or not isinstance(history, list):
            raise ValueError("UI snapshot and step history must be JSON arrays or objects")
        client = sarvam_client()
        transcript = _transcribe(client, audio, Path(file.filename or "audio.wav").name, STT_MODE, language_code)
        planned = _plan(client, PlanRequest(goal=transcript["transcript"], language_code=language_code, current_package=current_package, ui_nodes=nodes, step_history=history))
        spoken = planned.spoken_reply
        spoken_audio = _synthesize(client, spoken, language_code)
        return {
            "transcript": transcript["transcript"],
            "language_code": transcript["language_code"],
            "plan": {"model": LLM_MODEL, **planned.model_dump()},
            "audio_base64_wav": base64.b64encode(spoken_audio).decode("ascii"),
        }
    except HTTPException:
        raise
    except (ValueError, json.JSONDecodeError):
        raise HTTPException(status_code=422, detail="ui_nodes and step_history must contain valid JSON.") from None
    except Exception:
        raise HTTPException(status_code=502, detail="Ollie’s voice step failed. Check the audio, key, and credits.") from None

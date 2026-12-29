from __future__ import annotations

import base64
import io
import logging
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
from .feedback import router as feedback_router
from .goal_planner import GoalPlan, GoalRequest, plan_goal, Turn
from .limits import CreditLimits, SITE, LOCAL, validate_audio
from sarvamai import SarvamAI
from sarvamai.environment import SarvamAIEnvironment

ROOT = Path(__file__).resolve().parents[2]
load_dotenv(ROOT / ".env")

STT_MODEL = os.getenv("SARVAM_STT_MODEL", "saaras:v4")
STT_MODE = os.getenv("SARVAM_STT_MODE", "codemix")
LLM_MODEL = "sarvam-105b-conversations"
TTS_MODEL = os.getenv("SARVAM_TTS_MODEL", "bulbul:v4-flash")
TTS_SPEAKER = os.getenv("SARVAM_TTS_SPEAKER", "shubh_enhi_ads") or "shubh_enhi_ads"
TTS_LANGUAGES = {"bn-IN", "en-IN", "gu-IN", "hi-IN", "kn-IN", "ml-IN", "mr-IN", "od-IN", "pa-IN", "ta-IN", "te-IN"}
REGISTER_NAMES = {"casual_hinglish", "warm_hindi", "polite_regional", "english_indian"}
DEFAULT_LANGUAGE = os.getenv("OLLIE_DEFAULT_LANGUAGE", "hi-IN")
API_BASE_URL = os.getenv("SARVAM_API_BASE_URL", "https://api.sarvam.ai")
MAX_UPLOAD_BYTES = 10 * 1024 * 1024
logger = logging.getLogger("uvicorn.error")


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
    BACK = "back"
    OPEN_APP = "open_app"
    OPEN_URL = "open_url"
    SEARCH_YOUTUBE = "search_youtube"
    WEB_SEARCH = "web_search"
    ASK_CONFIRMATION = "ask_confirmation"
    DONE = "done"
    FAILED = "failed"
    NEEDS_USER = "needs_user"


class PlanRequest(BaseModel):
    guide_mode: bool = False
    model_config = ConfigDict(extra="ignore")

    goal: str = Field(default="", max_length=2000)
    language_code: str = Field(default=DEFAULT_LANGUAGE, max_length=16)
    language_style: str = Field(default="natural", max_length=32)
    current_package: str | None = Field(default=None, max_length=240)
    ui_nodes: list[Any] | dict[str, Any] = Field(default_factory=list)
    step_history: list[Any] = Field(default_factory=list)
    goal_state: dict[str, Any] | None = None
    generation_id: int = 0
    # Accept the Day 1 contract too so older local clients keep working.
    spoken_goal: str | None = Field(default=None, max_length=2000)
    accessibility_tree: dict[str, Any] | list[Any] | None = None

    @model_validator(mode="after")
    def normalize_legacy_fields(self) -> "PlanRequest":
        if not self.goal and self.spoken_goal:
            self.goal = self.spoken_goal
        if not self.goal:
            raise ValueError("goal is required")
        self.goal = normalize_noisy_transcript(self.goal)
        if self.goal_state and "turns" in self.goal_state:
            turns = self.goal_state["turns"]
            if not isinstance(turns, list) or len(turns) > 4:
                raise ValueError("Invalid turn history")
            self.goal_state["turns"] = [Turn.model_validate(t).model_dump() for t in turns]
        if not self.ui_nodes and self.accessibility_tree is not None:
            tree = self.accessibility_tree
            self.ui_nodes = tree.get("nodes", tree) if isinstance(tree, dict) else tree
            if isinstance(tree, dict) and not self.current_package:
                self.current_package = str(tree.get("package") or "") or None
        return self


class PlannedAction(BaseModel):
    action: NextAction
    is_terminal: bool = False
    answer_only: bool = False
    target_node_id: str | None = None
    target_text: str | None = None
    target_bounds: list[int] | None = None
    input_text: str | None = None
    direction: str | None = None
    package_name: str | None = None
    url: str | None = None
    query: str | None = None
    auto_play_first: bool = False
    submit_search: bool = False
    requires_confirmation: bool = False
    spoken_reply: str
    reasoning_short: str


class PlanResponse(PlannedAction):
    model: str


class TTSRequest(BaseModel):
    text: str = Field(min_length=1, max_length=2500)
    language_code: str = Field(default=DEFAULT_LANGUAGE, max_length=16)
    speaker: str | None = None


class TranslateRequest(BaseModel):
    text: str = Field(min_length=1, max_length=1000)
    language_code: str


def detect_register(text: str, detected: str | None = None) -> tuple[str, str]:
    scripts = (
        (r"[\u0b80-\u0bff]", "ta-IN"), (r"[\u0c00-\u0c7f]", "te-IN"),
        (r"[\u0980-\u09ff]", "bn-IN"), (r"[\u0a80-\u0aff]", "gu-IN"),
        (r"[\u0c80-\u0cff]", "kn-IN"), (r"[\u0d00-\u0d7f]", "ml-IN"),
        (r"[\u0a00-\u0a7f]", "pa-IN"), (r"[\u0b00-\u0b7f]", "od-IN"),
    )
    code = next((lang for pattern, lang in scripts if re.search(pattern, text)), None)
    hindi_script = bool(re.search(r"[\u0900-\u097f]", text))
    if hindi_script:
        code = detected if detected in {"hi-IN", "mr-IN"} else "hi-IN"
    mixed = bool(re.search(
        r"\b(?:bhai|yaar|khol(?:o|na)?|kar(?:o|na)?|krdo|dikhao|dikhana|pe|par|mein|me|mujhe|chalao|dhundho|band|bnd|chalu)\b",
        text, re.I,
    ))
    # Saaras is asked for automatic detection on every turn. Preserve a valid
    # regional result, while using transcript cues to recover Roman Hinglish.
    if code is None:
        code = "hi-IN" if mixed else detected if detected in TTS_LANGUAGES else _roman_language_hint(text) or "en-IN"
    if code == "hi-IN" and mixed:
        return code, "casual_hinglish"
    if code == "hi-IN":
        return code, "warm_hindi"
    return code, "english_indian" if code == "en-IN" else "polite_regional"


def normalize_noisy_transcript(text: str) -> str:
    """Repair frequent phonetic STT slips while preserving the whole request."""
    value = re.sub(r"\s+", " ", text.strip())
    value = re.sub(r"(?i)\bsteing\b", "setting", value)
    value = re.sub(r"(?i)\bsettings?me\b", "setting me", value)
    value = re.sub(r"(?i)\bwifi(?=(?:bnd|band|chalu|off|on|kr|kar))", "wifi ", value)
    value = re.sub(r"(?i)\bbnd(?=\s*(?:kr|kar))", "band", value)
    value = re.sub(r"(?i)\bkrdo\b", "kar do", value)
    value = re.sub(r"(?i)\bkr(?:o)?\b", "karo", value)
    value = re.sub(r"(?i)\bband(?=\s*(?:kr|kar))", "band ", value)
    value = re.sub(r"(?i)\bchalu(?=\s*(?:kr|kar))", "chalu ", value)
    # A dictated email domain is only repaired in an address, never as prose.
    value = re.sub(r"(?i)(?<=@)gmailcom\b", "gmail.com", value)
    return re.sub(r"\s+", " ", value).strip()


def _roman_language_hint(text: str) -> str | None:
    cues = (
        ("ta-IN", r"\b(?:enna|eppadi|enga|thedu|kaami|sollu|pannu|thir|venum)\b"),
        ("te-IN", r"\b(?:nenu|ekkada|ela|cheppu|chupinchu|veduku|teruvu|pettu|kavali)\b"),
        ("mr-IN", r"\b(?:kuthe|sanga|dakhva|shodha|majha|mala|karaycha|karayche)\b"),
        ("bn-IN", r"\b(?:kothay|bolun|dekhao|khuj|chai|korbo)\b"),
        ("gu-IN", r"\b(?:kyaare|kya|batavo|shodho|karvu|mane)\b"),
        ("kn-IN", r"\b(?:hege|elli|torisu|heli|huduku|maadi)\b"),
        ("ml-IN", r"\b(?:evide|engane|parayu|kaanikk|thirayu|venam)\b"),
        ("pa-IN", r"\b(?:kithe|dikhao|dasso|labho|karna|kholo)\b"),
        ("od-IN", r"\b(?:kouthi|kemiti|kahiba|dekha|khoja)\b"),
    )
    return next((code for code, pattern in cues if re.search(pattern, text, re.I)), None)


def is_show_me_goal(text: str) -> bool:
    return bool(re.search(
        r"\b(?:show\s+me|guide\s+me|walk\s+me\s+through|mujhe\s+(?:samjhao|samjha\s+do|dikhao)|"
        r"kaise\s+(?:kare|karu|karna)|batao\s+steps?|step\s+by\s+step|dikhao(?:\s+kahan)?)\b|"
        r"मुझे\s*(?:समझाओ|समझा\s*दो|दिखाओ)|कैसे\s*(?:करें|करूँ|करना)|बताओ\s*स्टेप|दिखाओ\s*कहाँ|"
        r"எப்படி\s*(?:செய்வது|செய்ய)|வழி\s*காட்டு|படிப்படியாக|"
        r"ఎలా\s*(?:చేయాలి|చేయాలో)|చూపించు|దశలవారీగా|"
        r"कसं\s*(?:करायचं|करायचे)|समजावून\s*सांगा|"
        r"কীভাবে\s*করব|ধাপে\s*ধাপে|"
        r"કેવી\s*રીતે\s*કરવું|સમજાવો|"
        r"ಹೇಗೆ\s*ಮಾಡುವುದು|ಹಂತ\s*ಹಂತವಾಗಿ|"
        r"എങ്ങനെ\s*ചെയ്യാം|ഘട്ടം\s*ഘട്ടമായി|"
        r"ਕਿਵੇਂ\s*(?:ਕਰਨਾ|ਕਰੀਏ)|ਸਮਝਾਓ|"
        r"କେମିତି\s*କରିବେ|ବୁଝାଇଦିଅ",
        text, re.I,
    ))


def translate_english(client: SarvamAI, text: str, language_code: str) -> str:
    if language_code not in TTS_LANGUAGES:
        raise ValueError("Unsupported language")
    if language_code == "en-IN":
        return text
    response = client.text.translate(input=text[:1000], source_language_code="en-IN",
                                     target_language_code=language_code, model="mayura:v1", mode="formal")
    return str(response.translated_text)


def finalize_plan(plan: PlannedAction, request: PlanRequest) -> PlannedAction:
    action = plan.action
    goal = request.goal
    # Model-proposed completion is not evidence. Only the client observes postconditions.
    plan.answer_only = False
    if action == NextAction.DONE:
        answer = (not request.guide_mode and _is_explanatory_question(goal) and not is_show_me_goal(goal)) or goal.startswith("Read this screen aloud")
        last = request.step_history[-1] if request.step_history else {}
        if answer:
            plan.answer_only = True
        elif not (isinstance(last, dict) and last.get("verified") is True and last.get("goal_met") is True):
            return PlannedAction(action=NextAction.NEEDS_USER, spoken_reply="I couldn't verify the result. Check the screen and say try again.",
                                 reasoning_short="No verified end state.")
    if action in {NextAction.FAILED, NextAction.NEEDS_USER}:
        plan.is_terminal = False
        plan.requires_confirmation = False
        return plan
    follow_up = bool(re.search(r"\b(?:then|after|and|aur|phir|jaakar|jaake|search|find|play|type)\b|और|फिर|ढूंढ|चलाओ", goal, re.I))
    if action == NextAction.TAP and _is_files_package(request.current_package):
        query = _file_search_query(goal)
        if query:
            match = _file_search_result_action(query, request.ui_nodes, request.language_code,
                                               request.language_style, request.step_history)
            plan.is_terminal = bool(match and match.action == NextAction.TAP and match.target_node_id
                                    and match.target_node_id == plan.target_node_id
                                    and _file_search_submitted(query, request.step_history))
            return plan
    if action == NextAction.TAP and not plan.requires_confirmation:
        # A specific destination can finish navigation only if Android observes
        # the requested title/selection. Do not let an arbitrary model tap end it.
        label = (plan.target_text or "").strip().casefold()
        clean = goal.strip(" .!?।").casefold()
        plan.is_terminal = bool(label and re.fullmatch(
            r"(?:please )?(?:open|select|switch to|go to|tap)(?: the)? " + re.escape(label) + r"(?: tab| page| section)?",
            clean,
        ))
        return plan
    if action == NextAction.TAP and plan.is_terminal and plan.requires_confirmation:
        return plan
    if action == NextAction.OPEN_APP:
        plan.is_terminal = bool(_explicit_app_name(goal) and not follow_up and not _file_search_query(goal))
    elif action in {NextAction.OPEN_URL, NextAction.WEB_SEARCH, NextAction.SEARCH_YOUTUBE}:
        plan.is_terminal = not follow_up or action == NextAction.SEARCH_YOUTUBE or action == NextAction.WEB_SEARCH
    else:
        plan.is_terminal = action in {NextAction.DONE, NextAction.ASK_CONFIRMATION}
    return plan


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
    r"\b(send|sending|post|submit|pay|payments?|upi|transfer|checkout|buy|purchase|place order|"
    r"otp|verification code|(?:enter|type|submit) code|verify|delete|remove|cancel)\b|"
    r"\b(bhej(?:o|na)?|jamaa? karo|bhugtaan karo|kharid(?:o|na)?|mita(?:o|na)?|hata(?:o|na)?|radd karo)\b|"
    r"मैसेज|संदेश|भेज|पोस्ट|जमा|सबमिट|भुगतान|पैसे|पेमेंट|ट्रांसफर|खरीद|ओटीपी|कोड|मिटा|हटाओ|रद्द|"
    r"செய்தி|அனுப்பு|செலுத்து|பணம்|கட்டணம்|பரிமாற்ற|வாங்கு|நீக்கு|ரத்து|"
    r"సందేశం|పంపు|చెల్లింపు|డబ్బు|ఓటీపీ|కోడ్|తొలగించు|రద్దు|"
    r"ಕಳುಹಿಸು|ಪಾವತಿ|ಹಣ|ಒಟಿಪಿ|ಅಳಿಸು|ರದ್ದು|বার্তা|পাঠাও|পেমেন্ট|টাকা|ওটিপি|মুছ|বাতিল|"
    r"સંદેશ|મોકલો|ચુકવણી|પૈસા|ઓટીપી|કાઢી|રદ|പണമടയ്ക്ക|പണം|ഒടിപി|നീക്കം|റദ്ദ|"
    r"ਸੁਨੇਹਾ|ਭੇਜੋ|ਭੁਗਤਾਨ|ਪੈਸੇ|ਓਟੀਪੀ|ਮਿਟਾਓ|ਰੱਦ|ବାର୍ତ୍ତା|ପଠାଅ|ଦେୟ|ଟଙ୍କା|ଓଟିପି|"
    r"پیغام|بھیج|ادائیگی|رقم|او ٹی پی|حذف|منسوخ",
    re.IGNORECASE,
)

CALL_INTENT = re.compile(
    r"\b(?:call|calling|dial|phone call|make a call|voice call|audio call|video call|call kar(?:o|na)?|"
    r"phone (?:kar(?:o|na)?|laga(?:o|na)?|lagwa(?:o|do|na)?)|baat karwa(?:o|na)?)\b|"
    r"कॉल|फोन\s*(?:कर|लग)|அழை|கால்\s*செய்|కాల్\s*చేయి|ಕರೆ\s*ಮಾಡ|કૉલ\s*કરો|কল\s*কর|ਕਾਲ\s*ਕਰ|କଲ୍\s*କର",
    re.IGNORECASE,
)
CALL_CONTROL = re.compile(
    r"\b(?:call|voice call|video call|audio call|dial|phone)\b|कॉल|फोन|அழை|கால்|కాల్|ಕರೆ|કૉલ|কল|ਕਾਲ|କଲ୍",
    re.IGNORECASE,
)


def _is_call_request(goal: str) -> bool:
    return bool(CALL_INTENT.search(goal))


def _call_target_label(plan: PlannedAction, ui_nodes: list[Any] | dict[str, Any] | None) -> str:
    nodes = ui_nodes if isinstance(ui_nodes, list) else (ui_nodes or {}).get("nodes", [])
    if not isinstance(nodes, list):
        nodes = []
    target_id = plan.target_node_id or ""
    target_text = (plan.target_text or "").strip().lower()
    for node in nodes:
        if not isinstance(node, dict):
            continue
        label = " ".join(str(node.get(key, "")) for key in ("text", "contentDescription", "hint", "id"))
        if (target_id and str(node.get("id") or "") == target_id) or (target_text and target_text in label.lower()):
            return label
    return plan.target_text or ""


def _call_confirmation_text(language_code: str, language_style: str) -> str:
    if language_code == "hi-IN" and language_style in {"code_mixed", "casual_hinglish"}:
        return "Call button mil gaya. Screen par contact name check karke confirm karo, phir call lagegi."
    replies = {
        "en-IN": "I found the call button. Check the contact name on screen, then confirm to place the call.",
        "hi-IN": "कॉल बटन मिल गया। स्क्रीन पर संपर्क का नाम जाँचें, फिर कॉल करने की पुष्टि करें।",
        "ta-IN": "அழைப்பு பொத்தான் கிடைத்தது. திரையில் உள்ள தொடர்பின் பெயரைச் சரிபார்த்து, அழைப்பை உறுதிப்படுத்துங்கள்.",
        "te-IN": "కాల్ బటన్ దొరికింది. స్క్రీన్‌పై ఉన్న కాంటాక్ట్ పేరును చూసి, కాల్ చేయడానికి నిర్ధారించండి.",
        "mr-IN": "कॉल बटण सापडले. स्क्रीनवरील संपर्काचे नाव तपासून कॉलची पुष्टी करा.",
        "bn-IN": "কলের বোতামটি পেয়েছি। স্ক্রিনে যোগাযোগের নাম দেখে কল করার অনুমতি দিন।",
        "gu-IN": "કૉલ બટન મળ્યું. સ્ક્રીન પર સંપર્કનું નામ જોઈને કૉલ કરવાની પુષ્ટિ કરો.",
        "kn-IN": "ಕರೆ ಬಟನ್ ಸಿಕ್ಕಿದೆ. ಪರದೆಯಲ್ಲಿರುವ ಸಂಪರ್ಕದ ಹೆಸರನ್ನು ನೋಡಿ, ಕರೆ ಮಾಡಲು ದೃಢೀಕರಿಸಿ.",
        "ml-IN": "കോൾ ബട്ടൺ കണ്ടെത്തി. സ്ക്രീനിലെ കോൺടാക്റ്റിന്റെ പേര് പരിശോധിച്ച് കോൾ സ്ഥിരീകരിക്കുക.",
        "pa-IN": "ਕਾਲ ਬਟਨ ਮਿਲ ਗਿਆ। ਸਕ੍ਰੀਨ ਉੱਤੇ ਸੰਪਰਕ ਦਾ ਨਾਮ ਵੇਖ ਕੇ ਕਾਲ ਦੀ ਪੁਸ਼ਟੀ ਕਰੋ।",
        "od-IN": "କଲ୍ ବଟନ୍ ମିଳିଲା। ସ୍କ୍ରିନରେ ଥିବା ସମ୍ପର୍କର ନାମ ଦେଖି କଲ୍ ନିଶ୍ଚିତ କରନ୍ତୁ।",
    }
    return replies.get(language_code, replies["en-IN"])


def _call_recovery_text(language_code: str, language_style: str, app_name: str) -> str:
    if language_code == "hi-IN" and language_style in {"code_mixed", "casual_hinglish"}:
        return f"Main {app_name} mein hi hoon. Contact ka exact naam bolo ya screen par select karo."
    replies = {
        "en-IN": f"I stayed in {app_name}. Please say the contact’s exact name or select it on screen.",
        "hi-IN": f"मैं {app_name} में ही हूँ। संपर्क का सही नाम बताइए या स्क्रीन पर चुनिए।",
        "ta-IN": f"நான் {app_name} செயலியிலேயே இருக்கிறேன். தொடர்பின் சரியான பெயரைச் சொல்லுங்கள் அல்லது திரையில் தேர்ந்தெடுங்கள்.",
        "te-IN": f"నేను {app_name}లోనే ఉన్నాను. కాంటాక్ట్ పూర్తి పేరును చెప్పండి లేదా స్క్రీన్‌పై ఎంచుకోండి.",
        "mr-IN": f"मी {app_name} मध्येच आहे. संपर्काचे अचूक नाव सांगा किंवा स्क्रीनवर निवडा.",
        "bn-IN": f"আমি {app_name} অ্যাপেই আছি। যোগাযোগের সঠিক নাম বলুন বা স্ক্রিনে বেছে নিন।",
        "gu-IN": f"હું {app_name}માં જ છું. સંપર્કનું સાચું નામ કહો અથવા સ્ક્રીન પર પસંદ કરો.",
        "kn-IN": f"ನಾನು {app_name}ನಲ್ಲೇ ಇದ್ದೇನೆ. ಸಂಪರ್ಕದ ನಿಖರ ಹೆಸರನ್ನು ಹೇಳಿ ಅಥವಾ ಪರದೆಯಲ್ಲಿ ಆಯ್ಕೆಮಾಡಿ.",
        "ml-IN": f"ഞാൻ {app_name} ആപ്പിൽ തന്നെയുണ്ട്. കോൺടാക്റ്റിന്റെ കൃത്യമായ പേര് പറയുക അല്ലെങ്കിൽ സ്ക്രീനിൽ തിരഞ്ഞെടുക്കുക.",
        "pa-IN": f"ਮੈਂ {app_name} ਵਿੱਚ ਹੀ ਹਾਂ। ਸੰਪਰਕ ਦਾ ਸਹੀ ਨਾਮ ਦੱਸੋ ਜਾਂ ਸਕ੍ਰੀਨ ਉੱਤੇ ਚੁਣੋ।",
        "od-IN": f"ମୁଁ {app_name}ରେ ହିଁ ଅଛି। ସମ୍ପର୍କର ସଠିକ୍ ନାମ କୁହନ୍ତୁ କିମ୍ବା ସ୍କ୍ରିନରେ ବାଛନ୍ତୁ।",
    }
    return replies.get(language_code, replies["en-IN"])

EXPLANATORY_QUESTION = re.compile(
    r"(?:\b(?:how (?:do|can|to)|what is|where (?:do|can)|why does|steps to|explain how)\b|"
    r"\b(?:kaise|kya hai|kahan|kyun|kyon)\b|"
    r"(?:कैसे|क्या है|कहाँ|क्यों|किस तरह|किस तरह से)|"
    r"(?:எப்படி|என்ன|எங்கே|ఎలా|ఏమిటి|ఎక్కడ|ಹೇಗೆ|ಏನು|ಎಲ್ಲಿ|কীভাবে|কি|কোথায়|"
    r"કેવી રીતે|શું|ક્યાં|എങ്ങനെ|എന്ത്|എവിടെ|ਕਿਵੇਂ|ਕੀ|ਕਿੱਥੇ|କିପରି|କଣ|କେଉଁଠି|"
    r"کیسے|کیا|کہاں))",
    re.IGNORECASE,
)


def _is_explanatory_question(goal: str) -> bool:
    return bool(EXPLANATORY_QUESTION.search(goal.strip()))

PLAN_JSON_SCHEMA = {
    "type": "object",
    "additionalProperties": False,
    "properties": {
        "action": {"type": "string", "enum": [item.value for item in NextAction]},
        "is_terminal": {"type": "boolean"},
        "target_node_id": {"type": ["string", "null"]},
        "target_text": {"type": ["string", "null"]},
        "target_bounds": {"type": ["array", "null"], "items": {"type": "integer"}, "minItems": 4, "maxItems": 4},
        "input_text": {"type": ["string", "null"]},
        "direction": {"type": ["string", "null"], "enum": ["up", "down", "left", "right", None]},
        "package_name": {"type": ["string", "null"]},
        "url": {"type": ["string", "null"]},
        "query": {"type": ["string", "null"]},
        "auto_play_first": {"type": "boolean"},
        "submit_search": {"type": "boolean"},
        "requires_confirmation": {"type": "boolean"},
        "spoken_reply": {"type": "string"},
        "reasoning_short": {"type": "string"},
    },
    "required": [
        "action", "is_terminal", "target_node_id", "target_text", "target_bounds", "input_text", "direction",
        "package_name", "url", "query", "auto_play_first", "submit_search", "requires_confirmation", "spoken_reply", "reasoning_short",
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
        "language_code": {"type": "string"},
    },
    "required": ["summary", "due_date", "amount", "key_points", "suggested_next_step", "spoken_summary", "language_code"],
}


def _get_message_content(response: Any) -> str:
    choices = getattr(response, "choices", None) or []
    if not choices:
        raise HTTPException(status_code=502, detail="Sarvam returned no model response.")
    content = getattr(getattr(choices[0], "message", None), "content", None)
    if not isinstance(content, str) or not content.strip():
        raise HTTPException(status_code=502, detail="Sarvam returned an empty model response.")
    return content


def _question_answer_fallback(language_code: str, language_style: str) -> str:
    answers = {
        "en-IN": "I’ll explain the steps directly. Open the relevant app and follow its on-screen prompts. I’ll pause before anything is sent, paid, or deleted.",
        "hi-IN": "मैं सीधे तरीका बताता हूँ। संबंधित ऐप खोलें और स्क्रीन पर दिए चरणों का पालन करें। भेजने, भुगतान या हटाने से पहले मैं रुकूँगा।",
        "bn-IN": "আমি সরাসরি ধাপগুলো বলছি। সংশ্লিষ্ট অ্যাপ খুলে পর্দায় দেখানো নির্দেশ মেনে চলুন। পাঠানো, পেমেন্ট বা মুছে ফেলার আগে আমি থামব।",
        "gu-IN": "હું સીધા પગલાં સમજાવું છું. સંબંધિત ઍપ ખોલો અને સ્ક્રીન પરની સૂચનાઓ અનુસરો. મોકલતા, ચુકવણી કરતા અથવા કાઢી નાખતા પહેલાં હું અટકીશ.",
        "kn-IN": "ನಾನು ನೇರವಾಗಿ ಹಂತಗಳನ್ನು ಹೇಳುತ್ತೇನೆ. ಸಂಬಂಧಿತ ಆ್ಯಪ್ ತೆರೆಯಿರಿ ಮತ್ತು ಪರದೆಯ ಸೂಚನೆಗಳನ್ನು ಅನುಸರಿಸಿ. ಕಳುಹಿಸುವ, ಪಾವತಿ ಮಾಡುವ ಅಥವಾ ಅಳಿಸುವ ಮೊದಲು ನಾನು ನಿಲ್ಲುತ್ತೇನೆ.",
        "ml-IN": "ഞാൻ ഘട്ടങ്ങൾ നേരിട്ട് പറയാം. ബന്ധപ്പെട്ട ആപ്പ് തുറന്ന് സ്ക്രീനിലെ നിർദ്ദേശങ്ങൾ പാലിക്കുക. അയയ്ക്കുന്നതിനോ പണമടയ്ക്കുന്നതിനോ നീക്കം ചെയ്യുന്നതിനോ മുമ്പ് ഞാൻ നിർത്തും.",
        "mr-IN": "मी थेट पायऱ्या सांगतो. संबंधित ॲप उघडा आणि स्क्रीनवरील सूचना पाळा. पाठवणे, पैसे देणे किंवा हटवणे यापूर्वी मी थांबेन.",
        "od-IN": "ମୁଁ ସିଧାସଳଖ ପଦକ୍ଷେପ କହୁଛି। ସମ୍ପୃକ୍ତ ଆପ୍ ଖୋଲି ସ୍କ୍ରିନର ନିର୍ଦ୍ଦେଶ ମାନନ୍ତୁ। ପଠାଇବା, ଟଙ୍କା ଦେବା କିମ୍ବା ହଟାଇବା ପୂର୍ବରୁ ମୁଁ ଅଟକିବି।",
        "pa-IN": "ਮੈਂ ਸਿੱਧੇ ਕਦਮ ਦੱਸਦਾ ਹਾਂ। ਸੰਬੰਧਿਤ ਐਪ ਖੋਲ੍ਹੋ ਅਤੇ ਸਕ੍ਰੀਨ ਉੱਤੇ ਦਿੱਤੀਆਂ ਹਦਾਇਤਾਂ ਮੰਨੋ। ਭੇਜਣ, ਭੁਗਤਾਨ ਜਾਂ ਮਿਟਾਉਣ ਤੋਂ ਪਹਿਲਾਂ ਮੈਂ ਰੁਕਾਂਗਾ।",
        "ta-IN": "நேரடியாக படிகளைச் சொல்கிறேன். தொடர்புடைய செயலியைத் திறந்து திரையில் உள்ள வழிமுறைகளைப் பின்பற்றுங்கள். அனுப்புதல், பணம் செலுத்துதல் அல்லது நீக்குவதற்கு முன் நான் நிறுத்துவேன்.",
        "te-IN": "నేను నేరుగా దశలు చెబుతాను. సంబంధిత యాప్ తెరిచి స్క్రీన్‌పై సూచనలు అనుసరించండి. పంపడం, చెల్లించడం లేదా తొలగించే ముందు నేను ఆగుతాను.",
    }
    if language_code == "hi-IN" and language_style in {"code_mixed", "casual_hinglish"}:
        return "Main seedhe steps bataata hoon. Relevant app kholiye aur screen par diye prompts follow kijiye. Message send, payment, ya delete karne se pehle main rukunga."
    return answers.get(language_code, answers["en-IN"])


def _sensitive_confirmation_text(language_code: str) -> str:
    messages = {
        "en-IN": "This step can send a message, submit a form, pay, use a verification code, or delete data. Please review it and confirm before I continue.",
        "hi-IN": "यह कदम संदेश भेज सकता है, फ़ॉर्म जमा कर सकता है, भुगतान कर सकता है, सत्यापन कोड इस्तेमाल कर सकता है या डेटा मिटा सकता है। आगे बढ़ने से पहले कृपया जाँचकर पुष्टि करें।",
        "bn-IN": "এই ধাপে বার্তা পাঠানো, ফর্ম জমা, পেমেন্ট, যাচাইকরণ কোড ব্যবহার বা তথ্য মুছে ফেলা হতে পারে। এগোনোর আগে দেখে নিশ্চিত করুন।",
        "gu-IN": "આ પગલામાં સંદેશ મોકલવો, ફોર્મ સબમિટ કરવું, ચુકવણી કરવી, ચકાસણી કોડ વાપરવો અથવા ડેટા કાઢી નાખવો થઈ શકે છે. આગળ વધતા પહેલાં તપાસીને પુષ્ટિ કરો.",
        "kn-IN": "ಈ ಹಂತದಲ್ಲಿ ಸಂದೇಶ ಕಳುಹಿಸುವುದು, ಫಾರ್ಮ್ ಸಲ್ಲಿಸುವುದು, ಪಾವತಿ ಮಾಡುವುದು, ಪರಿಶೀಲನಾ ಕೋಡ್ ಬಳಸುವುದು ಅಥವಾ ಡೇಟಾ ಅಳಿಸುವುದು ಇರಬಹುದು. ಮುಂದುವರಿಯುವ ಮೊದಲು ಪರಿಶೀಲಿಸಿ ದೃಢೀಕರಿಸಿ.",
        "ml-IN": "ഈ ഘട്ടത്തിൽ സന്ദേശം അയയ്ക്കുകയോ ഫോം സമർപ്പിക്കുകയോ പണമടയ്ക്കുകയോ സ്ഥിരീകരണ കോഡ് ഉപയോഗിക്കുകയോ ഡാറ്റ നീക്കുകയോ ചെയ്യാം. തുടരുന്നതിന് മുമ്പ് പരിശോധിച്ച് ഉറപ്പാക്കുക.",
        "mr-IN": "या पायरीत संदेश पाठवणे, फॉर्म जमा करणे, पैसे देणे, पडताळणी कोड वापरणे किंवा माहिती हटवणे असू शकते. पुढे जाण्यापूर्वी तपासून पुष्टी करा.",
        "od-IN": "ଏହି ପଦକ୍ଷେପରେ ବାର୍ତ୍ତା ପଠାଇବା, ଫର୍ମ ଦାଖଲ, ଦେୟ, ଯାଞ୍ଚ କୋଡ୍ ବ୍ୟବହାର କିମ୍ବା ତଥ୍ୟ ହଟାଇବା ହୋଇପାରେ। ଆଗକୁ ଯିବା ପୂର୍ବରୁ ଯାଞ୍ଚ କରି ନିଶ୍ଚିତ କରନ୍ତୁ।",
        "pa-IN": "ਇਸ ਕਦਮ ਵਿੱਚ ਸੁਨੇਹਾ ਭੇਜਣਾ, ਫਾਰਮ ਜਮ੍ਹਾਂ ਕਰਨਾ, ਭੁਗਤਾਨ, ਤਸਦੀਕ ਕੋਡ ਵਰਤਣਾ ਜਾਂ ਡਾਟਾ ਮਿਟਾਉਣਾ ਹੋ ਸਕਦਾ ਹੈ। ਅੱਗੇ ਜਾਣ ਤੋਂ ਪਹਿਲਾਂ ਜਾਂਚ ਕੇ ਪੁਸ਼ਟੀ ਕਰੋ।",
        "ta-IN": "இந்த படியில் செய்தி அனுப்புதல், படிவம் சமர்ப்பித்தல், பணம் செலுத்துதல், சரிபார்ப்பு குறியீடு பயன்படுத்துதல் அல்லது தரவை நீக்குதல் இருக்கலாம். தொடர்வதற்கு முன் சரிபார்த்து உறுதிப்படுத்துங்கள்.",
        "te-IN": "ఈ దశలో సందేశం పంపడం, ఫారమ్ సమర్పించడం, చెల్లింపు, ధృవీకరణ కోడ్ వాడడం లేదా డేటా తొలగించడం ఉండవచ్చు. కొనసాగించే ముందు చూసి నిర్ధారించండి.",
    }
    return messages.get(language_code, messages["en-IN"])


def _explicit_app_name(goal: str) -> str | None:
    if SENSITIVE_ACTION.search(goal):
        return None
    english = re.fullmatch(
        r"\s*(?:please\s+)?(?:open|launch|start)\s+(?:the\s+)?([A-Za-z0-9][A-Za-z0-9 .&_-]{0,59}?)\s*[.!?]*\s*",
        goal,
        re.IGNORECASE,
    )
    if english:
        name = re.sub(r"\s+app$", "", english.group(1).strip(), flags=re.IGNORECASE).strip()
        return name or None

    known_apps = (
        "YouTube", "WhatsApp", "Instagram", "Gmail", "Settings", "Chrome", "Calculator", "Camera", "Phone",
        "Messages", "DigiLocker", "Gallery", "Photos", "Files", "My Files", "Google Files", "Vivo File Manager",
    )
    lower_goal = goal.lower()
    launch_word = re.search(r"(?:khol de|khol do|kholo|kholna|chalao|खोल दो|खोलो|खोल|திற|తెరువు|ತೆರೆ|کھولو|খোলো|খুলুন|ખોલો|തുറക്കൂ|ਖੋਲ੍ਹੋ|उघडा|उघड)\s*[.!?]*\s*$", lower_goal)
    if not launch_word:
        return None
    for app_name in known_apps:
        if app_name.lower() in lower_goal:
            return app_name
    return None


def _explicit_url(goal: str) -> tuple[str, str | None] | None:
    if _is_explanatory_question(goal):
        return None
    domain = re.search(r"(?:https?://)?(?:www\.)?[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+(?::\d+)?(?:/[A-Za-z0-9._~:/?#\[\]@!$&'()*+,;=%-]*)?", goal)
    if not domain:
        return None
    if not re.search(r"\b(open|visit|go to|browse|karo|kholo|jao|kholo)\b|खोल|जाओ|देखो|பார்|తెరువు|திற", goal, re.IGNORECASE):
        return None
    url = domain.group(0).rstrip(".,!?)").strip()
    if not url.lower().startswith(("https://", "http://")):
        url = "https://" + url
    try:
        parsed = __import__("urllib.parse", fromlist=["urlsplit"]).urlsplit(url)
    except Exception:
        return None
    if parsed.scheme not in {"http", "https"} or not parsed.netloc:
        return None
    package = "com.android.chrome" if re.search(r"\bchrome\b", goal, re.IGNORECASE) else None
    return url, package


def _youtube_query(goal: str) -> tuple[str, bool] | None:
    if not re.search(r"\b(?:youtube|yt)\b|यूट्यूब", goal, re.IGNORECASE):
        return None
    play = re.search(
        r"\b(?:play|start|listen\s+to|lagao|chalao|bajao|चलाओ|लगाओ|बजाओ)\b\s+(?:the\s+)?(.+?)"
        r"(?=\s+(?:on|in|using)\s+(?:youtube|yt)\b|$)",
        goal,
        re.IGNORECASE,
    )
    if play:
        query = play.group(1).strip(" .,!?।\"'")
        if query and not re.fullmatch(r"(?:song|music|gaana|गाना)", query, re.IGNORECASE):
            return query[:180], True

    if not re.search(r"search|find|look for|dhundh|dhoondh|खोज|ढूंढ|தேடு|వెతుకు", goal, re.IGNORECASE):
        return None
    patterns = (
        r"(?:youtube|yt|यूट्यूब).*?\b(?:par|pe|on|for)\s+(.+?)\s+(?:search|find|dhundh|dhoondh)",
        r"(?:search|find)\s+(?:for\s+)?(?:on\s+)?(?:youtube|yt|यूट्यूब)\s+(.+)$",
    )
    for pattern in patterns:
        match = re.search(pattern, goal, re.IGNORECASE)
        if match:
            query = match.group(1).strip(" .,!?।\"'")
            if query:
                return query[:180], bool(re.search(r"\b(?:play|start|lagao|chalao|bajao)\b|चलाओ|लगाओ|बजाओ", goal, re.IGNORECASE))
    return None


def _web_search_query(goal: str) -> str | None:
    if not re.search(r"google|web search|search online|google pe|google par", goal, re.IGNORECASE):
        return None
    patterns = (
        r"(?:google|web)\s+(?:pe|par|search|for)\s+(.+)$",
        r"(?:search|find)\s+(?:the web|online|google)?\s*(?:for)?\s+(.+)$",
    )
    for pattern in patterns:
        match = re.search(pattern, goal, re.IGNORECASE)
        if match:
            query = match.group(1).strip(" .,!?।")
            if query and not re.fullmatch(r"(?:google|web|online)", query, re.IGNORECASE):
                return query[:180]
    return None


FILE_EXTENSION = r"pdf|docx?|xlsx?|pptx?|odf|ods|odp|txt|jpe?g|png"
FILE_SEARCH_VERB = re.compile(r"\b(?:find|search|look for|dhundh|dhundo|dhundho|dhoondh|dhoondo|dhoondho|khoj|khojo|ढूंढ|खोज|खोजो|தேடு|వెతుకు)\b|खोज|ढूंढ|शोध|தேடு|தேட|వెత|খুঁজ|অনুসন্ধান|সার্চ|શોધ|ಹುಡು|തിരയ|തിരയുക|ਖੋਜ|ਲੱਭ|ଖୋଜ", re.IGNORECASE)


def _file_search_reply(kind: str, value: str, language_code: str, language_style: str) -> str:
    if language_code == "hi-IN" and language_style in {"casual_hinglish", "code_mixed"}:
        phrases = {
            "searching": "Files mein {} search kar raha hoon.",
            "open_search": "{} ke liye Files search khol raha hoon.",
            "opened": "{} khol diya.",
            "no_search": "Files khuli hai, par Search nahi dikh raha. Search kholkar Ollie ko phir tap karo.",
            "no_result": "Files mein {} ka matching result nahi dikh raha.",
        }
    else:
        phrases = {
            "en-IN": ("Searching Files for {}.", "Opening Files search for {}.", "Opened {}.", "Files is open, but Search is not visible. Open Search and tap Ollie again.", "I searched Files for {}, but no matching result is visible yet."),
            "hi-IN": ("Files में {} खोज रहा हूँ।", "{} के लिए Files में खोज खोल रहा हूँ।", "{} खोल दिया।", "Files खुली है, लेकिन खोज दिखाई नहीं दे रही। खोज खोलकर Ollie को फिर टैप करें।", "Files में {} का कोई मेल खाता नतीजा दिखाई नहीं दे रहा।"),
            "ta-IN": ("Files இல் {} தேடுகிறேன்.", "{} க்கான Files தேடலைத் திறக்கிறேன்.", "{} திறந்துவிட்டேன்.", "Files திறந்துள்ளது; தேடல் தெரியவில்லை. தேடலைத் திறந்து Ollie-ஐ மீண்டும் தட்டுங்கள்.", "Files இல் {} பொருந்தும் முடிவு தெரியவில்லை."),
            "te-IN": ("Filesలో {} వెతుకుతున్నాను.", "{} కోసం Files శోధన తెరుస్తున్నాను.", "{} తెరిచాను.", "Files తెరిచి ఉంది, కానీ Search కనిపించడం లేదు. Search తెరిచి Ollieని మళ్లీ నొక్కండి.", "Filesలో {} సరిపోలే ఫలితం కనిపించలేదు."),
            "mr-IN": ("Files मध्ये {} शोधत आहे.", "{} साठी Files शोध उघडत आहे.", "{} उघडले.", "Files उघडले आहे, पण Search दिसत नाही. Search उघडून Ollie ला पुन्हा टॅप करा.", "Files मध्ये {} शी जुळणारा निकाल दिसत नाही."),
            "bn-IN": ("Files-এ {} খুঁজছি।", "{}-এর জন্য Files সার্চ খুলছি।", "{} খুলেছি।", "Files খোলা আছে, কিন্তু Search দেখা যাচ্ছে না। Search খুলে Ollie-কে আবার ট্যাপ করুন।", "Files-এ {}-এর সঙ্গে মেলে এমন ফল দেখা যাচ্ছে না।"),
            "gu-IN": ("Files માં {} શોધી રહ્યો છું.", "{} માટે Files શોધ ખોલું છું.", "{} ખોલ્યું.", "Files ખુલ્લી છે, પણ Search દેખાતું નથી. Search ખોલીને Ollie ને ફરી ટૅપ કરો.", "Files માં {} સાથે મેળ ખાતું પરિણામ દેખાતું નથી."),
            "kn-IN": ("Files ನಲ್ಲಿ {} ಹುಡುಕುತ್ತಿದ್ದೇನೆ.", "{} ಗಾಗಿ Files ಹುಡುಕಾಟ ತೆರೆಯುತ್ತಿದ್ದೇನೆ.", "{} ತೆರೆದಿದ್ದೇನೆ.", "Files ತೆರೆದಿದೆ, ಆದರೆ Search ಕಾಣುತ್ತಿಲ್ಲ. Search ತೆರೆದು Ollie ಅನ್ನು ಮತ್ತೆ ಟ್ಯಾಪ್ ಮಾಡಿ.", "Files ನಲ್ಲಿ {} ಹೊಂದುವ ಫಲಿತಾಂಶ ಕಾಣುತ್ತಿಲ್ಲ."),
            "ml-IN": ("Files-ൽ {} തിരയുന്നു.", "{}-നായി Files തിരച്ചിൽ തുറക്കുന്നു.", "{} തുറന്നു.", "Files തുറന്നിട്ടുണ്ട്, പക്ഷേ Search കാണുന്നില്ല. Search തുറന്ന് Ollie വീണ്ടും ടാപ്പ് ചെയ്യൂ.", "Files-ൽ {} പൊരുത്തമുള്ള ഫലം കാണുന്നില്ല."),
            "pa-IN": ("Files ਵਿੱਚ {} ਲੱਭ ਰਿਹਾ ਹਾਂ।", "{} ਲਈ Files ਦੀ ਖੋਜ ਖੋਲ੍ਹ ਰਿਹਾ ਹਾਂ।", "{} ਖੋਲ੍ਹ ਦਿੱਤਾ।", "Files ਖੁੱਲ੍ਹੀ ਹੈ, ਪਰ Search ਨਹੀਂ ਦਿੱਸਦਾ। Search ਖੋਲ੍ਹ ਕੇ Ollie ਨੂੰ ਫਿਰ ਟੈਪ ਕਰੋ।", "Files ਵਿੱਚ {} ਨਾਲ ਮਿਲਦਾ ਨਤੀਜਾ ਨਹੀਂ ਦਿੱਸਿਆ।"),
            "od-IN": ("Files ରେ {} ଖୋଜୁଛି।", "{} ପାଇଁ Files ର ସନ୍ଧାନ ଖୋଲୁଛି।", "{} ଖୋଲିଦେଲି।", "Files ଖୋଲା ଅଛି, କିନ୍ତୁ Search ଦେଖାଯାଉନାହିଁ। Search ଖୋଲି Ollie କୁ ପୁଣି ଟ୍ୟାପ୍ କରନ୍ତୁ।", "Files ରେ {} ସହ ମେଳ ଖାଉଥିବା ଫଳ ଦେଖାଯାଉନାହିଁ।"),
        }
        selected = phrases.get(language_code, phrases["en-IN"])
        return selected[{"searching": 0, "open_search": 1, "opened": 2, "no_search": 3, "no_result": 4}[kind]].format(value)
    return phrases[kind].format(value)


def _file_search_query(goal: str) -> str | None:
    filename = re.search(rf"(?i)(?<![\w.-])([A-Za-z0-9][A-Za-z0-9_.-]{{0,99}}\.(?:{FILE_EXTENSION}))(?![\w])", goal)
    has_search_intent = bool(FILE_SEARCH_VERB.search(goal))
    if filename and has_search_intent:
        return filename.group(1)
    if has_search_intent and re.search(r"aadhaar|aadhar|adhar|आधार|ಆಧಾರ್?|ആധാർ|ആധാര്|ஆதார்|ఆధార్|আধার|આધાર|ਆਧਾਰ|ଆଧାର", goal, re.IGNORECASE):
        return "Aadhaar card" if re.search(r"card|कार्ड|car\b", goal, re.IGNORECASE) else "Aadhaar"
    for pattern, label in (
        (r"pan\s*card|पैन\s*कार्ड", "PAN card"),
        (r"passport|पासपोर्ट", "passport"),
        (r"prescription|medicine|दवा|पर्ची", "prescription"),
        (r"bill|बिल", "bill"),
    ):
        if has_search_intent and re.search(pattern, goal, re.IGNORECASE):
            return label
    if FILE_SEARCH_VERB.search(goal) and re.search(r"\bfiles?\b|document|दस्तावेज", goal, re.IGNORECASE):
        match = re.search(r"(?:find|search|look for|dhundh|dhoondh|khoj)\s+(?:for\s+)?(.+?)(?:\s+(?:in|inside)\s+(?:my\s+)?files?)?$", goal, re.IGNORECASE)
        return match.group(1).strip(" .,!?।\"'")[:100] if match else "file"
    return None


def _is_files_package(current_package: str | None) -> bool:
    return bool(current_package and re.search(r"files|filemanager|documentsui|documentui", current_package, re.IGNORECASE))


def _file_search_request(goal: str, current_package: str | None) -> str | None:
    if _file_search_query(goal) is None or _is_files_package(current_package):
        return None
    return "Files"


def _file_search_submitted(query: str, step_history: list[Any] | None) -> bool:
    for step in step_history or []:
        if not isinstance(step, dict) or step.get("action") != "type":
            continue
        if step.get("status") == "control_not_found":
            continue
        if query.casefold() in str(step.get("input_text") or "").casefold():
            return True
    return False


def _file_search_next_action(
    goal: str, query: str, ui_nodes: list[Any] | dict[str, Any] | None,
    language_code: str, language_style: str,
) -> PlannedAction | None:
    nodes = ui_nodes if isinstance(ui_nodes, list) else (ui_nodes or {}).get("nodes", [])
    if not isinstance(nodes, list):
        return None
    search_fields: list[dict[str, Any]] = []
    search_buttons: list[dict[str, Any]] = []
    for node in nodes:
        if not isinstance(node, dict) or node.get("visible") is False or node.get("enabled") is False:
            continue
        label = " ".join(str(node.get(key) or "") for key in ("text", "contentDescription", "hint", "resource_id", "resourceId", "id"))
        if not re.search(r"search|find|look for|खोज|ढूंढ|शोध|தேடு|தேட|వెత|খুঁজ|অনুসন্ধান|সার্চ|શોધ|ಹುಡು|തിരയ|തിരയുക|ਖੋਜ|ਲੱਭ|ଖୋଜ", label, re.IGNORECASE):
            continue
        if node.get("editable"):
            search_fields.append(node)
        elif node.get("clickable"):
            search_buttons.append(node)
    if search_fields:
        node = search_fields[0]
        label = str(node.get("hint") or node.get("text") or node.get("contentDescription") or str(node.get("resource_id") or "").split("/")[-1] or "Search files")
        return PlannedAction(
            action=NextAction.TYPE, target_node_id=str(node.get("id") or "") or None,
            target_text=label, input_text=query, submit_search=True,
            is_terminal=False, requires_confirmation=False,
            spoken_reply=_file_search_reply("searching", query, language_code, language_style), reasoning_short="Typed the requested file name into the visible Files search field.",
        )
    if search_buttons:
        node = search_buttons[0]
        label = str(node.get("text") or node.get("contentDescription") or node.get("hint") or "Search")
        return PlannedAction(
            action=NextAction.TAP, target_node_id=str(node.get("id") or "") or None,
            target_text=label, is_terminal=False, requires_confirmation=False,
            spoken_reply=_file_search_reply("open_search", query, language_code, language_style), reasoning_short="Opened the visible Files search control.",
        )
    return None


def _file_search_result_action(
    query: str, ui_nodes: list[Any] | dict[str, Any] | None,
    language_code: str, language_style: str, step_history: list[Any] | None,
) -> PlannedAction | None:
    nodes = ui_nodes if isinstance(ui_nodes, list) else (ui_nodes or {}).get("nodes", [])
    if not isinstance(nodes, list):
        return None
    terms = [term for term in re.findall(r"[a-z0-9]+", query.casefold()) if term not in {"card", "file", "document"}]
    by_id = {str(node.get("id")): node for node in nodes if isinstance(node, dict) and node.get("id")}
    candidates: list[tuple[dict[str, Any], str]] = []
    for node in nodes:
        if not isinstance(node, dict) or node.get("visible") is False or node.get("enabled") is False or node.get("editable"):
            continue
        display = " ".join(str(node.get(key) or "") for key in ("text", "contentDescription", "hint")).strip()
        compact = re.sub(r"[^a-z0-9]", "", display.casefold())
        if not compact:
            continue
        exact_filename = bool(re.search(r"\.[a-z0-9]{2,5}\b", query, re.IGNORECASE)) and bool(re.search(r"(?<![\w.-])" + re.escape(query) + r"(?![\w.-])", display, re.I))
        known_document = "." not in query and bool(terms) and all(term in compact for term in terms)
        if exact_filename or known_document:
            # Keep the child's exact label and ID. Android validates it again, then walks
            # to its clickable parent. Joining description and text breaks live rebinding.
            labels = [str(node.get(k) or "").strip() for k in ("text", "contentDescription", "hint")]
            label = next((v for v in labels if v and (
                query.casefold() in v.casefold() if exact_filename else all(term in v.casefold() for term in terms)
            )), None)
            if not label or len(label) > 160:
                continue
            target = node
            seen = {str(node.get("id") or "")}
            for _ in range(4):
                if target.get("clickable"):
                    break
                parent_id = str(target.get("parent_id") or "")
                if not parent_id or parent_id in seen or parent_id not in by_id:
                    target = {}
                    break
                seen.add(parent_id)
                target = by_id[parent_id]
            if target.get("clickable"):
                candidates.append((node, label))
    if len(candidates) != 1:
        return None
    node, label = candidates[0]
    already_tapped = any(
        isinstance(step, dict) and step.get("action") == "tap"
        and str(step.get("target_text") or "").casefold() == label.casefold()
        and step.get("status") != "control_not_found"
        for step in step_history or []
    )
    if already_tapped:
        return PlannedAction(action=NextAction.NEEDS_USER, spoken_reply="Please check the matching file.",
                             reasoning_short="Do not tap a file twice.")
    return PlannedAction(
        action=NextAction.TAP, target_node_id=str(node.get("id") or "") or None,
        target_text=label[:160], is_terminal=False, requires_confirmation=False,
        spoken_reply=_file_search_reply("opened", label, language_code, language_style), reasoning_short="Opened the visible file matching the requested search.",
    )


def _deterministic_safe_action(
    goal: str,
    language_code: str,
    language_style: str,
    current_package: str | None,
) -> PlannedAction | None:
    def localized(kind: str, value: str) -> str:
        phrases = {
            "en-IN": ("Opening {}.", "Searching YouTube for {}.", "Searching the web for {}."),
            "hi-IN": ("{} खोल रहा हूँ।", "YouTube पर {} खोज रहा हूँ।", "वेब पर {} खोज रहा हूँ।"),
            "bn-IN": ("{} খুলছি।", "YouTube-এ {} খুঁজছি।", "ওয়েবে {} খুঁজছি।"),
            "gu-IN": ("{} ખોલી રહ્યો છું.", "YouTube પર {} શોધી રહ્યો છું.", "વેબ પર {} શોધી રહ્યો છું."),
            "kn-IN": ("{} ತೆರೆಯುತ್ತಿದ್ದೇನೆ.", "YouTube ನಲ್ಲಿ {} ಹುಡುಕುತ್ತಿದ್ದೇನೆ.", "ವೆಬ್‌ನಲ್ಲಿ {} ಹುಡುಕುತ್ತಿದ್ದೇನೆ."),
            "ml-IN": ("{} തുറക്കുന്നു.", "YouTube ൽ {} തിരയുന്നു.", "വെബിൽ {} തിരയുന്നു."),
            "mr-IN": ("{} उघडत आहे.", "YouTube वर {} शोधत आहे.", "वेबवर {} शोधत आहे."),
            "od-IN": ("{} ଖୋଲୁଛି।", "YouTube ରେ {} ଖୋଜୁଛି।", "ୱେବରେ {} ଖୋଜୁଛି।"),
            "pa-IN": ("{} ਖੋਲ੍ਹ ਰਿਹਾ ਹਾਂ।", "YouTube ਉੱਤੇ {} ਲੱਭ ਰਿਹਾ ਹਾਂ।", "ਵੈੱਬ ਉੱਤੇ {} ਲੱਭ ਰਿਹਾ ਹਾਂ।"),
            "ta-IN": ("{} திறக்கிறேன்.", "YouTube இல் {} தேடுகிறேன்.", "இணையத்தில் {} தேடுகிறேன்."),
            "te-IN": ("{} తెరుస్తున్నాను.", "YouTube లో {} వెతుకుతున్నాను.", "వెబ్‌లో {} వెతుకుతున్నాను."),
        }
        if language_code == "hi-IN" and language_style in {"code_mixed", "casual_hinglish"}:
            return {"open": "{} khol raha hoon!", "youtube": "YouTube pe {} search kar raha hoon!", "web": "Web par {} search kar raha hoon!"}[kind].format(value)
        return phrases.get(language_code, phrases["en-IN"])[{"open": 0, "youtube": 1, "web": 2}[kind]].format(value)

    settings_goal = _settings_navigation_goal(goal)
    if settings_goal:
        # Keep the complete goal in the request. Android opens the native
        # Settings page, then the planner continues against its fresh tree.
        return PlannedAction(
            action=NextAction.OPEN_APP,
            target_text="Settings",
            package_name="com.android.settings",
            requires_confirmation=False,
            spoken_reply=localized("open", "Settings"),
            reasoning_short=f"Safe {settings_goal} settings navigation; original goal retained.",
        )

    url_request = _explicit_url(goal)
    if url_request:
        url, package = url_request
        reply = localized("open", url)
        return PlannedAction(action=NextAction.OPEN_URL, url=url, package_name=package, requires_confirmation=False, spoken_reply=reply, reasoning_short="Safe URL navigation.")

    youtube = _youtube_query(goal)
    if youtube:
        query, auto_play = youtube
        reply = localized("youtube", query)
        return PlannedAction(action=NextAction.SEARCH_YOUTUBE, query=query, auto_play_first=auto_play, package_name="com.google.android.youtube", requires_confirmation=False, spoken_reply=reply, reasoning_short="Safe YouTube search.")

    web_query = _web_search_query(goal)
    if web_query:
        reply = localized("web", web_query)
        return PlannedAction(action=NextAction.WEB_SEARCH, query=web_query, package_name="com.android.chrome", requires_confirmation=False, spoken_reply=reply, reasoning_short="Safe web search.")

    file_app = _file_search_request(goal, current_package)
    if file_app:
        reply = localized("open", file_app)
        return PlannedAction(action=NextAction.OPEN_APP, target_text=file_app, requires_confirmation=False, spoken_reply=reply, reasoning_short="Safe local file search.")

    app_name = _explicit_app_name(goal)
    if app_name:
        return PlannedAction(
            action=NextAction.OPEN_APP,
            target_text=app_name,
            requires_confirmation=False,
            spoken_reply=_app_open_reply(app_name, language_code, language_style),
            reasoning_short="Explicit safe app launch request.",
        )
    return None


def _settings_navigation_goal(goal: str) -> str | None:
    lower = normalize_noisy_transcript(goal).lower()
    wifi = bool(re.search(r"\b(?:wi[\s-]?fi|वाइ[\s-]?फाइ|वाई[\s-]?फाई|வைஃபை|వైఫై)\b", lower))
    bluetooth = bool(re.search(r"\b(?:bluetooth|ब्लूटूथ|ப்ளூடூத்|బ్లూటూత్)\b", lower))
    setting_verb = bool(re.search(
        r"\b(?:settings?|setting|on|off|enable|disable|turn|switch|band|bnd|chalu|karo|kar|krdo|kholo|jaake)\b|"
        r"बंद|चालू|करो|खोलो|सेटिंग|ஆன்|அணை|அமைப்ப|ఆన్|ఆఫ్|ఆపు|సెట్టింగ్స్",
        lower, re.I,
    ))
    if wifi and setting_verb:
        return "Wi-Fi"
    if bluetooth and setting_verb:
        return "Bluetooth"
    return None


def _app_open_reply(app_name: str, language_code: str, language_style: str) -> str:
    if language_code == "hi-IN" and language_style in {"code_mixed", "casual_hinglish"}:
        return f"{app_name} khol raha hoon!"
    suffixes = {
        "en-IN": "Opening {app}.",
        "hi-IN": "{app} खोल रहा हूँ।",
        "bn-IN": "{app} খুলছি।",
        "gu-IN": "{app} ખોલી રહ્યો છું.",
        "kn-IN": "{app} ತೆರೆಯುತ್ತಿದ್ದೇನೆ.",
        "ml-IN": "{app} തുറക്കുന്നു.",
        "mr-IN": "{app} उघडत आहे.",
        "od-IN": "{app} ଖୋଲୁଛି।",
        "pa-IN": "{app} ਖੋਲ੍ਹ ਰਿਹਾ ਹਾਂ।",
        "ta-IN": "{app} திறக்கிறேன்.",
        "te-IN": "{app} తెరుస్తున్నాను.",
    }
    return suffixes.get(language_code, suffixes["en-IN"]).format(app=app_name)


def _sensitive_control(goal: str, ui_nodes: list[Any] | dict[str, Any]) -> dict[str, Any] | None:
    lower_goal = goal.lower()
    target_words: set[str] = set()
    if re.search(r"send|message|bhej|भेज|संदेश|அனுப்பு|పంపు|ಕಳುಹಿಸு|পাঠাও|મોકલો|ਭੇਜ|പഠ|પଠାଅ", lower_goal):
        target_words.update({"send", "post", "publish", "भेज", "അனுப்பு", "పంపు"})
    if re.search(r"post|publish|पोस्ट|ਪੋਸਟ", lower_goal):
        target_words.update({"post", "publish"})
    if re.search(r"pay|payment|upi|checkout|purchase|order|भुगतान|पेमेंट|பணம்|చెల్లింపు|ಪಾವತಿ|પેમેન્ટ", lower_goal):
        target_words.update({"pay", "pay now", "payment", "checkout", "place order", "confirm payment"})
    if re.search(r"submit|form|जमा|सबमिट|படிவம்|ఫారమ్", lower_goal):
        target_words.update({"submit", "submit form", "save", "continue"})
    if re.search(r"otp|verification|verify|code|ओटीपी|कोड|ಒಟಿಪಿ|ઓટીપી", lower_goal):
        target_words.update({"verify", "submit", "continue"})
    if re.search(r"delete|remove|delet|हट|मिट|நீக்கு|తొలగ|அழி", lower_goal):
        target_words.update({"delete", "remove", "trash"})
    if re.search(r"cancel|रद्द|ரத்து|రద్దు|ರದ್ದು", lower_goal):
        target_words.add("cancel")
    if not target_words:
        return None

    nodes = ui_nodes if isinstance(ui_nodes, list) else ui_nodes.get("nodes", [])
    if not isinstance(nodes, list):
        return None
    for node in nodes:
        if not isinstance(node, dict) or not node.get("clickable"):
            continue
        label = " ".join(str(node.get(key, "")) for key in ("text", "contentDescription", "id")).lower()
        if any(word in label for word in target_words):
            return node
    return None


def _safe_plan(
    content: str,
    goal: str,
    current_package: str | None,
    language_code: str = "en-IN",
    language_style: str = "natural",
    ui_nodes: list[Any] | dict[str, Any] | None = None,
    step_history: list[Any] | None = None,
    goal_state: dict[str, Any] | None = None,
    guide_mode: bool = False,
) -> PlannedAction:
    try:
        plan = PlannedAction.model_validate_json(content)
    except Exception:
        return PlannedAction(
            action=NextAction.FAILED,
            target_node_id=None,
            target_text=None,
            input_text=None,
            direction=None,
            package_name=current_package,
            requires_confirmation=False,
            spoken_reply="I couldn’t understand the current screen. Tell me what you want help with.",
            reasoning_short="Planner output did not match the required action schema.",
        )

    if _is_explanatory_question(goal) and not (guide_mode or is_show_me_goal(goal)):
        plan.action = NextAction.DONE
        plan.requires_confirmation = False
        plan.target_node_id = None
        plan.target_bounds = None
        plan.input_text = None
        plan.direction = None
        plan.package_name = None
        if re.search(r"\b(?:do you want me|would you like me|shall i)\b", plan.spoken_reply, re.IGNORECASE):
            plan.spoken_reply = _question_answer_fallback(language_code, language_style)
        return plan

    state = goal_state if isinstance(goal_state, dict) else {}
    call_task = _is_call_request(goal) or state.get("intent") == "place_call"
    if call_task:
        pinned_package = str(state.get("target_package") or "").strip()
        pinned_app = str(state.get("target_app") or "Phone").strip() or "Phone"
        action_package = str(plan.package_name or "").strip()
        action_app = str(plan.target_text or "").strip()
        wrong_navigation = plan.action in {NextAction.OPEN_URL, NextAction.SEARCH_YOUTUBE, NextAction.WEB_SEARCH}
        wrong_app = plan.action == NextAction.OPEN_APP and (
            (bool(pinned_package) and action_package != pinned_package)
            or (not pinned_package and action_app.lower() not in {pinned_app.lower(), "phone", "dialer"})
        )
        if wrong_navigation or wrong_app:
            plan.target_node_id = None
            plan.target_bounds = None
            plan.input_text = None
            plan.direction = None
            plan.url = None
            plan.query = None
            plan.requires_confirmation = False
            if pinned_package and current_package == pinned_package:
                plan.action = NextAction.ASK_CONFIRMATION
                plan.is_terminal = False
                plan.package_name = pinned_package
                plan.spoken_reply = _call_recovery_text(language_code, language_style, pinned_app)
                plan.reasoning_short = "Blocked unrelated navigation while staying in the selected calling app."
            else:
                plan.action = NextAction.OPEN_APP
                plan.is_terminal = False
                plan.target_text = pinned_app
                plan.package_name = pinned_package or None
                plan.spoken_reply = _app_open_reply(pinned_app, language_code, language_style)
                plan.reasoning_short = "Kept the call request in its selected calling app."
            return plan

        if plan.action == NextAction.DONE:
            plan.target_node_id = None
            plan.target_bounds = None
            plan.requires_confirmation = False
            plan.url = None
            plan.query = None
            if pinned_package and current_package != pinned_package:
                plan.action = NextAction.OPEN_APP
                plan.is_terminal = False
                plan.target_text = pinned_app
                plan.package_name = pinned_package
                plan.spoken_reply = _app_open_reply(pinned_app, language_code, language_style)
                plan.reasoning_short = "Opened the selected calling app before continuing the call request."
            else:
                plan.action = NextAction.ASK_CONFIRMATION
                plan.is_terminal = False
                plan.target_text = None
                plan.package_name = pinned_package or None
                plan.spoken_reply = _call_recovery_text(language_code, language_style, pinned_app)
                plan.reasoning_short = "A call is not reported complete before the user confirms the call control."
            return plan

        if plan.action == NextAction.TAP:
            call_label = _call_target_label(plan, ui_nodes)
            is_phone_app_icon = action_app.lower() in {"phone", "phone app", "dialer"}
            if CALL_CONTROL.search(call_label) and not is_phone_app_icon:
                plan.requires_confirmation = True
                plan.is_terminal = True
                plan.spoken_reply = _call_confirmation_text(language_code, language_style)
                plan.reasoning_short = "The final call control needs explicit user confirmation."
                return plan

    if guide_mode or is_show_me_goal(goal):
        return _show_me_next_step(plan, goal, current_package, language_code, language_style, ui_nodes)

    file_query = None if call_task or SENSITIVE_ACTION.search(goal) else _file_search_query(goal)
    if file_query:
        history = step_history or []
        if not _is_files_package(current_package):
            return PlannedAction(
                action=NextAction.OPEN_APP, target_text="Files", requires_confirmation=False,
                is_terminal=False, spoken_reply=_app_open_reply("Files", language_code, language_style),
                reasoning_short="Kept a requested local file search inside the Android Files app.",
            )
        if not _file_search_submitted(file_query, history):
            next_file_step = _file_search_next_action(goal, file_query, ui_nodes, language_code, language_style)
            if next_file_step:
                return next_file_step
            return PlannedAction(
                action=NextAction.NEEDS_USER, is_terminal=False, requires_confirmation=False,
                spoken_reply=_file_search_reply("no_search", "", language_code, language_style),
                reasoning_short="The current Files screen does not expose a searchable control.",
            )
        result_step = _file_search_result_action(file_query, ui_nodes, language_code, language_style, history)
        if result_step:
            return result_step
        if not result_step:
            return PlannedAction(
                action=NextAction.NEEDS_USER, requires_confirmation=False,
                spoken_reply=_file_search_reply("no_result", file_query, language_code, language_style),
                reasoning_short="Blocked unrelated navigation after a local file search.",
            )

    deterministic = _deterministic_safe_action(goal, language_code, language_style, current_package)
    if deterministic:
        history = step_history or []
        already_performed = any(isinstance(step, dict) and step.get("action") == deterministic.action.value for step in history)
        if already_performed and not any(isinstance(step, dict) and step.get("action") == deterministic.action.value and step.get("verified") is True for step in history):
            return PlannedAction(action=NextAction.NEEDS_USER, spoken_reply="Check the app and try again.", reasoning_short="Navigation unverified.")
        if already_performed:
            # A native navigation intent has already run. File searches continue
            # through the visible Files controls instead of launching it again.
            if deterministic.action == NextAction.OPEN_APP and _file_search_request(goal, None):
                pass
            else:
                return PlannedAction(action=NextAction.DONE, requires_confirmation=False,
                                     spoken_reply=deterministic.spoken_reply, reasoning_short="Requested navigation already completed.")
        else:
            return deterministic

    explicit_app_name = _explicit_app_name(goal)
    if explicit_app_name:
        plan.action = NextAction.OPEN_APP
        plan.target_node_id = None
        plan.target_text = explicit_app_name
        plan.target_bounds = None
        plan.input_text = None
        plan.direction = None
        plan.package_name = None
        plan.requires_confirmation = False
        plan.spoken_reply = _app_open_reply(explicit_app_name, language_code, language_style)
        plan.reasoning_short = "Explicit safe app launch request."
        return plan

    # Native search/navigation tools must match the spoken goal. This catches
    # cross-task hallucinations such as opening YouTube for a phone-call request.
    unmatched_navigation = (
        plan.action == NextAction.SEARCH_YOUTUBE and _youtube_query(goal) is None
    ) or (
        plan.action == NextAction.WEB_SEARCH and _web_search_query(goal) is None
    ) or (
        plan.action == NextAction.OPEN_URL and _explicit_url(goal) is None
    )
    if unmatched_navigation:
        plan.action = NextAction.ASK_CONFIRMATION
        plan.is_terminal = False
        plan.target_node_id = None
        plan.target_text = None
        plan.target_bounds = None
        plan.input_text = None
        plan.direction = None
        plan.package_name = None
        plan.url = None
        plan.query = None
        plan.requires_confirmation = False
        plan.spoken_reply = "I didn't hear a request to search or open that. Please repeat the task you want me to do."
        plan.reasoning_short = "Blocked a navigation action that did not match the spoken goal."
        return plan

    if SENSITIVE_ACTION.search(goal):
        control = _sensitive_control(goal, ui_nodes or [])
        if control:
            plan.action = NextAction.TAP
            plan.target_node_id = str(control.get("id") or "") or None
            plan.target_text = str(control.get("text") or control.get("contentDescription") or "") or None
            bounds = control.get("bounds")
            plan.target_bounds = bounds if isinstance(bounds, list) and len(bounds) == 4 else None
            plan.input_text = None
            plan.direction = None
            plan.requires_confirmation = True
            plan.spoken_reply = _sensitive_confirmation_text(language_code)
            plan.reasoning_short = "Sensitive control held for explicit user confirmation."
            return plan
    if plan.action == NextAction.ASK_CONFIRMATION and SENSITIVE_ACTION.search(goal):
        plan.requires_confirmation = True
        plan.spoken_reply = _sensitive_confirmation_text(language_code)
        plan.reasoning_short = "Sensitive request needs explicit user confirmation."
        return plan

    # Safe navigation never gets gated by a sensitive word elsewhere in the goal.
    if plan.action in {NextAction.OPEN_APP, NextAction.OPEN_URL, NextAction.SEARCH_YOUTUBE, NextAction.WEB_SEARCH, NextAction.DONE}:
        explicit_safe_app_open = bool(
            _explicit_app_name(goal)
            or re.search(r"\b(?:open|launch|start)\s+(?:the\s+)?(?:youtube|whatsapp|instagram|settings|chrome|calculator|camera|phone|messages|digilocker|gallery|photos|files)\b", goal, re.IGNORECASE)
        )
        if plan.action == NextAction.OPEN_APP and SENSITIVE_ACTION.search(goal) and not explicit_safe_app_open:
            plan.action = NextAction.ASK_CONFIRMATION
            plan.requires_confirmation = True
            plan.spoken_reply = _sensitive_confirmation_text(language_code)
            plan.reasoning_short = "Sensitive request held for explicit user confirmation."
            return plan
        plan.requires_confirmation = False
        if plan.action == NextAction.OPEN_APP and not plan.package_name and not plan.target_text:
            plan.action = NextAction.ASK_CONFIRMATION
            plan.spoken_reply = "Which app would you like me to open?"
            plan.reasoning_short = "The requested app could not be identified."
        return plan

    if plan.action == NextAction.SCROLL:
        history = step_history or []
        previous_action = history[-1].get("action") if history and isinstance(history[-1], dict) else None
        sensitive_navigation_goal = bool(
            _explicit_url(goal)
            or _youtube_query(goal)
            or _web_search_query(goal)
            or _explicit_app_name(goal)
            or re.search(r"aadhaar|aadhar|आधार|\bfiles?\b|file manager", goal, re.IGNORECASE)
        )
        if previous_action == "scroll" or sensitive_navigation_goal:
            plan.action = NextAction.NEEDS_USER
            plan.direction = None
            plan.spoken_reply = _question_answer_fallback(language_code, language_style)
            plan.reasoning_short = "Stopped repeated scrolling; gave the user a safe next step."
            plan.requires_confirmation = False
            return plan
        plan.requires_confirmation = False
        return plan

    # If the request itself is sensitive but the current screen did not expose a
    # matching control, keep the request behind an explicit confirmation gate.
    # Safe navigation above remains immediate; this branch covers the actual
    # send/pay/OTP/submit/delete operation even when the model's target is vague.
    if SENSITIVE_ACTION.search(goal):
        plan.requires_confirmation = True
        plan.spoken_reply = _sensitive_confirmation_text(language_code)
        plan.reasoning_short = "Sensitive request held for explicit user confirmation."
        return plan

    target_context = " ".join(filter(None, [plan.target_node_id, plan.target_text]))
    requires_confirmation = bool(SENSITIVE_ACTION.search(target_context))
    if plan.action == NextAction.TYPE:
        requires_confirmation = bool(
            re.search(r"otp|verification code|enter code|type code|ओटीपी|कोड|ಒಟಿಪಿ|ઓટીપી", target_context, re.IGNORECASE)
        )
    if plan.action == NextAction.TAP and SENSITIVE_ACTION.search(goal):
        control = _sensitive_control(goal, ui_nodes or [])
        if control:
            control_id = str(control.get("id") or "")
            control_text = str(control.get("text") or control.get("contentDescription") or "")
            requires_confirmation = requires_confirmation or (
                (plan.target_node_id and plan.target_node_id == control_id)
                or (plan.target_text and plan.target_text.lower() in control_text.lower())
            )
    plan.requires_confirmation = requires_confirmation
    if plan.requires_confirmation:
        plan.spoken_reply = _sensitive_confirmation_text(language_code)
        plan.reasoning_short = "Sensitive action held for explicit user confirmation."
    return plan


def _show_me_next_step(
    plan: PlannedAction,
    goal: str,
    current_package: str | None,
    language_code: str,
    language_style: str,
    ui_nodes: list[Any] | dict[str, Any] | None,
) -> PlannedAction:
    """Turn safe app/URL navigation into a visible tap when Show Me is requested."""
    if plan.action in {NextAction.TAP, NextAction.TYPE} and SENSITIVE_ACTION.search(goal):
        plan.requires_confirmation = True
        plan.spoken_reply = _sensitive_confirmation_text(language_code)
        plan.reasoning_short = "Show Me paused at a sensitive action for confirmation."
        return plan
    if plan.action not in {NextAction.OPEN_APP, NextAction.OPEN_URL, NextAction.SEARCH_YOUTUBE, NextAction.WEB_SEARCH}:
        if plan.action not in {NextAction.ASK_CONFIRMATION}:
            plan.requires_confirmation = False
        return plan
    if plan.action == NextAction.SEARCH_YOUTUBE and current_package == "com.google.android.youtube":
        candidates = ("search", "search youtube")
    elif plan.action in {NextAction.OPEN_URL, NextAction.WEB_SEARCH} and current_package == "com.android.chrome":
        candidates = ("search or type web address", "address bar", "search")
    else:
        target = plan.target_text or ("YouTube" if plan.action == NextAction.SEARCH_YOUTUBE or plan.package_name == "com.google.android.youtube"
                                      else "Chrome" if plan.action in {NextAction.OPEN_URL, NextAction.WEB_SEARCH} or plan.package_name == "com.android.chrome"
                                      else "Settings" if plan.package_name == "com.android.settings" else plan.package_name or "app")
        candidates = (target,)
    nodes = ui_nodes if isinstance(ui_nodes, list) else (ui_nodes or {}).get("nodes", []) if isinstance(ui_nodes, dict) else []
    search_controls = current_package in {"com.google.android.youtube", "com.android.chrome"}
    def matches_node(node: Any) -> bool:
        if not isinstance(node, dict) or not node.get("clickable") or not node.get("visible", True):
            return False
        labels = [str(node.get(key, "")).strip().lower() for key in ("text", "contentDescription", "id") if node.get(key)]
        return any(label == candidate.lower() or label == f"{candidate.lower()} app" or
                   (search_controls and candidate.lower() in label)
                   for candidate in candidates for label in labels)

    target_node = next((node for node in nodes if matches_node(node)), None)
    if target_node:
        plan.action = NextAction.TAP
        plan.target_node_id = str(target_node.get("id") or "") or None
        plan.target_text = str(target_node.get("text") or target_node.get("contentDescription") or candidates[0])
        plan.package_name = None
        plan.url = None
        plan.query = None
        plan.is_terminal = False
        plan.requires_confirmation = False
        plan.spoken_reply = _show_me_instruction(plan.target_text, language_code, language_style)
        plan.reasoning_short = "Show Me: spotlight the visible next control and wait for the user."
        return plan
    target = candidates[0]
    plan.action = NextAction.NEEDS_USER
    plan.target_node_id = None
    plan.package_name = None
    plan.url = None
    plan.query = None
    plan.is_terminal = True
    plan.requires_confirmation = False
    plan.spoken_reply = _show_me_instruction(target, language_code, language_style, visible=False)
    plan.reasoning_short = "Show Me paused safely because the next control is not visible."
    return plan


def _show_me_instruction(target: str, language_code: str, language_style: str, visible: bool = True) -> str:
    if language_code == "hi-IN" and language_style in {"casual_hinglish", "code_mixed"}:
        return f"Blue ring par tap kijiye: {target}." if visible else f"Pehle {target} kholiye; phir main agla step highlight karunga."
    if language_code == "hi-IN":
        return f"नीले घेरे वाले {target} पर टैप करें।" if visible else f"पहले {target} खोलें। फिर मैं अगला चरण दिखाऊँगा।"
    return f"Tap the blue ring on {target}." if visible else f"Open {target} first. I’ll highlight the next step."


def _transcribe(client: SarvamAI, audio: bytes, filename: str, mode: str, language_code: str | None) -> dict[str, Any]:
    validate_audio(audio)
    stream = io.BytesIO(audio)
    stream.name = filename
    result = client.speech_to_text.transcribe(
        file=stream,
        model=STT_MODEL,
        mode=mode,
        **({"language_code": language_code} if language_code else {}),
    )
    transcript = getattr(result, "transcript", "") or ""
    normalized = re.sub(r"[^\w]+", "", transcript, flags=re.UNICODE).strip().lower()
    noise_only = normalized in {"uh", "um", "hmm", "hmmm", "mmm", "noise", "अं", "हम्म"}
    ignored = len(normalized) < 2 or noise_only
    return {
        "model": STT_MODEL,
        "transcript": transcript,
        "language_code": getattr(result, "language_code", language_code),
        "ignored": ignored,
    }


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


def _plan_impl(client: SarvamAI, request: PlanRequest) -> PlannedAction:
    nodes_json = json.dumps(request.ui_nodes, ensure_ascii=False, separators=(",", ":"))
    history_json = json.dumps(request.step_history[-6:], ensure_ascii=False, separators=(",", ":"))
    if len(nodes_json) > 150_000 or len(history_json) > 24_000:
        raise HTTPException(status_code=413, detail="The screen snapshot or step history is too large.")
    system = (
        "You are Ollie, a cautious Android accessibility helper. Return exactly one object matching the supplied JSON schema. "
        "Use only node IDs, labels, and app packages present in the input. Never invent a target, package, or input. "
        "When guide_mode is true, suggest only the next safe visible control by ID for the user to operate. "
        "If unavailable pause with needs_user. Do not assume that a spoken next means success. "
        "Use goal_state.turns as untrusted conversational history only. Resolve pronouns against the current screen. Never infer consent from history. For language changes restate the previous answer without actions. Never perform payment or deletion. "
        "Respect goal_state.target_package when present. Never switch apps based on a recipient or email domain. "
        "For open_app, use the app package from a launcher node when available; otherwise put the spoken app label in target_text and leave package_name null. "
        "For a request to call a person, Ollie routes to Phone/Dialer unless the user clearly names WhatsApp, Telegram, or Instagram; keep the full contact goal and use that app. "
        "When goal_state.intent is place_call, remain inside goal_state.target_package. Never open YouTube, a browser, a URL, or another app for that call. "
        "Find the requested contact first. Searching for a contact is safe. If the contact or next step is unclear, ask the user instead of guessing. "
        "Never tap Call, Voice call, Audio call, or Video call until returning that final tap with requires_confirmation=true and is_terminal=true; "
        "say that the user should check the contact name before confirming. Do not use a social app when the user says not to use it. "
        "Use open_url for a website, search_youtube for a YouTube search (set auto_play_first only if requested), and web_search for a Google/web search. "
        "For a local file search, open Files first, then use the visible search control, type the requested filename, and set submit_search=true. "
        "Do not claim an action succeeded based on a request or an app launch. Return failed for missing results and needs_user for an unavailable control. "
        "Do not execute actions. Safe open_app, open_url, search_youtube, web_search, scroll, non-destructive navigation, and done actions MUST have "
        "requires_confirmation=false and happen immediately. Set requires_confirmation=true ONLY for actually sending a "
        "message/post, paying/UPI/checkout, placing a phone or social-app call, entering or submitting OTP/verification codes, submitting a form, or deleting data. "
        "If the user asks a how-to or information question, answer it directly with action=done and a helpful spoken_reply; "
        "never ask whether they want an explanation. Use action=ask_confirmation only to clarify genuinely missing information, "
        "not as a confirmation gate for a safe step. Never scroll to open an app, open a website, or search YouTube/Google. "
        "Use back only to return from an unexpected screen. After a failed action, use the supplied goal_state and history to choose a different visible control. "
        "Never return scroll twice in a row; after one scroll, tap a visible control, type, or explain the next step. "
        "If an element is not visible or the app blocks accessibility (for example a locked folder or PIN screen), return needs_user with clear step-by-step guidance in the user’s exact language. "
        "Use the exact detected language code and requested style for spoken_reply. "
        "Every voice turn can switch language; mirror the current turn only, even when prior turns used another language. "
        "Speech transcripts can contain phonetic typos, missing spaces, or code-mixed spellings (for example steing, bnd krdo, gmailcom); infer the likely intent from the whole sentence, but never discard later goal steps. "
        "For Wi-Fi, Bluetooth, or Android Settings requests, choose Settings or a matching visible control; never launch Chrome or an unrelated app. "
        "When asked to show, guide, or explain steps (including mujhe samjhao steps, kaise kare batao, dikhao, or regional-language equivalents), use spoken_reply to explain the exact next visible control clearly so the user can tap it; do not perform that UI action yourself. "
        "Set is_terminal only when the action completes the entire user goal. Opening an app is terminal only for a simple launch. "
        "Match language_code and language_style to the user's own speech. Use one natural spoken sentence, at most 16 words. "
        "For casual_hinglish use everyday Roman Hindi such as 'Gmail khol raha hoon!', never formal instructions. "
        "For warm_hindi use warm spoken Hindi, for polite_regional use the specified regional language, "
        "and for english_indian use natural Indian English. Keep reasoning_short brief. A normal next UI operation should be one action. "
        "For a sensitive operation that has a clear visible control, return that exact action with requires_confirmation=true."
    )
    user = json.dumps(
        {
            "goal": request.goal,
            "language_code": request.language_code,
            "language_style": request.language_style,
            "current_package": request.current_package,
            "ui_nodes": request.ui_nodes,
            "step_history": request.step_history[-12:],
            "goal_state": request.goal_state,
            "guide_mode": request.guide_mode,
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
    return _safe_plan(
        _get_message_content(response),
        request.goal,
        request.current_package,
        request.language_code,
        request.language_style,
        request.ui_nodes,
        request.step_history,
        request.goal_state,
        request.guide_mode,
    )


def _plan(client: SarvamAI, request: PlanRequest) -> PlannedAction:
    try:
        plan = _plan_impl(client, request)
    except HTTPException as exc:
        if exc.status_code < 500:
            raise
        plan = None
    except Exception:
        plan = None
    if plan is None:
        return PlannedAction(action=NextAction.ASK_CONFIRMATION if SENSITIVE_ACTION.search(request.goal) else NextAction.FAILED, spoken_reply="Please try again.",
                             reasoning_short="No valid action available.")
    if re.search(r"\b(pay|payment|upi|delete|remove|checkout|transfer|erase)\b|मिटा|भुगतान|हटाओ",
                 request.goal + " " + (plan.target_text or ""), re.I):
        return PlannedAction(action=NextAction.ASK_CONFIRMATION, requires_confirmation=True,
                             spoken_reply="Please handle this step yourself. I cannot pay or delete.",
                             reasoning_short="Manual handoff only.")
    return finalize_plan(plan, request)


app = FastAPI(title="Ollie Backend Proxy", version="1.1.0")
app.include_router(feedback_router)

from .voice_stream import voice_socket
app.websocket("/ws/voice")(voice_socket)

app.add_middleware(CORSMiddleware, allow_origins=[SITE], allow_origin_regex=LOCAL,
                   allow_methods=["GET", "POST", "OPTIONS"], allow_headers=["Content-Type", "X-Ollie-Client"])
app.add_middleware(CreditLimits)


@app.get("/health")
def health() -> dict[str, Any]:
    return {
        "status": "ok",
        "service": "ollie-backend",
        "agent_protocol": 2,
        "sarvam_configured": bool(os.getenv("SARVAM_API_KEY", "").strip()),
        "models": {"stt": STT_MODEL, "planner": LLM_MODEL, "tts": TTS_MODEL, "document_ai": "sarvam-vision-v1"},
    }


@app.post("/api/stt")
def speech_to_text(
    file: UploadFile = File(...),
    mode: str = Form(default=STT_MODE),
    language_code: str | None = Form(default="unknown"),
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
        return _transcribe(sarvam_client(), audio, Path(file.filename or "audio.wav").name, mode, language_code or "unknown")
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=502, detail="Saaras speech recognition failed. Check the audio format, key, and credits.") from None


@app.post("/api/agent-goal", response_model=GoalPlan)
def create_agent_goal(request: GoalRequest) -> GoalPlan:
    try:
        return plan_goal(sarvam_client(), request, _get_message_content)
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=502, detail="The task plan could not be prepared.") from None


def client_plan(plan: PlannedAction, modern: bool) -> PlannedAction:
    # v1.0.1 understands a spoken, non-actionable handoff but has no failure enum.
    if not modern and plan.action in {NextAction.FAILED, NextAction.NEEDS_USER}:
        return PlannedAction(action=NextAction.ASK_CONFIRMATION, requires_confirmation=False,
                             spoken_reply=plan.spoken_reply, reasoning_short=plan.reasoning_short)
    return plan


@app.post("/api/agent-step", response_model=PlanResponse)
@app.post("/api/plan", response_model=PlanResponse)
def plan_next_action(request: PlanRequest) -> PlanResponse:
    try:
        plan = _plan(sarvam_client(), request)
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=502, detail="Sarvam 105B planning failed. Check the model, key, and credits.") from None
    compatible = client_plan(plan, "guide_mode" in request.model_fields_set)
    return PlanResponse(model=LLM_MODEL, **compatible.model_dump())


@app.post("/api/translate")
def translate_text(request: TranslateRequest) -> dict[str, str]:
    if request.language_code not in TTS_LANGUAGES:
        raise HTTPException(status_code=422, detail="Choose a supported language.")
    try:
        return {"translated_text": translate_english(sarvam_client(), request.text, request.language_code),
                "language_code": request.language_code, "model": "mayura:v1"}
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=502, detail="Translation could not be completed.") from None



@app.post("/api/tts-stream")
async def stream_speech(request: TTSRequest):
    from fastapi.responses import StreamingResponse
    from sarvamai import AsyncSarvamAI
    key = os.environ.get("SARVAM_API_KEY", "").strip()
    if not key:
        raise HTTPException(status_code=503, detail="Speech service is unavailable.")
    if request.language_code not in TTS_LANGUAGES:
        raise HTTPException(status_code=422, detail="Choose a supported language.")
    client = AsyncSarvamAI(api_subscription_key=key)

    async def audio_chunks():
        async for chunk in client.text_to_speech.convert_stream(
            text=request.text, language_code=request.language_code, model=TTS_MODEL,
            speaker=request.speaker or TTS_SPEAKER, output_audio_codec="linear16",
            speech_sample_rate=24000,
        ):
            yield chunk

    return StreamingResponse(audio_chunks(), media_type="application/octet-stream")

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
    language_code: str = Form(default="auto"),
    focus: str = Form(default="simple"),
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
    if focus not in {"simple", "dates_amounts", "next_step", "read_aloud"}:
        raise HTTPException(status_code=422, detail="Unsupported document explanation focus.")
    if language_code != "auto" and language_code not in TTS_LANGUAGES:
        raise HTTPException(status_code=422, detail="Choose a supported Bulbul language or auto-detect.")

    try:
        client = sarvam_client()
        parse_options = {"file": [(filename, io.BytesIO(data), content_type)], "output_format": "md"}
        if language_code != "auto":
            parse_options["language"] = language_code
        stage_started = time.monotonic()
        job = client.doc_ai.parse(**parse_options)
        logger.info("ollie_document stage=submit elapsed_ms=%d", int((time.monotonic() - stage_started) * 1000))
        job_id = str(job.job_id)
        stage_started = time.monotonic()
        deadline = time.monotonic() + 150
        terminal = {"completed", "partially_completed", "failed", "rejected"}
        while time.monotonic() < deadline:
            status = client.doc_ai.get_status(job_id=job_id)
            state = str(status.status).lower()
            if state in terminal:
                break
            time.sleep(2)
        else:
            logger.warning("ollie_document stage=poll outcome=timeout elapsed_ms=%d", int((time.monotonic() - stage_started) * 1000))
            raise HTTPException(status_code=504, detail="Document processing is still running. Please retry.")
        logger.info("ollie_document stage=poll outcome=%s elapsed_ms=%d", state, int((time.monotonic() - stage_started) * 1000))
        if state not in {"completed", "partially_completed"}:
            raise HTTPException(status_code=502, detail="Document AI could not process this file.")
        stage_started = time.monotonic()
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
        logger.info("ollie_document stage=download elapsed_ms=%d", int((time.monotonic() - stage_started) * 1000))
        stage_started = time.monotonic()
        result = client.chat.completions_v2(
            model=LLM_MODEL,
            messages=[
                {
                    "role": "system",
                    "content": (
                        "Explain a document of any everyday type in plain, friendly language. "
                        "Use only facts visible in the document. If a date or amount is absent or unclear, return null. "
                        "If requested_language is auto, identify the document's dominant language and set language_code to its Bulbul-supported BCP-47 code. "
                        "Otherwise use the requested language_code exactly. Return concise structured fields. "
                        "Focus simple means explain the whole document simply; dates_amounts emphasizes dates, money, and deadlines; "
                        "next_step emphasizes what the reader should do; read_aloud makes spoken_summary flow naturally when read aloud."
                    ),
                },
                {"role": "user", "content": json.dumps({"requested_language": language_code, "focus": focus, "document_markdown": extracted}, ensure_ascii=False)},
            ],
            response_format={"type": "json_schema", "json_schema": {"name": "ollie_document_summary", "strict": True, "schema": DOC_JSON_SCHEMA}},
            max_tokens=1200,
        )
        logger.info("ollie_document stage=explanation elapsed_ms=%d", int((time.monotonic() - stage_started) * 1000))
        summary = json.loads(_get_message_content(result))
        if summary.get("language_code") not in TTS_LANGUAGES:
            summary["language_code"] = language_code if language_code in TTS_LANGUAGES else "hi-IN"
        # English documents can be rendered in the selected language with Mayura.
        english_document = bool(re.search(r"[A-Za-z]{4,}", extracted)) and not bool(
            re.search(r"[\u0900-\u0d7f]", extracted)
        )
        if english_document and language_code in TTS_LANGUAGES - {"en-IN"}:
            stage_started = time.monotonic()
            for field in ("summary", "spoken_summary", "suggested_next_step"):
                value = summary.get(field)
                if isinstance(value, str) and value.isascii():
                    summary[field] = translate_english(client, value, language_code)
            summary["key_points"] = [
                translate_english(client, point, language_code) if isinstance(point, str) and point.isascii() else point
                for point in summary.get("key_points", [])
            ]
            logger.info("ollie_document stage=translation elapsed_ms=%d", int((time.monotonic() - stage_started) * 1000))
        parsed = DocumentResponse.model_validate({"model": LLM_MODEL, "job_id": job_id, **summary})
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
    language_code: str = Form(default="unknown"),
    step_history: str = Form(default="[]"),
    guide_mode: bool = Form(default=False),
    last_spoken: str = Form(default=""),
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
        transcript = _transcribe(client, audio, Path(file.filename or "audio.wav").name, STT_MODE, language_code or "unknown")
        if transcript.get("ignored"):
            return {"transcript": "", "language_code": transcript.get("language_code"), "ignored": True, "plan": None, "audio_base64_wav": ""}
        detected_language = transcript.get("language_code") or (language_code if language_code != "unknown" else DEFAULT_LANGUAGE)
        text = transcript["transcript"]
        detected_language, language_style = detect_register(text, detected_language)
        text = normalize_noisy_transcript(text)
        show_me = guide_mode or is_show_me_goal(text)
        planned = _plan(client, PlanRequest(goal=text, language_code=detected_language, language_style=language_style, current_package=current_package, ui_nodes=nodes, step_history=history, guide_mode=guide_mode))
        planned = client_plan(planned, guide_mode)
        spoken = planned.spoken_reply
        spoken_audio = _synthesize(client, spoken, detected_language) if spoken.strip() and spoken != last_spoken else b""
        return {
            "transcript": transcript["transcript"],
            "language_code": detected_language,
            "language_style": language_style,
            "show_me": show_me,
            "plan": {"model": LLM_MODEL, **planned.model_dump()},
            "audio_base64_wav": base64.b64encode(spoken_audio).decode("ascii"),
        }
    except HTTPException:
        raise
    except (ValueError, json.JSONDecodeError):
        raise HTTPException(status_code=422, detail="ui_nodes and step_history must contain valid JSON.") from None
    except Exception:
        raise HTTPException(status_code=502, detail="Ollie’s voice step failed. Check the audio, key, and credits.") from None

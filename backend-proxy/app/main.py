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
    language_style: str = Field(default="natural", max_length=32)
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
    target_bounds: list[int] | None = None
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
        "target_node_id": {"type": ["string", "null"]},
        "target_text": {"type": ["string", "null"]},
        "target_bounds": {"type": ["array", "null"], "items": {"type": "integer"}, "minItems": 4, "maxItems": 4},
        "input_text": {"type": ["string", "null"]},
        "direction": {"type": ["string", "null"], "enum": ["up", "down", "left", "right", None]},
        "package_name": {"type": ["string", "null"]},
        "requires_confirmation": {"type": "boolean"},
        "spoken_reply": {"type": "string"},
        "reasoning_short": {"type": "string"},
    },
    "required": [
        "action", "target_node_id", "target_text", "target_bounds", "input_text", "direction",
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
    if language_code == "hi-IN" and language_style == "code_mixed":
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

    known_apps = ("YouTube", "WhatsApp", "Instagram", "Settings", "Chrome", "Calculator", "Camera", "Phone")
    lower_goal = goal.lower()
    launch_word = re.search(r"(?:khol do|kholo|kholna|chalao|खोल दो|खोलो|खोल|திற|తెరువు|ತೆರೆ|کھولو)\s*[.!?]*\s*$", lower_goal)
    if not launch_word:
        return None
    for app_name in known_apps:
        if app_name.lower() in lower_goal:
            return app_name
    return None


def _app_open_reply(app_name: str, language_code: str, language_style: str) -> str:
    if language_code == "hi-IN" and language_style == "code_mixed":
        return f"{app_name} khol raha hoon."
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
) -> PlannedAction:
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
            requires_confirmation=False,
            spoken_reply="I couldn’t understand the current screen. Tell me what you want help with.",
            reasoning_short="Planner output did not match the required action schema.",
        )

    if _is_explanatory_question(goal):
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
        plan.requires_confirmation = False
        return plan

    # Safe navigation never gets gated by a sensitive word elsewhere in the goal.
    if plan.action in {NextAction.OPEN_APP, NextAction.SCROLL, NextAction.DONE}:
        plan.requires_confirmation = False
        if plan.action == NextAction.OPEN_APP and not plan.package_name and not plan.target_text:
            plan.action = NextAction.ASK_CONFIRMATION
            plan.spoken_reply = "Which app would you like me to open?"
            plan.reasoning_short = "The requested app could not be identified."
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
        "For open_app, use the app package from a launcher node when available; otherwise put the spoken app label in target_text and leave package_name null. "
        "Do not execute actions. Safe open_app, scroll, non-destructive navigation, and done actions MUST have "
        "requires_confirmation=false and happen immediately. Set requires_confirmation=true ONLY for actually sending a "
        "message/post, paying/UPI/checkout, entering or submitting OTP/verification codes, submitting a form, or deleting data. "
        "If the user asks a how-to or information question, answer it directly with action=done and a helpful spoken_reply; "
        "never ask whether they want an explanation. Use action=ask_confirmation only to clarify genuinely missing information, "
        "not as a confirmation gate for a safe step. Use the exact detected language code and requested style for spoken_reply. "
        "Keep reasoning_short brief. A normal next UI operation should be one action. "
        "For a sensitive operation that has a clear visible control, return that exact action with requires_confirmation=true."
    )
    user = json.dumps(
        {
            "goal": request.goal,
            "language_code": request.language_code,
            "language_style": request.language_style,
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
    return _safe_plan(
        _get_message_content(response),
        request.goal,
        request.current_package,
        request.language_code,
        request.language_style,
        request.ui_nodes,
    )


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
    language_code: str = Form(default="unknown"),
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
        transcript = _transcribe(client, audio, Path(file.filename or "audio.wav").name, STT_MODE, language_code or "unknown")
        detected_language = transcript.get("language_code") or (language_code if language_code != "unknown" else DEFAULT_LANGUAGE)
        text = transcript["transcript"]
        has_devanagari = bool(re.search(r"[\u0900-\u097F]", text))
        has_latin_words = bool(re.search(r"\b[A-Za-z]{2,}\b", text))
        language_style = "code_mixed" if detected_language == "hi-IN" and has_latin_words else "natural"
        if has_devanagari and has_latin_words:
            language_style = "code_mixed"
        planned = _plan(client, PlanRequest(goal=text, language_code=detected_language, language_style=language_style, current_package=current_package, ui_nodes=nodes, step_history=history))
        spoken = planned.spoken_reply
        spoken_audio = _synthesize(client, spoken, detected_language)
        return {
            "transcript": transcript["transcript"],
            "language_code": detected_language,
            "language_style": language_style,
            "plan": {"model": LLM_MODEL, **planned.model_dump()},
            "audio_base64_wav": base64.b64encode(spoken_audio).decode("ascii"),
        }
    except HTTPException:
        raise
    except (ValueError, json.JSONDecodeError):
        raise HTTPException(status_code=422, detail="ui_nodes and step_history must contain valid JSON.") from None
    except Exception:
        raise HTTPException(status_code=502, detail="Ollie’s voice step failed. Check the audio, key, and credits.") from None

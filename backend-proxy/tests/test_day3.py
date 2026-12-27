import unittest
from unittest.mock import patch
from types import SimpleNamespace

from fastapi.testclient import TestClient
from app import main
from app.main import (
    LLM_MODEL, NextAction, PlanRequest, PlannedAction, _safe_plan, detect_register,
    finalize_plan, is_show_me_goal, normalize_noisy_transcript, translate_english,
)


class DayThreeTests(unittest.TestCase):
    def test_navigation_completion(self):
        for goal, action in [
            ("Gmail kholo", NextAction.OPEN_APP),
            ("bhai Gmail khol de", NextAction.OPEN_APP),
            ("Gmail திற", NextAction.OPEN_APP),
            ("Chrome pe example.com kholo", NextAction.OPEN_URL),
            ("Search the web for mountains", NextAction.WEB_SEARCH),
            ("YouTube par Taarak Mehta search karo", NextAction.SEARCH_YOUTUBE),
        ]:
            plan = PlannedAction(action=action, spoken_reply="Opening!", reasoning_short="Requested navigation")
            self.assertTrue(finalize_plan(plan, PlanRequest(goal=goal)).is_terminal, goal)

    def test_file_search_continues_after_launch(self):
        plan = PlannedAction(action=NextAction.OPEN_APP, target_text="Files",
                             spoken_reply="Opening Files.", reasoning_short="First step")
        self.assertFalse(finalize_plan(plan, PlanRequest(goal="Files mein Aadhaar dhundho")).is_terminal)

    def test_register_and_scripts(self):
        self.assertEqual(detect_register("bhai Gmail khol de", "en-IN"), ("hi-IN", "casual_hinglish"))
        self.assertEqual(detect_register("Gmail खोलो", "hi-IN"), ("hi-IN", "warm_hindi"))
        self.assertEqual(detect_register("YouTube திற", "en-IN"), ("ta-IN", "polite_regional"))
        self.assertEqual(detect_register("Open Gmail", "en-IN"), ("en-IN", "english_indian"))

    def test_language_is_resolved_for_each_turn(self):
        turns = [
            detect_register("bhai Wi-Fi band kar do", "unknown"),
            detect_register("Turn Wi-Fi off", "unknown"),
            detect_register("தமிழில் சொல்லுங்கள்", "unknown"),
        ]
        self.assertEqual([turn[0] for turn in turns], ["hi-IN", "en-IN", "ta-IN"])
        self.assertEqual([turn[1] for turn in turns], ["casual_hinglish", "english_indian", "polite_regional"])
        self.assertEqual(LLM_MODEL, "sarvam-105b-conversations")

    def test_voice_step_uses_each_detected_language_for_plan_and_tts(self):
        turns = [("Gmail kholo", "hi-IN"), ("Open Gmail", "en-IN"), ("தமிழில் சொல்லுங்கள்", "ta-IN")]
        tts_languages = []
        planner_requests = []

        def fake_plan(_client, request):
            planner_requests.append((request.language_code, request.language_style))
            return PlannedAction(action=NextAction.DONE, is_terminal=True, spoken_reply=f"Reply in {request.language_code}", reasoning_short="test")

        with patch.object(main, "sarvam_client", return_value=object()), \
             patch.object(main, "_transcribe", side_effect=[
                 {"transcript": text, "language_code": language, "ignored": False} for text, language in turns
             ]), \
             patch.object(main, "_plan", side_effect=fake_plan), \
             patch.object(main, "_synthesize", side_effect=lambda _client, _text, language: tts_languages.append(language) or b"RIFFtest"):
            client = TestClient(main.app)
            responses = [client.post("/api/voice-step", files={"file": ("turn.wav", b"audio", "audio/wav")}) for _ in turns]

        self.assertEqual([response.status_code for response in responses], [200, 200, 200])
        self.assertEqual([response.json()["language_code"] for response in responses], ["hi-IN", "en-IN", "ta-IN"])
        self.assertEqual([response.json()["plan"]["spoken_reply"] for response in responses], ["Reply in hi-IN", "Reply in en-IN", "Reply in ta-IN"])
        self.assertEqual(tts_languages, ["hi-IN", "en-IN", "ta-IN"])
        self.assertEqual([item[0] for item in planner_requests], ["hi-IN", "en-IN", "ta-IN"])

    def test_noisy_stt_keeps_the_whole_settings_goal(self):
        raw = "wifi bnd krdo steing me jake"
        fixed = normalize_noisy_transcript(raw)
        self.assertEqual(fixed, "wifi band kar do setting me jake")
        self.assertIn("setting me jake", PlanRequest(goal=raw).goal)
        content = PlannedAction(action=NextAction.OPEN_APP, target_text="Chrome", spoken_reply="Opening", reasoning_short="model").model_dump_json()
        plan = _safe_plan(content, raw, "com.android.launcher", "hi-IN", "casual_hinglish", [])
        self.assertEqual(plan.action, NextAction.OPEN_APP)
        self.assertEqual(plan.target_text, "Settings")
        self.assertEqual(plan.package_name, "com.android.settings")
        self.assertFalse(plan.requires_confirmation)

    def test_show_me_spotlights_visible_app_instead_of_launching_it(self):
        self.assertTrue(is_show_me_goal("mujhe samjhao steps"))
        self.assertTrue(is_show_me_goal("kaise kare batao"))
        self.assertTrue(is_show_me_goal("தமிழில் படிப்படியாக காட்டுங்கள்"))
        model_plan = PlannedAction(action=NextAction.OPEN_APP, target_text="YouTube", spoken_reply="Opening", reasoning_short="model")
        guided = _safe_plan(model_plan.model_dump_json(), "mujhe samjhao steps YouTube par search karo",
                            "com.android.launcher", "hi-IN", "casual_hinglish",
                            [{"id": "yt", "text": "YouTube", "clickable": True}])
        self.assertEqual(guided.action, NextAction.TAP)
        self.assertEqual(guided.target_node_id, "yt")
        self.assertFalse(guided.requires_confirmation)

    def test_show_me_keeps_sensitive_payment_confirmation(self):
        model_plan = PlannedAction(action=NextAction.TAP, target_node_id="pay", target_text="Pay now",
                                   spoken_reply="Tap Pay now", reasoning_short="model")
        guided = _safe_plan(model_plan.model_dump_json(), "show me how to pay this UPI request",
                            "com.example.upi", "en-IN", "english_indian",
                            [{"id": "pay", "text": "Pay now", "clickable": True}])
        self.assertTrue(guided.requires_confirmation)

    def test_noisy_settings_never_routes_to_chrome(self):
        for phrase in ("wifi band kar do", "wifi bnd krdo setting me jake", "bluetooth chalu kar"):
            content = PlannedAction(action=NextAction.OPEN_APP, target_text="Chrome", spoken_reply="Opening", reasoning_short="model").model_dump_json()
            plan = _safe_plan(content, phrase, "com.android.launcher", "hi-IN", "casual_hinglish", [])
            self.assertEqual(plan.target_text, "Settings", phrase)
            self.assertNotEqual(plan.package_name, "com.android.chrome", phrase)

    def test_mayura_translation(self):
        calls = []
        def translate(**kwargs):
            calls.append(kwargs)
            return SimpleNamespace(translated_text="नमस्ते")
        client = SimpleNamespace(text=SimpleNamespace(translate=translate))
        self.assertEqual(translate_english(client, "Hello", "hi-IN"), "नमस्ते")
        self.assertEqual(calls[0]["model"], "mayura:v1")
        self.assertEqual(calls[0]["source_language_code"], "en-IN")


if __name__ == "__main__":
    unittest.main()

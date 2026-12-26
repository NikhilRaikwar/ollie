import unittest
from types import SimpleNamespace

from app.main import NextAction, PlanRequest, PlannedAction, detect_register, finalize_plan, translate_english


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

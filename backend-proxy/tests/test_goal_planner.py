import json
import unittest
from types import SimpleNamespace
from unittest.mock import MagicMock

from app.goal_planner import GoalPlan, GoalRequest, plan_goal


class GoalPlannerTests(unittest.TestCase):
    def test_structured_draft_preserves_slots(self):
        payload = {
            "intent": "draft_email", "target_app": "gmail", "target_package": "com.google.android.gm",
            "slots": {"to": "Rahul", "cc": None, "subject": "Meeting kal", "body": "Kal meeting 5 baje hai",
                      "query": None, "message": None, "contact": None},
            "subgoals": ["open_gmail", "open_compose", "fill_to", "fill_subject", "fill_body", "verify_draft"],
            "missing_required_slots": [], "needs_confirmation_before_irreversible_action": False,
            "language_code": "hi-IN", "language_style": "casual_hinglish",
            "spoken_reply": "Rahul ke liye draft kar raha hoon.",
        }
        client = MagicMock()
        client.chat.completions_v2.return_value = SimpleNamespace(content=json.dumps(payload))
        plan = plan_goal(client, GoalRequest(goal="Gmail kholo aur Rahul ko mail draft karo ki kal meeting 5 baje hai"),
                         lambda response: response.content)
        self.assertEqual(plan.slots.to, "Rahul")
        self.assertFalse(plan.needs_confirmation_before_irreversible_action)
        self.assertEqual(client.chat.completions_v2.call_args.kwargs["response_format"]["type"], "json_schema")
        self.assertEqual(GoalPlan.model_validate(payload).intent, "draft_email")

    def test_missing_recipient_can_be_represented(self):
        slots = {"to": None, "cc": None, "subject": None, "body": "Meeting tomorrow",
                 "query": None, "message": None, "contact": None}
        self.assertIsNone(GoalPlan.model_json_schema()["$defs"]["GoalSlots"]["properties"]["to"].get("default"))
        from app.goal_planner import GoalSlots
        self.assertIsNone(GoalSlots.model_validate(slots).to)

    def test_schema_rejects_unknown_fields(self):
        from app.goal_planner import GoalSlots
        with self.assertRaises(ValueError):
            GoalSlots.model_validate({"to": None, "cc": None, "subject": None, "body": None,
                                      "query": None, "message": None, "contact": None, "unexpected": "x"})


if __name__ == "__main__":
    unittest.main()

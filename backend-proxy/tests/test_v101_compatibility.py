from unittest.mock import patch

from fastapi.testclient import TestClient

import app.main as main


def test_v101_agent_step_request_and_response_are_still_compatible(monkeypatch):
    """The released v1.0.1 client sends these fields and ignores additive response fields."""
    monkeypatch.delenv("OLLIE_APP_TOKEN", raising=False)
    legacy_request = {
        "goal": "Open YouTube",
        "language_code": "en-IN",
        "language_style": "english_indian",
        "current_package": "com.android.launcher",
        "ui_nodes": [{"id": "youtube", "text": "YouTube", "clickable": True}],
        "step_history": [],
        "goal_state": None,
        "generation_id": 41,
    }

    def legacy_plan(_client, request):
        assert request.goal == "Open YouTube"
        assert request.ui_nodes == legacy_request["ui_nodes"]
        assert request.generation_id == 41
        assert request.guide_mode is False
        return main.PlannedAction(
            action=main.NextAction.OPEN_APP,
            is_terminal=True,
            target_text="YouTube",
            requires_confirmation=False,
            spoken_reply="Opening YouTube.",
            reasoning_short="Safe app launch.",
        )

    with patch.object(main, "sarvam_client", return_value=object()), patch.object(main, "_plan", side_effect=legacy_plan):
        response = TestClient(main.app).post("/api/agent-step", json=legacy_request)

    assert response.status_code == 200
    body = response.json()
    # Fields consumed by the v1.0.1 Kotlin client remain present and unchanged.
    for field in ("model", "action", "is_terminal", "target_text", "requires_confirmation", "spoken_reply", "reasoning_short"):
        assert field in body
    assert body["action"] == "open_app"
    assert body["target_text"] == "YouTube"
    # New fields are additive and defaulted when omitted by the released client.
    assert body["answer_only"] is False


def test_agent_step_legacy_optional_fields_keep_defaults(monkeypatch):
    monkeypatch.delenv("OLLIE_APP_TOKEN", raising=False)
    request = main.PlanRequest.model_validate({"goal": "Open Settings"})
    assert request.language_code == main.DEFAULT_LANGUAGE
    assert request.language_style == "natural"
    assert request.ui_nodes == []
    assert request.step_history == []
    assert request.goal_state is None
    assert request.generation_id == 0
    assert request.guide_mode is False


def test_old_clients_receive_spoken_handoff_for_new_failure_actions(monkeypatch):
    monkeypatch.delenv("OLLIE_APP_TOKEN", raising=False)
    for failure in (main.NextAction.NEEDS_USER, main.NextAction.FAILED):
        result = main.PlannedAction(action=failure, spoken_reply="Check the app.", reasoning_short="Missing control")
        with patch.object(main, "sarvam_client", return_value=object()), patch.object(main, "_plan", return_value=result):
            client = TestClient(main.app)
            legacy = {"goal": "Open the Downloads tab", "step_history": [{"action": "tap", "target_text": "Downloads"}]}
            old = client.post("/api/agent-step", json=legacy).json()
            assert old["action"] == "ask_confirmation" and not old["requires_confirmation"]
            assert not old["is_terminal"] and old["target_node_id"] is None
            new = client.post("/api/agent-step", json={**legacy, "guide_mode": False}).json()
            assert new["action"] == failure.value


def test_navigation_requires_corresponding_control_and_device_verification():
    def tab(goal):
        action = main.PlannedAction(action="tap", target_text="Downloads", spoken_reply="Opening", reasoning_short="visible")
        return main.finalize_plan(action, main.PlanRequest(goal=goal))

    assert tab("Open the Downloads tab").is_terminal
    assert not tab("Open Downloads and find my report").is_terminal
    assert not tab("Open Favorites").is_terminal
    done = main.PlannedAction(action="done", spoken_reply="Done", reasoning_short="model")
    result = main.finalize_plan(done, main.PlanRequest(goal="Open the Downloads tab",
                                step_history=[{"verified": True, "goal_met": False}]))
    assert result.action == main.NextAction.NEEDS_USER

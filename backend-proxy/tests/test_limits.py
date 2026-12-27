import io
import wave
from unittest.mock import Mock
import pytest
from fastapi import HTTPException
from fastapi.testclient import TestClient
from app.main import app, PlanRequest, _plan
from app.goal_planner import GoalRequest, plan_goal
from app.limits import CreditLimits, validate_audio


def test_minute_hour():
    limits = CreditLimits(None, 2, 3)
    assert limits.admit("one") and limits.admit("one")
    assert not limits.admit("one") and limits.admit("two")
    limits.minute = 10
    assert limits.admit("one") and not limits.admit("one")


def test_payload_token_origin(monkeypatch):
    client = TestClient(app)
    monkeypatch.setenv("OLLIE_APP_TOKEN", "test")
    assert client.post("/api/plan").status_code == 401
    assert client.get("/health", headers={"Origin": "https://bad.example"}).status_code == 403
    assert client.post("/api/plan", content=b"x"*262145, headers={"X-Ollie-Client":"test"}).status_code == 413
    with pytest.raises(Exception) as error:
        with client.websocket_connect("/ws/voice"):
            pytest.fail()
    assert error.value.code == 4403
    monkeypatch.delenv("OLLIE_APP_TOKEN")
    assert client.post("/api/doc", headers={"Content-Length":"12000000"}).status_code == 413


def test_audio():
    for seconds in [1, 31]:
        data = io.BytesIO()
        with wave.open(data, "wb") as wav:
            wav.setparams((1, 2, 16000, 0, "NONE", ""))
            wav.writeframes(bytes(32000 * seconds))
        if seconds == 1:
            validate_audio(data.getvalue())
        else:
            with pytest.raises(HTTPException) as error:
                validate_audio(data.getvalue())
            assert error.value.status_code == 413


def test_context_and_malformed():
    client = Mock()
    request = GoalRequest(goal="send it", turns=[dict(intent="draft", reply="prepared", app="Mail")])
    result = plan_goal(client, request, lambda _: "{")
    assert "prepared" in client.chat.completions_v2.call_args.kwargs["messages"][1]["content"]
    assert result.intent == "other" and not result.subgoals
    client.chat.completions_v2.side_effect = TimeoutError()
    assert _plan(client, PlanRequest(goal="send it")).action.value == "ask_confirmation"


def test_socket_capacity_and_cleanup(monkeypatch):
    from starlette.websockets import WebSocketDisconnect
    monkeypatch.delenv("OLLIE_APP_TOKEN", raising=False)
    with TestClient(app) as http:
        with http.websocket_connect("/ws/voice"), http.websocket_connect("/ws/voice"):
            with pytest.raises(WebSocketDisconnect) as error:
                with http.websocket_connect("/ws/voice"):
                    pytest.fail()
            assert error.value.code == 4429
        with http.websocket_connect("/ws/voice") as socket:
            socket.send_json({"type": "stop"})


def test_file_match_is_exact():
    from app.main import _file_search_result_action
    nodes = [{"text": "other.odf", "clickable": True}, {"text": "old-nikhil.odf", "clickable": True}]
    assert _file_search_result_action("nikhil.odf", nodes, "en-IN", "natural", []) is None
    nodes.append({"text": "nikhil.odf", "clickable": True, "id": "result"})
    assert _file_search_result_action("nikhil.odf", nodes, "en-IN", "natural", []).target_node_id == "result"

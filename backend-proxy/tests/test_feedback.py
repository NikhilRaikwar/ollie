from unittest.mock import AsyncMock
from uuid import uuid4

import httpx
import pytest
from fastapi.testclient import TestClient

from app import feedback
from app.main import app


@pytest.fixture
def mail(monkeypatch):
    monkeypatch.delenv("OLLIE_APP_TOKEN", raising=False)
    monkeypatch.setenv("RESEND_API_KEY", "test-only")
    monkeypatch.setenv("OLLIE_FEEDBACK_TO", "owner@example.org")
    monkeypatch.delenv("OLLIE_FEEDBACK_FROM", raising=False)
    monkeypatch.setattr(feedback, "per_client", feedback.CreditLimits(None, 2, 5))
    post = AsyncMock(return_value=httpx.Response(200, json={"id": "queued"}, request=httpx.Request("POST", "https://example.org")))
    monkeypatch.setattr(httpx.AsyncClient, "post", post)
    return TestClient(app), post, {"message": "Voice button is too small", "submission_id": str(uuid4())}


def test_feedback_destination_and_quota(mail):
    client, post, body = mail
    result = client.post("/api/feedback", json=body)
    assert result.status_code == 202 and result.json() == {"accepted": True}
    args = post.await_args.kwargs
    assert args["json"]["to"] == ["owner@example.org"]
    assert body["message"] in args["json"]["text"]
    assert args["headers"]["Idempotency-Key"].endswith(body["submission_id"])
    assert client.post("/api/feedback", json=body).status_code == 202
    assert client.post("/api/feedback", json=body).status_code == 429
    assert post.await_count == 2


def test_reject_invalid_feedback(mail):
    client, post, body = mail
    for changes in ({"to": "other@example.org"}, {"message": "     "}, {"message": "x" * 1501}):
        assert client.post("/api/feedback", json={**body, **changes}).status_code == 422
    post.assert_not_called()


def test_unconfigured_feedback(mail, monkeypatch):
    client, post, body = mail
    monkeypatch.delenv("RESEND_API_KEY")
    assert client.post("/api/feedback", json=body).status_code == 503
    post.assert_not_called()


def test_failed_provider_does_not_claim_success(mail):
    client, post, body = mail
    post.side_effect = httpx.TimeoutException("provider error")
    response = client.post("/api/feedback", json=body)
    assert response.status_code == 502 and "provider error" not in response.text


@pytest.mark.parametrize("provider_status, expected", [(403, 502), (429, 429), (500, 502)])
def test_provider_failure_is_redacted(mail, caplog, provider_status, expected):
    client, post, body = mail
    post.return_value = httpx.Response(provider_status, text="private response",
                                       request=httpx.Request("POST", "https://example.org"))
    result = client.post("/api/feedback", json=body)
    assert result.status_code == expected
    assert "private response" not in result.text + caplog.text
    assert body["message"] not in caplog.text
    assert f"provider HTTP {provider_status}" in caplog.text
    if provider_status == 403:
        assert result.json()["detail"] == "Email provider declined feedback."

"""User-submitted feedback only. The client cannot choose mail headers or recipients."""
import logging
import os
from uuid import UUID

import httpx
from fastapi import APIRouter, HTTPException, Request
from pydantic import BaseModel, ConfigDict, Field

from .limits import CreditLimits

router = APIRouter()
per_client = CreditLimits(None, minute=2, hourly=5)
global_limit = CreditLimits(None, minute=10, hourly=40)


class Feedback(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)
    message: str = Field(min_length=5, max_length=1500)
    submission_id: UUID


@router.post("/api/feedback", status_code=202)
async def submit_feedback(feedback: Feedback, request: Request):
    token = os.getenv("RESEND_API_KEY", "").strip()
    recipient = os.getenv("OLLIE_FEEDBACK_TO", "").strip()
    sender = os.getenv("OLLIE_FEEDBACK_FROM", "").strip() or "Ollie <onboarding@resend.dev>"
    if not token or not recipient:
        raise HTTPException(503, "Feedback is not configured yet.")
    ip = request.client.host if request.client else "unknown"
    if not per_client.admit(ip) or not global_limit.admit("all"):
        raise HTTPException(429, "Please wait before sending more feedback.")
    try:
        async with httpx.AsyncClient(timeout=10) as client:
            response = await client.post(
                "https://api.resend.com/emails",
                headers={"Authorization": f"Bearer {token}", "Idempotency-Key": f"feedback/{feedback.submission_id}"},
                json={"from": sender, "to": [recipient], "subject": "Ollie Android feedback",
                      "text": "Feedback submitted from Ollie\n\n" + feedback.message},
            )
            response.raise_for_status()
            payload = response.json()
            if not isinstance(payload, dict) or not payload.get("id"):
                raise ValueError()
    except httpx.HTTPStatusError as exc:
        # Log only the provider status, never feedback content, recipient, headers or body.
        status = exc.response.status_code
        logging.getLogger(__name__).warning("Feedback email provider HTTP %d", status)
        if status == 429:
            raise HTTPException(429, "Please wait before sending more feedback.") from None
        if 400 <= status < 500:
            raise HTTPException(502, "Email provider declined feedback.") from None
        raise HTTPException(502, "Could not confirm feedback delivery.") from None
    except (httpx.HTTPError, ValueError):
        raise HTTPException(502, "Could not confirm feedback delivery.") from None
    return {"accepted": True}

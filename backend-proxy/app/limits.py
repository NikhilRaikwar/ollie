"""Bound inbound work before parsing forms or opening upstream sessions."""
from collections import Counter, deque
import hmac
import io
import os
import re
import time

import av
from fastapi import HTTPException
from starlette.datastructures import Headers
from starlette.responses import JSONResponse

SITE = "https://ollie.nikhilraikwar.me"
LOCAL = r"https?://(?:localhost|127\.0\.0\.1)(?::[0-9]{1,5})?"
MIB = 1024 ** 2


def validate_audio(data):
    if len(data) > 2 * MIB:
        raise HTTPException(413, "Audio exceeds 2 MiB")
    duration = 0
    try:
        with av.open(io.BytesIO(data), options={"protocol_whitelist": "none"}) as media:
            if media.format.name.split(",")[0] not in {"wav", "mov", "ogg", "matroska", "webm"}:
                raise ValueError()
            if len(media.streams) != 1:
                raise ValueError()
            for frame in media.decode(audio=0):
                duration += frame.samples / frame.sample_rate
                if duration > 30.001:
                    raise HTTPException(413, "Audio exceeds 30 seconds")
        if not duration:
            raise ValueError()
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(422, "Invalid audio") from None


class CreditLimits:
    def __init__(self, app, minute=45, hourly=360):
        self.app = app
        self.minute = minute
        self.hourly = hourly
        self.hits = {}
        self.active = Counter()
        self.cleanup = 0

    def admit(self, ip):
        now = time.monotonic()
        if now >= self.cleanup:
            self.hits = {k: q for k, q in self.hits.items() if q[-1] > now - 3600}
            self.cleanup = now + 60
        if ip not in self.hits and len(self.hits) >= 10000:
            return False
        hits = self.hits.setdefault(ip, deque())
        while hits and hits[0] <= now - 3600:
            hits.popleft()
        if len(hits) >= self.hourly or (len(hits) >= self.minute and hits[-self.minute] > now - 60):
            return False
        hits.append(now)
        return True

    async def __call__(self, scope, receive, send):
        if scope["type"] not in ("http", "websocket"):
            return await self.app(scope, receive, send)
        ws = scope["type"] == "websocket"
        headers = Headers(scope=scope)
        ip = (scope.get("client") or ("unknown",))[0]
        path = scope["path"]

        async def reject(status):
            if ws:
                return await send({"type": "websocket.close", "code": 4429 if status == 429 else 4403})
            extra = {"Retry-After": "60"} if status == 429 else {}
            await JSONResponse({"detail": "Request declined", "status": status}, status, headers=extra)(scope, receive, send)

        if not self.admit(ip):
            return await reject(429)
        origin = headers.get("origin")
        if origin is not None and origin != SITE and not re.fullmatch(LOCAL, origin):
            return await reject(403)
        token = os.getenv("OLLIE_APP_TOKEN", "").strip()
        if token and path != "/health" and scope.get("method") != "OPTIONS":
            if not hmac.compare_digest(headers.get("x-ollie-client", "").encode(), token.encode()):
                return await reject(401)
        if ws:
            if self.active[ip] >= 2:
                return await reject(429)
            self.active[ip] += 1
            try:
                return await self.app(scope, receive, send)
            finally:
                self.active[ip] -= 1
                if not self.active[ip]:
                    del self.active[ip]
        limit = {"/api/doc": 10 * MIB + 65536, "/api/stt": 2 * MIB + 65536,
                 "/api/voice-step": 2 * MIB + 262144}.get(path.rstrip("/"), 262144)
        length = headers.get("content-length", "0")
        if not re.fullmatch("[0-9]{1,12}", length) or int(length) > limit:
            return await reject(413)
        body = bytearray()
        while True:
            message = await receive()
            if message["type"] == "http.disconnect":
                return
            body.extend(message.get("body", b""))
            if len(body) > limit:
                return await reject(413)
            if not message.get("more_body"):
                break
        sent = False

        async def replay():
            nonlocal sent
            if sent:
                return await receive()
            sent = True
            return {"type": "http.request", "body": bytes(body), "more_body": False}

        await self.app(scope, replay, send)

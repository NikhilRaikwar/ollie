"""Realtime voice relay between the Ollie Android client and Sarvam."""
import asyncio
import base64
import json
import os
from contextlib import suppress

from fastapi import WebSocket, WebSocketDisconnect
from sarvamai import AsyncSarvamAI, RealtimeAudioInput, RealtimeEnd

# Saaras fast accepts at most 500 ms per frame. Keep frames near 100 ms.
PCM_CHUNK_BYTES = 3200


def pcm_chunks(data: bytes):
    for offset in range(0, len(data), PCM_CHUNK_BYTES):
        yield data[offset:offset + PCM_CHUNK_BYTES]


def transcript_event(event, generation):
    name = getattr(event, "event", "")
    if name.startswith("transcript.") and not str(getattr(event, "text", "") or "").strip():
        return None
    if name in {"transcript.partial", "transcript.final"}:
        return {
            "type": "partial" if name == "transcript.partial" else "final",
            "text": getattr(event, "text", "") or "",
            "language": getattr(event, "language", None) or "unknown",
            "generation_id": generation,
        }
    if name == "vad.speech_start":
        return {"type": "speech_start", "generation_id": generation}
    return None


async def voice_socket(socket: WebSocket) -> None:
    try:
        await asyncio.wait_for(_session(socket), timeout=40)
    except asyncio.TimeoutError:
        with suppress(Exception):
            await socket.close(code=1008)


async def _session(socket: WebSocket) -> None:
    await socket.accept()
    tasks: list[asyncio.Task] = []
    try:
        raw = await asyncio.wait_for(socket.receive_text(), 5)
        if len(raw) > 512:
            return
        start = json.loads(raw)
        if start.get("type") != "start":
            return
        generation = start.get("generation_id", 0)
        key = os.environ.get("SARVAM_API_KEY", "").strip()
        if not key:
            await socket.send_json({"type": "error", "message": "Voice service is unavailable"})
            return
        client = AsyncSarvamAI(api_subscription_key=key)
        async with client.speech_to_text_realtime_streaming.connect(
            language_code="auto", model="saaras:v4", mode="codemix",
            stream_type="fast", endpointing="vad", encoding="linear16",
            sample_rate="16000", silence_duration_ms="700", min_speech_duration_ms="200",
        ) as upstream:
            await socket.send_json({"type": "ready", "generation_id": generation})

            async def receive_audio() -> None:
                total = 0
                messages = 0
                while True:
                    messages += 1
                    if messages > 900:
                        return
                    message = await socket.receive()
                    if message["type"] == "websocket.disconnect":
                        return
                    if message.get("bytes") is not None:
                        total += len(message["bytes"])
                        if total > 960000 or len(message["bytes"]) > 16384 or len(message["bytes"]) % 2:
                            await socket.send_json({"type": "error", "message": "Audio limit reached"})
                            return
                        for chunk in pcm_chunks(message["bytes"]):
                            audio = base64.b64encode(chunk).decode("ascii")
                            await upstream.send_realtime_audio_input(RealtimeAudioInput(audio=audio))
                    elif message.get("text"):
                        if len(message["text"]) > 512:
                            return
                        control = json.loads(message["text"])
                        if control.get("type") == "finish":
                            await upstream.send_realtime_end(RealtimeEnd())
                        elif control.get("type") == "stop":
                            return

            async def receive_transcripts() -> None:
                async for event in upstream:
                    mapped = transcript_event(event, generation)
                    if mapped is not None:
                        await socket.send_json(mapped)
                    elif getattr(event, "event", "") == "error":
                        await socket.send_json({"type": "error", "message": "Voice recognition stopped"})
                        return
                    elif getattr(event, "event", "") == "session.end":
                        return

            tasks = [asyncio.create_task(receive_audio()), asyncio.create_task(receive_transcripts())]
            _, pending = await asyncio.wait(tasks, timeout=35, return_when=asyncio.FIRST_COMPLETED)
            for task in pending:
                task.cancel()
            results = await asyncio.gather(*tasks, return_exceptions=True)
            for result in results:
                if isinstance(result, Exception) and not isinstance(result, WebSocketDisconnect):
                    raise result
    except WebSocketDisconnect:
        pass
    except Exception:
        with suppress(Exception):
            await socket.send_json({"type": "error", "message": "Voice connection unavailable"})
    finally:
        for task in tasks:
            task.cancel()
        with suppress(Exception):
            await socket.close()

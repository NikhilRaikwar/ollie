"""Realtime voice relay between the Ollie Android client and Sarvam."""
import asyncio
import base64
import json
import os
from contextlib import suppress

from fastapi import WebSocket, WebSocketDisconnect
from sarvamai import AsyncSarvamAI, RealtimeAudioInput, RealtimeEnd


async def voice_socket(socket: WebSocket) -> None:
    await socket.accept()
    tasks: list[asyncio.Task] = []
    try:
        start = await socket.receive_json()
        generation = start.get("generation_id", 0)
        key = os.environ.get("SARVAM_API_KEY", "").strip()
        if not key:
            await socket.send_json({"type": "error", "message": "Voice service is unavailable"})
            return
        client = AsyncSarvamAI(api_subscription_key=key)
        async with client.speech_to_text_realtime_streaming.connect(
            language_code="auto",
            model="saaras:v4",
            mode="codemix",
            stream_type="fast",
            endpointing="vad",
            encoding="linear16",
            sample_rate="16000",
            silence_duration_ms="700",
            min_speech_duration_ms="200",
        ) as upstream:
            async def receive_audio() -> None:
                while True:
                    message = await socket.receive()
                    if message["type"] == "websocket.disconnect":
                        return
                    if message.get("bytes") is not None:
                        audio = base64.b64encode(message["bytes"]).decode("ascii")
                        await upstream.send_realtime_audio_input(RealtimeAudioInput(audio=audio))
                    elif message.get("text"):
                        control = json.loads(message["text"])
                        if control.get("type") == "finish":
                            await upstream.send_realtime_end(RealtimeEnd())
                        elif control.get("type") == "stop":
                            return

            async def receive_transcripts() -> None:
                async for event in upstream:
                    name = getattr(event, "event", "")
                    if name in {"transcript.partial", "transcript.final"}:
                        await socket.send_json({
                            "type": "partial" if name == "transcript.partial" else "final",
                            "text": getattr(event, "text", "") or "",
                            "language": getattr(event, "language", None) or "unknown",
                            "generation_id": generation,
                        })
                    elif name == "vad.speech_start":
                        await socket.send_json({"type": "speech_start", "generation_id": generation})
                    elif name == "error":
                        await socket.send_json({"type": "error", "message": "Voice recognition stopped"})
                        return
                    elif name == "session.end":
                        return

            tasks = [asyncio.create_task(receive_audio()), asyncio.create_task(receive_transcripts())]
            _, pending = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
            for task in pending:
                task.cancel()
            await asyncio.gather(*tasks, return_exceptions=True)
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

import os
import unittest
from types import SimpleNamespace
from unittest.mock import patch

from fastapi.testclient import TestClient
from app.main import app
from app.voice_stream import pcm_chunks, transcript_event


class FakeRealtime:
    def __init__(self):
        import asyncio
        self.events = asyncio.Queue()
        self.audio = []

    async def __aenter__(self):
        return self

    async def __aexit__(self, *args):
        return False

    async def send_realtime_audio_input(self, value):
        self.audio.append(value.audio)
        if len(self.audio) == 1:
            await self.events.put(SimpleNamespace(event="vad.speech_start"))
            await self.events.put(SimpleNamespace(event="transcript.partial", text="Gmail", language="hi-IN"))
        else:
            await self.events.put(SimpleNamespace(event="transcript.final", text="Gmail kholo", language="hi-IN"))

    async def send_realtime_end(self, value):
        await self.events.put(SimpleNamespace(event="session.end"))

    async def __aiter__(self):
        while True:
            event = await self.events.get()
            yield event
            if event.event == "session.end":
                return


class VoiceStreamTests(unittest.TestCase):
    def test_partial_precedes_final_and_audio_is_split(self):
        upstream = FakeRealtime()
        client = SimpleNamespace(speech_to_text_realtime_streaming=SimpleNamespace(connect=lambda **kwargs: upstream))
        with patch.dict(os.environ, {"SARVAM_API_KEY": "test"}), patch("app.voice_stream.AsyncSarvamAI", return_value=client):
            with TestClient(app) as http, http.websocket_connect("/ws/voice") as socket:
                socket.send_json({"type": "start", "generation_id": 7})
                self.assertEqual(socket.receive_json(), {"type": "ready", "generation_id": 7})
                socket.send_bytes(b"\x00" * 6400)
                self.assertEqual(socket.receive_json()["type"], "speech_start")
                partial = socket.receive_json()
                final = socket.receive_json()
                self.assertEqual((partial["type"], partial["text"]), ("partial", "Gmail"))
                self.assertEqual((final["type"], final["text"], final["generation_id"]), ("final", "Gmail kholo", 7))
                socket.send_json({"type": "finish"})
        self.assertEqual(len(upstream.audio), 2)

    def test_chunk_bounds_and_unknown_events(self):
        self.assertEqual([len(c) for c in pcm_chunks(b"x" * 7000)], [3200, 3200, 600])
        self.assertIsNone(transcript_event(SimpleNamespace(event="session.begin"), 1))

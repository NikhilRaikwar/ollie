import os
import unittest
from types import SimpleNamespace
from unittest.mock import patch

from fastapi.testclient import TestClient
from app.main import app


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
        await self.events.put(SimpleNamespace(event="transcript.partial", text="Gmail", language="hi-IN"))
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
    def test_partial_and_final_are_relayed(self):
        upstream = FakeRealtime()
        client = SimpleNamespace(speech_to_text_realtime_streaming=SimpleNamespace(connect=lambda **kwargs: upstream))
        with patch.dict(os.environ, {"SARVAM_API_KEY": "test"}), patch("app.voice_stream.AsyncSarvamAI", return_value=client):
            with TestClient(app) as http, http.websocket_connect("/ws/voice") as socket:
                socket.send_json({"type": "start", "generation_id": 7})
                socket.send_bytes(b"pcm")
                self.assertEqual(socket.receive_json()["type"], "partial")
                final = socket.receive_json()
                self.assertEqual((final["text"], final["generation_id"]), ("Gmail kholo", 7))
                socket.send_json({"type": "finish"})
        self.assertEqual(len(upstream.audio), 1)


if __name__ == "__main__":
    unittest.main()

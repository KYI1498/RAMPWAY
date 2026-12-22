import unittest
from types import SimpleNamespace
from unittest.mock import patch

from fastapi.testclient import TestClient
from app import CameraService, create_app
from test_api import FakeTrial


class TtsIntegrationTest(unittest.TestCase):
    def test_announce_returns_audio(self):
        class Communicate:
            def __init__(self, text, voice):
                self.text = text

            async def stream(self):
                yield {'type': 'audio', 'data': b'mp3-test'}

        with patch.dict('sys.modules', {'edge_tts': SimpleNamespace(Communicate=Communicate)}):
            with TestClient(create_app(CameraService(FakeTrial()), [])) as client:
                response = client.post('/tts/announce', json={'plate': '12가3456', 'reminder': True})
                self.assertEqual(response.status_code, 200)
                self.assertEqual(response.content, b'mp3-test')
                self.assertIn('audio/mpeg', response.headers['content-type'])

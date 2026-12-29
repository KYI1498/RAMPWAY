import unittest
from types import SimpleNamespace
from unittest.mock import patch

from fastapi.testclient import TestClient
from app import CameraService, create_app
from test_api import FakeTrial
from tts_service import spoken_vehicle_plate


class TtsTextTest(unittest.TestCase):
    def test_vehicle_plate_digits_are_spoken_individually(self):
        self.assertEqual(spoken_vehicle_plate('12가3456'), '일, 이, 가, 삼, 사, 오, 육')


class TtsIntegrationTest(unittest.TestCase):
    def test_announce_returns_audio(self):
        class Communicate:
            def __init__(self, text, voice, rate, **kwargs):
                self.text = text
                captured_text.append((text, voice, rate))

            async def stream(self):
                yield {'type': 'audio', 'data': b'mp3-test'}

        captured_text = []
        with patch.dict('sys.modules', {'edge_tts': SimpleNamespace(Communicate=Communicate)}):
            with TestClient(create_app(CameraService(FakeTrial()), [])) as client:
                response = client.post('/tts/announce', json={'plate': '12가3456', 'reminder': True})
                self.assertEqual(response.status_code, 200)
                self.assertEqual(response.content, b'mp3-test' * 3)
                self.assertIn('audio/mpeg', response.headers['content-type'])
        self.assertEqual(captured_text, [
            ('차량번호 ', 'ko-KR-SunHiNeural', '-1%'),
            ('일, 이, 가, 삼, 사, 오, 육', 'ko-KR-SunHiNeural', '-10%'),
            ('다시 안내드립니다. 지금 승선해 주세요.', 'ko-KR-SunHiNeural', '-1%')
        ])

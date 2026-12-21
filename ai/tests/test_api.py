import unittest
from types import SimpleNamespace
from unittest.mock import patch

from app import CameraService, create_app
from fastapi.testclient import TestClient


class FakeCapture:
    def __init__(self):
        self.finished = False
        self.thread = SimpleNamespace(is_alive=lambda: False)

    def close(self):
        self.finished = True


class FakeTrial:
    def __init__(self):
        self.capture = None
        self.worker = None
        self.detector = self.reader = None
        self.running = False

    def open_camera(self):
        self.capture = FakeCapture()

    def status(self):
        return {'camera_ready': bool(self.capture and not self.capture.finished),
                'recognition': '판독 중' if self.running else '중지'}

    def start(self):
        if not self.capture or self.capture.finished:
            from fastapi import HTTPException
            raise HTTPException(503, '카메라에 연결되어 있지 않습니다.')
        self.running = True

    def stop(self):
        self.running = False

    def snapshot(self):
        return {'current': [], 'results': []}

    def stream(self):
        yield b'--frame\r\nContent-Type: image/jpeg\r\n\r\nexample\r\n'


class ApiTests(unittest.TestCase):
    def test_camera_source_setting_does_not_override_environment(self):
        import os
        import tempfile
        from pathlib import Path
        import app
        with tempfile.TemporaryDirectory() as tmp:
            Path(tmp, '.env').write_text('RAMPWAY_CAMERA_SOURCE=http://example.test/video\n', encoding='utf-8')
            with patch.object(app, 'ROOT', Path(tmp)), patch.dict(os.environ, {}, clear=True):
                app.load_database_env()
                self.assertEqual(os.environ['RAMPWAY_CAMERA_SOURCE'], 'http://example.test/video')
                os.environ['RAMPWAY_CAMERA_SOURCE'] = 'http://override.test/video'
                app.load_database_env()
                self.assertEqual(os.environ['RAMPWAY_CAMERA_SOURCE'], 'http://override.test/video')

    def setUp(self):
        self.trial = FakeTrial()
        self.service = CameraService(self.trial)
        self.client = TestClient(create_app(self.service, ['http://localhost:5174']))

    def test_camera_lifecycle_and_results(self):
        with self.client as client:
            self.assertEqual(client.post('/api/cameras/1/recognition/start').status_code, 503)
            self.assertEqual(client.post('/api/cameras/2/on').status_code, 404)
            self.assertTrue(client.post('/api/cameras/1/on').json()['camera']['camera_ready'])
            self.assertEqual(client.post('/api/cameras/1/recognition/start').json()['camera']['recognition'], '판독 중')
            self.assertEqual(client.get('/api/cameras/1/results').json(), {'current': [], 'results': [], 'cameraId': '1'})
            self.assertEqual(client.get('/api/cameras/1/stream').status_code, 200)
            self.assertFalse(client.post('/api/cameras/1/off').json()['camera']['camera_ready'])
            self.assertEqual(client.get('/api/cameras/1/stream').status_code, 503)

    def test_cors_and_truthful_model_state(self):
        with self.client as client:
            response = client.get('/api/ai/models/status', headers={'Origin': 'http://localhost:5174'})
            self.assertEqual(response.headers['access-control-allow-origin'], 'http://localhost:5174')
            self.assertEqual(response.json(), {'detectorLoaded': False, 'ocrLoaded': False})
            self.assertNotIn('access-control-allow-origin', client.get('/api/ai/health', headers={'Origin':'http://example.com'}).headers)

    def test_image_payload_validation_and_retry_routing(self):
        import cv2
        import numpy as np
        ok, image = cv2.imencode('.jpg', np.zeros((20, 40, 3), dtype=np.uint8))
        self.assertTrue(ok)
        with self.client as client:
            self.assertEqual(client.post('/api/ai/plates/recognize', content=b'bad').status_code, 415)
            self.assertEqual(client.post('/api/ai/plates/recognize', content=b'bad', headers={'Content-Type':'image/jpeg'}).status_code, 400)
            with patch.object(self.service, 'recognize_image', return_value={'plates':[]}) as recognize:
                response = client.post('/api/ai/plates/recognize', content=image.tobytes(), headers={'Content-Type':'image/jpeg'})
                self.assertEqual(response.json(), {'plates':[]})
                self.assertEqual(recognize.call_args.args[0].shape, (20, 40, 3))
            self.assertEqual(client.post('/api/ai/plates/retry', content=image.tobytes(), headers={'Content-Type':'image/jpeg'}).status_code, 404)

    def test_multiple_camera_services_are_independent(self):
        camera1, camera3 = FakeTrial(), FakeTrial()
        services = {'1': CameraService(camera1,'1'), '3': CameraService(camera3,'3')}
        with TestClient(create_app(services,['http://localhost:5174'])) as client:
            self.assertEqual(client.post('/api/cameras/1/on').status_code,200)
            self.assertTrue(client.get('/api/cameras/1/status').json()['camera']['camera_ready'])
            self.assertFalse(client.get('/api/cameras/3/status').json()['camera']['camera_ready'])
            self.assertEqual(client.post('/api/cameras/2/on').status_code,404)


if __name__ == '__main__':
    unittest.main()

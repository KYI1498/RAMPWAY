import time
import unittest
from types import SimpleNamespace
from fastapi.testclient import TestClient
from app import CameraService, create_app
from camera_runtime import Trial


class DirectCameraTests(unittest.TestCase):
    def test_direct_url_and_overlay_are_camera_specific(self):
        trial = Trial('http://192.168.10.49:8000/video', None, None, None, 'cpu', 640, .25)
        service = CameraService(trial, '0')
        with TestClient(create_app(service, [])) as client:
            self.assertEqual(client.get('/api/cameras/0/status').json()['cameraSourceUrl'], trial.source)
            self.assertEqual(client.get('/api/cameras/1/overlay').status_code, 404)
            trial.state = '판독 중'
            trial.current = [{'track_id': 2, 'bbox': [10, 20, 30, 40], 'detection_confidence': .9}]
            trial.overlay_size = [640, 480]
            trial.overlay_received_at = time.monotonic() - .2
            data = client.get('/api/cameras/0/overlay').json()
            self.assertEqual(data['frameSize'], [640, 480])
            self.assertEqual(data['plates'][0]['bbox'], [10, 20, 30, 40])
            self.assertGreaterEqual(data['ageMs'], 200)
            trial.stop_event.set()
            self.assertEqual(client.get('/api/cameras/0/overlay').json()['plates'], [])

    def test_file_paths_and_secret_urls_are_not_exposed(self):
        for source in ['C:/private/video.mp4', 'http://user:pass@host/video', 'http://host/video?token=secret']:
            with self.subTest(source=source):
                trial = SimpleNamespace(source=source, status=lambda: {}, detector=None, reader=None)
                self.assertIsNone(CameraService(trial, '0').status()['cameraSourceUrl'])


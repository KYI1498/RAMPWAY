import unittest
from types import SimpleNamespace
from unittest.mock import patch

from app import CameraService, create_app, camera_entries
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

    def test_one_physical_camera_switches_between_three_logical_ids(self):
        trials = {camera_id: FakeTrial() for camera_id in ('0', '1', '2')}
        services = {camera_id: CameraService(trial, camera_id) for camera_id, trial in trials.items()}
        with TestClient(create_app(services, [], exclusive_camera=True)) as client:
            self.assertEqual(client.post('/api/cameras/0/recognition/start').status_code, 200)
            trials['0'].detector, trials['0'].reader = object(), object()
            # 조회만 하면 기존 업무가 그대로 유지된다.
            self.assertFalse(client.get('/api/cameras/2/status').json()['camera']['camera_ready'])
            self.assertTrue(trials['0'].running)
            old_capture = trials['0'].capture
            self.assertEqual(client.post('/api/cameras/1/on').status_code, 200)
            self.assertTrue(old_capture.finished)
            self.assertFalse(trials['0'].running)
            self.assertIsNone(trials['0'].capture)
            self.assertIs(trials['1'].detector, trials['0'].detector)
            self.assertEqual(client.post('/api/cameras/1/recognition/start').status_code, 200)
            self.assertTrue(trials['1'].running)
            self.assertEqual(client.post('/api/cameras/2/recognition/start').status_code, 200)
            self.assertFalse(trials['1'].running)
            self.assertIsNone(trials['1'].capture)
            self.assertTrue(trials['2'].running)
            self.assertEqual(client.get('/api/cameras/1/stream').status_code, 503)
            self.assertEqual(client.get('/api/cameras/2/results').json()['cameraId'], '2')
            # 이전 페이지에서 늦게 도착한 중지 요청이 현재 업무를 중단하면 안 된다.
            self.assertEqual(client.post('/api/cameras/1/off').status_code, 200)
            self.assertTrue(trials['2'].running)
            self.assertEqual(client.post('/api/cameras/9/on').status_code, 404)

    def test_single_config_maps_each_camera_to_its_own_database_context(self):
        from rampway_db import PlateDatabase
        entry = {'camera_id': '1', 'recognition_type': 'LOADING', 'source': 'http://camera/video',
                 'port_id': 1, 'voyage_id': 2, 'voyage_stop_id': 3}
        entries = camera_entries({'cameras': [entry]}, 'unused', '1')
        databases = {e['camera_id']: PlateDatabase('test-dsn', e) for e in entries}
        self.assertEqual({key: db.context['recognition_type'] for key, db in databases.items()},
                         {'0': 'ENTRY', '1': 'LOADING', '2': 'UNLOADING'})
        self.assertTrue(all(db.context['voyage_stop_id'] == 3 for db in databases.values()))
        self.assertTrue(all(db.context['source'] == entry['source'] for db in databases.values()))
        self.assertEqual(entry['recognition_type'], 'LOADING')
        self.assertEqual(set(e['camera_id'] for e in camera_entries(None, entry['source'], '1')), {'0','1','2'})


if __name__ == '__main__':
    unittest.main()

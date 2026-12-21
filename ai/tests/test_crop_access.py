import os
import unittest
from types import SimpleNamespace
from unittest.mock import Mock, patch

from fastapi.testclient import TestClient
from app import CameraService, create_app


class CropAccessTests(unittest.TestCase):
    def setUp(self):
        self.database = Mock()
        self.database.read_crop.return_value = (b'jpeg-test', 'image/jpeg')
        self.trial = SimpleNamespace(
            db_worker=SimpleNamespace(database=self.database),
            recent_crop=Mock(return_value=None), stop=Mock(), worker=None, capture=None,
        )
        self.client = TestClient(create_app(CameraService(self.trial), []))
        self.path = '/api/cameras/1/results/session-1/crop'

    def test_requires_configured_key_and_matching_bearer(self):
        with patch.dict(os.environ, {'AI_INTERNAL_KEY': ''}):
            self.assertEqual(self.client.get(self.path).status_code, 503)
        with patch.dict(os.environ, {'AI_INTERNAL_KEY': 'test-key'}):
            self.assertEqual(self.client.get(self.path).status_code, 401)
            self.assertEqual(self.client.get(self.path, headers={'Authorization': 'Bearer wrong'}).status_code, 401)
            self.database.read_crop.assert_not_called()
            response = self.client.get(self.path, headers={'Authorization': 'Bearer test-key'})
            self.assertEqual(response.status_code, 200)
            self.assertEqual(response.content, b'jpeg-test')
            self.assertEqual(response.headers['cache-control'], 'no-store')
            self.database.read_crop.assert_called_once_with('session-1')

    def test_missing_crop_and_unknown_camera(self):
        self.database.read_crop.return_value = None
        with patch.dict(os.environ, {'AI_INTERNAL_KEY': 'test-key'}):
            headers = {'Authorization': 'Bearer test-key'}
            self.assertEqual(self.client.get(self.path, headers=headers).status_code, 404)
            self.assertEqual(self.client.get(self.path.replace('/1/', '/2/'), headers=headers).status_code, 404)
            self.assertEqual(self.client.get('/api/cameras/1/tracks/1/crop').status_code, 401)

    def test_recent_crop_requires_authentication(self):
        self.trial.recent_crop.return_value = b'recent-jpeg'
        with patch.dict(os.environ, {'AI_INTERNAL_KEY': 'test-key'}):
            self.assertEqual(self.client.get(self.path).status_code, 401)
            response = self.client.get(self.path, headers={'Authorization': 'Bearer test-key'})
            self.assertEqual(response.content, b'recent-jpeg')
            self.database.read_crop.assert_not_called()


if __name__ == '__main__':
    unittest.main()

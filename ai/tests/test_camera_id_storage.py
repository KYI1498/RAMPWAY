import unittest
from datetime import datetime, timezone

from rampway_db import PlateDatabase


class Cursor:
    def __init__(self):
        self.calls = []

    def __enter__(self):
        return self

    def __exit__(self, *args):
        pass

    def execute(self, sql, params):
        self.calls.append((sql, params))

    def fetchone(self):
        return (1,)


class Connection:
    def __init__(self, cursor):
        self._cursor = cursor

    def __enter__(self):
        return self

    def __exit__(self, *args):
        pass

    def cursor(self):
        return self._cursor


class CameraIdStorageTest(unittest.TestCase):
    def test_insert_uses_only_camera_id(self):
        cursor = Cursor()
        context = {
            'camera_id': 'camera-1',
            'recognition_type': 'ENTRY',
            'port_id': 1,
            'voyage_id': 2,
            'voyage_stop_id': 3,
        }
        db = PlateDatabase('test', context, lambda _: Connection(cursor))
        event = {
            'session_id': 'test-session',
            'status': 'manual_review',
            'analysis': {'plate_number': None, 'ocr_confidence': 0, 'reasons': []},
            'recognized_at': datetime.now(timezone.utc),
            'retry_attempts': 0,
            'duration_ms': 0,
        }
        self.assertTrue(db.save(event, b'test')['inserted'])
        sql, params = cursor.calls[0]
        self.assertIn('camera_id', sql)
        self.assertNotIn('camera_code', sql)
        self.assertEqual(params[1], 'camera-1')
        self.assertEqual(sql.count('%s'), len(params))


if __name__ == '__main__':
    unittest.main()

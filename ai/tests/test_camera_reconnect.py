import io
import time
import unittest
from unittest.mock import patch

from camera_gpu_test import LatestCapture


class CameraReconnectTests(unittest.TestCase):
    def test_reconnects_after_stream_closes(self):
        data = b'\xff\xd8test\xff\xd9'
        packet = b'--frame\r\nContent-Length: ' + str(len(data)).encode() + b'\r\n\r\n' + data + b'\r\n'
        calls = []
        def open_stream(*args, **kwargs):
            calls.append(time.monotonic())
            return io.BytesIO(packet)
        capture = LatestCapture('http://camera/video')
        with patch('camera_gpu_test.urllib.request.urlopen', side_effect=open_stream):
            capture.start()
            deadline = time.monotonic() + 3
            while capture.sequence < 2 and time.monotonic() < deadline:
                time.sleep(.01)
            capture.close()
        self.assertGreaterEqual(capture.sequence, 2)
        self.assertGreaterEqual(len(calls), 2)
        self.assertTrue(capture.finished)

    def test_stop_interrupts_reconnect_backoff(self):
        capture = LatestCapture('http://camera/video')
        with patch('camera_gpu_test.urllib.request.urlopen', side_effect=TimeoutError('test')):
            capture.start()
            deadline = time.monotonic() + 2
            while not capture.error and time.monotonic() < deadline:
                time.sleep(.01)
            self.assertIn('재연결', capture.error)
            capture.close()
        self.assertTrue(capture.finished)

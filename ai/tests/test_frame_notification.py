import threading
import time
import unittest
from pathlib import Path
import numpy as np
from camera_runtime import Trial


class FrameNotificationTests(unittest.TestCase):
    def test_inference_completion_sends_without_waiting_for_another_camera_frame(self):
        class Capture:
            finished = False
            def next_jpeg(self, previous):
                raise AssertionError('판독 중에는 추가 카메라 프레임을 기다리면 안 됨')
        trial=Trial('test',Path('.'),'detector','ocr','cpu',640,.25)
        trial.capture=Capture()
        trial.state='판독 중'
        packets=[]
        errors=[]
        def consume():
            try: packets.append(next(trial.stream()))
            except Exception as exc: errors.append(exc)
        thread=threading.Thread(target=consume,daemon=True)
        thread.start()
        with trial.annotation_ready:
            trial.annotated_frame=np.zeros((40,80,3),dtype=np.uint8)
            trial.annotated_sequence=7
            trial.annotated_received_at=time.monotonic()
            trial.annotation_ready.notify_all()
        thread.join(timeout=1)
        self.assertFalse(thread.is_alive(), '추론 결과가 나왔지만 송출이 지연됨')
        self.assertFalse(errors)
        self.assertIn(b'X-AI-Receive-Age-Ms:',packets[0])
        self.assertIn(b'Content-Type: image/jpeg',packets[0])


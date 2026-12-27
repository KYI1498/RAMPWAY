import time
import unittest
from pathlib import Path
from unittest.mock import patch
import numpy as np
from camera_runtime import Trial, RampwayReview, analyze_candidates, FrameTracker

ROOT = Path(__file__).resolve().parents[1]


class Worker:
    def __init__(self): self.items = []
    def submit(self, event, crop): self.items.append((event, crop)); return True


def final(session, plate, seen, status='confirmed'):
    return {
        'track_id': 1, 'session_id': session, 'last_seen': seen, 'status': status,
        'analysis': {'plate_number': plate, 'ocr_confidence': 0.99, 'reasons': []},
        'selected_crop': np.ones((10, 40, 3), dtype=np.uint8),
    }


class OneResultTests(unittest.TestCase):
    def make_trial(self):
        trial = Trial('s', ROOT, 'y', 'o', 'cpu', 320, 0.5)
        trial.db_worker = Worker()
        return trial

    def test_similar_plate_suppressed_for_one_second(self):
        trial = self.make_trial()
        trial._append_final(final('one', '12가3456', 10))
        # 직후 1글자만 다른 오인식 번호판은 차단
        trial._append_final(final('two', '12가3457', 10.2))
        self.assertEqual(len(trial.db_worker.items), 1)
        # 완전히 다른 번호판은 통과
        trial._append_final(final('three', '98나1234', 10.3))
        self.assertEqual(len(trial.db_worker.items), 2)
        # 1초 경과 후에는 다시 허용 (DB 중복 체크는 별도)
        trial.recent_finalized['12가3456'] = time.monotonic() - 1.2
        trial._append_final(final('four', '12가3456', 12))
        self.assertEqual(len(trial.db_worker.items), 3)

    def test_detection_presence_extends_without_ocr_then_allows_reentry(self):
        tracker = FrameTracker(max_age=5, reconnect_min_gap=0)
        box = [5, 5, 65, 20]
        self.assertEqual(tracker.update([box], 0)[0][0], 1)
        tracker.update([], 1.5)
        self.assertEqual(tracker.update([box], 4.9)[0][0], 1)
        self.assertEqual(tracker.update([box], 8)[0][0], 1)
        tracker.update([], 12.9)
        self.assertEqual(tracker.pop_expired(), [])
        self.assertEqual(tracker.update([box], 13)[0][0], 2)
        self.assertEqual(tracker.pop_expired()[0][0], 1)

    def test_same_visual_plate_reconnects_after_large_move_without_ocr(self):
        import cv2
        image = np.full((40, 160, 3), 240, np.uint8)
        cv2.putText(image, '81 5020', (8, 29), cv2.FONT_HERSHEY_SIMPLEX, 0.9, (10, 10, 10), 2)
        feature = FrameTracker.appearance(image)
        self.assertIsNotNone(feature)
        tracker = FrameTracker(max_age=5, reconnect_min_gap=0, appearance_match=True)
        tid, _ = tracker.update([[10, 10, 170, 50]], 0, [feature])[0]
        moved = FrameTracker.appearance(cv2.resize(image, (100, 25)))
        self.assertEqual(tracker.update([[500, 300, 600, 325]], 0.2, [moved])[0][0], tid)
        self.assertEqual(tracker.update([[20, 10, 120, 35]], 5.2, [moved])[0][0], 2)

    def test_duplicate_database_result_does_not_add_frontend_result(self):
        trial = self.make_trial()
        trial._append_final(final('existing', '12가3456', 10))
        trial._db_finished('existing', {'status': 'MANUAL_REVIEW', 'inserted': True})
        trial._append_final(final('duplicate', '12가3456', 11))
        # 1초 이내라 _append_final 단계에서 이미 억제되거나 DUPLICATE 처리 시 제거됨
        trial._db_finished('duplicate', {'status': 'DUPLICATE', 'inserted': False})
        self.assertEqual([item['session_id'] for item in trial.snapshot()['results']], ['existing'])

    def test_pending_and_current_reads_are_not_published_as_final_results(self):
        trial = self.make_trial()
        trial.current = [{'plate': '12가3456'}]
        trial._append_final(final('one', '12가3456', 10))
        self.assertEqual(trial.snapshot(), {'current': [], 'results': []})
        trial._db_finished('one', {'status': 'MANUAL_REVIEW', 'reasons': ['no_matching_vehicle']})
        visible = trial.snapshot()['results']
        self.assertEqual(len(visible), 1)
        self.assertEqual(visible[0]['status'], 'manual_review')
        self.assertEqual(visible[0]['database']['status'], 'MANUAL_REVIEW')
        self.assertTrue(trial.recent_crop('one').startswith(b'\xff\xd8'))

    def test_ten_frames_finalize_once_and_stop_ocr_while_visible(self):
        now = time.monotonic()

        class Capture:
            finished = False
            error = None
            def __init__(self): self.index = 0
            def next(self, previous, cancel_event=None):
                self.index += 1
                if self.index > 13:
                    self.finished = True
                    return None
                return self.index, now + (self.index - 1) * 0.5, np.zeros((40, 80, 3), dtype=np.uint8)

        class Reader:
            calls = 0
            def __init__(self, *args): pass
            def recognize(self, crop):
                Reader.calls += 1
                return {'raw_text': '12가3456', 'ocr_confidence': 0.99}

        trial = self.make_trial()
        trial.capture = Capture()
        detections = [{'bbox': [5, 5, 65, 20], 'detection_confidence': 0.9, 'polygon': None}]
        with patch('camera_runtime.TrOCRReader', Reader), \
             patch('camera_runtime.detections_for', return_value=detections), \
             patch('ultralytics.YOLO', lambda *_: object()):
            trial._run()
        self.assertEqual(Reader.calls, 10)
        self.assertEqual(len(trial.db_worker.items), 1)
        self.assertEqual(len(trial.results), 1)
        self.assertEqual(trial.results[0]['plate'], '12가3456')


if __name__ == '__main__':
    unittest.main()

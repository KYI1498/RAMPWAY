import unittest
from unittest.mock import patch
from types import SimpleNamespace
import numpy as np
from camera_runtime import analyze_candidates, FrameTracker, QualityConfig, RampwayReview, handle_frame
from rampway_db import PlateDatabase


class RampwayFlowTests(unittest.TestCase):
    def setUp(self):
        self.review = RampwayReview(min_detection_conf=0.5, max_images=10, min_images=2)
        self.track = {'seen': 1, 'first_seen': 0}

    def add(self, frame, text, confidence, det_conf=0.9, sharpness=100.0, width=120, height=30):
        crop = np.full((height, width, 3), frame, dtype=np.uint8)
        result = analyze_candidates([{'raw_text': text, 'ocr_confidence': confidence}])
        quality = {'metrics': {'width': width, 'height': height, 'laplacian_variance': sharpness, 'frame_boundary_clipped': False}}
        self.review.keep_image(self.track, crop, quality, {'detection_confidence': det_conf}, frame, frame / 2, result)

    def finish(self):
        return self.review.enqueue(1, self.track, 'source', 2, 'track_lost')

    def test_top_ten_by_sharpness_and_majority_vote(self):
        # 11개 입력: 선명도(laplacian_variance)가 가장 낮은 frame 0은 버려지고 10장 유지
        for n in range(11):
            self.add(n, '12가3456', 0.99, sharpness=10.0 + n)
        images = self.review.state(self.track)['images']
        self.assertEqual(len(images), 10)
        self.assertNotIn(0, [x['frame'] for x in images])
        result = self.finish()
        self.assertEqual(result['analysis']['plate_number'], '12가3456')
        self.assertEqual(result['status'], 'confirmed')
        self.assertEqual(result['retry_attempts'], 0)
        self.assertEqual(int(result['selected_crop'][0, 0, 0]), 10)
        self.assertEqual(result['duration_ms'], 2000)

    def test_majority_vote_ignores_minority_misread(self):
        for n in range(7):
            self.add(n, '12가3456', 0.99, sharpness=50.0 + n)
        for n in range(7, 10):
            self.add(n, '12가3457', 0.99, sharpness=200.0 + n)
        self.assertTrue(self.review.ready(self.track))
        result = self.finish()
        self.assertEqual(result['status'], 'confirmed')
        self.assertEqual(result['analysis']['plate_number'], '12가3456')
        self.assertEqual(result['analysis']['vote_counts']['12가3456'], 7)

    def test_tie_waits_for_more_frames_then_manual_review_on_track_lost(self):
        for n in range(5):
            self.add(n, '12가3456', 0.99, sharpness=100.0)
        for n in range(5, 10):
            self.add(n, '12가3457', 0.99, sharpness=100.0)
        # 5:5 동률이면 ready()가 False로 더 선명한 프레임으로 갱신 대기
        self.assertFalse(self.review.ready(self.track))
        # 차량이 사라지고 1초 경과 시 수동 검토
        result = self.finish()
        self.assertEqual(result['status'], 'manual_review')
        self.assertEqual(result['analysis']['reasons'], ['ordinary_disagreement'])

    def test_low_yolo_confidence_is_ignored(self):
        self.add(1, '12가3456', 0.99, det_conf=0.49)
        self.add(2, '12가3456', 0.99, det_conf=0.49)
        self.assertEqual(len(self.review.state(self.track)['images']), 0)
        self.assertIsNone(self.finish())

    def test_low_ocr_confidence_and_invalid_format_are_ignored(self):
        self.add(1, '310저6075', 0.984)
        self.add(2, '310저6075', 0.754)
        self.add(3, '902서60', 0.99)
        self.add(4, '77044거', 0.99)
        self.add(5, '43거25', 0.99)
        self.assertEqual(len(self.review.state(self.track)['images']), 0)
        self.assertIsNone(self.finish())

    def test_single_valid_frame_is_not_sent_to_frontend(self):
        self.add(1, '12가3456', 0.99)
        self.assertIsNone(self.finish())

    def test_same_frame_does_not_count_twice(self):
        self.add(1, '12가3456', 0.99)
        self.add(1, '12가3456', 0.99)
        self.assertIsNone(self.finish())

    def test_real_handle_frame_connects_ocr_to_buffer(self):
        tracker = FrameTracker(ocr_interval=0.0)
        reader = SimpleNamespace(recognize=lambda image: {'raw_text': '12가3456', 'ocr_confidence': 0.99})
        args = SimpleNamespace(imgsz=320, conf=0.5, yolo_device='cpu', quality_config=QualityConfig(),
                             no_quality_gate=False, calibration=None)
        detector_result = [{'bbox': [5, 5, 65, 20], 'detection_confidence': 0.9, 'polygon': None}]
        with patch('camera_runtime.detections_for', return_value=detector_result):
            for frame, timestamp in enumerate((0.0, 0.05)):
                handle_frame(np.zeros((40, 80, 3), dtype=np.uint8), 'fake', frame, timestamp, None, reader,
                             tracker, None, args, 'test', self.review)
        track = next(iter(tracker.tracks.values()))
        final = self.review.enqueue(1, track, 'fake', 1, 'track_lost')
        self.assertEqual(final['status'], 'confirmed')
        self.assertEqual(final['analysis']['plate_number'], '12가3456')


class FakeCursor:
    def __init__(self, matches, duplicate=None):
        self.matches = matches
        self.commands = []
        self.duplicate = duplicate

    def __enter__(self): return self
    def __exit__(self, *a): pass
    def execute(self, sql, args): self.commands.append((sql, args))
    def fetchall(self): return self.matches

    def fetchone(self):
        if 'SELECT id FROM public.plate_logs' in self.commands[-1][0]:
            return self.duplicate
        return (12,)


class FakeConnection:
    def __init__(self, cursor): self.cur = cursor
    def __enter__(self): return self
    def __exit__(self, *a): pass
    def cursor(self): return self.cur


class DatabaseTests(unittest.TestCase):
    def test_confirmed_plate_queries_database_and_inserts(self):
        review = RampwayReview()
        track = {'seen': 1, 'first_seen': 0}
        for frame, score in [(1, 0.99), (2, 0.985)]:
            result = analyze_candidates([{'raw_text': '12가3456', 'ocr_confidence': score}])
            review.keep_image(track, np.ones((10, 40, 3), dtype=np.uint8), {},
                              {'detection_confidence': 0.9}, frame, frame / 2, result)
        final = review.enqueue(1, track, 'source', 2, 'track_lost')
        cursor = FakeCursor([(5,)])
        db = PlateDatabase('test', {'camera_id': '0', 'recognition_type': 'ENTRY',
                                    'port_id': 1, 'voyage_id': 2, 'voyage_stop_id': 3}, lambda _: FakeConnection(cursor))
        self.assertEqual(db.save(final, b'crop')['status'], 'SUCCESS')
        self.assertEqual(len(cursor.commands), 4)

    def test_disagreement_is_saved_as_manual_review_with_crop(self):
        cursor = FakeCursor([])
        db = PlateDatabase('test', {'camera_id': '0', 'recognition_type': 'ENTRY',
                                    'port_id': 1, 'voyage_id': 2, 'voyage_stop_id': 3}, lambda _: FakeConnection(cursor))
        event = {'status': 'manual_review', 'analysis': {'plate_number': '12가3456', 'ocr_confidence': 0.9,
                 'reasons': ['ordinary_disagreement']}, 'session_id': 's1',
                 'recognized_at': '2026-01-01', 'retry_attempts': 0, 'retry_details': None, 'duration_ms': 50}
        self.assertEqual(db.save(event, b'jpeg-crop')['status'], 'MANUAL_REVIEW')
        self.assertEqual(len(cursor.commands), 3)
        self.assertIn(b'jpeg-crop', cursor.commands[-1][1])

    def test_camera_type_uses_vehicle_state_and_reservation_stops(self):
        for camera, kind, state in [('0', 'ENTRY', 'RESERVED'), ('1', 'LOADING', 'CHECKED_IN'), ('2', 'UNLOADING', 'LOADED')]:
            with self.subTest(kind=kind):
                cursor = FakeCursor([(5,)])
                db = PlateDatabase('test', {'camera_id': camera, 'recognition_type': kind, 'port_id': 1, 'voyage_id': 2, 'voyage_stop_id': 3}, lambda _: FakeConnection(cursor))
                event = {'status': 'confirmed', 'analysis': {'plate_number': '12가3456', 'ocr_confidence': 0.9, 'reasons': []},
                         'session_id': 's1', 'recognized_at': '2026-01-01', 'retry_attempts': 0, 'duration_ms': 50}
                self.assertEqual(db.save(event, b'crop')['status'], 'SUCCESS')
                sql, args = cursor.commands[2]
                self.assertEqual(args[4], state)
                self.assertIn('r.alighting_stop_id=s.id' if camera == '2' else 'r.boarding_stop_id=s.id', sql)
                self.assertNotIn('r.boarding_stop_id=s.id' if camera == '2' else 'r.alighting_stop_id=s.id', sql)

    def test_no_match_goes_to_manual_review_and_stores_only_jpeg(self):
        cursor = FakeCursor([])
        db = PlateDatabase('test', {'camera_id': '0', 'recognition_type': 'ENTRY', 'port_id': 1, 'voyage_id': 2, 'voyage_stop_id': 3}, lambda _: FakeConnection(cursor))
        event = {'status': 'confirmed', 'analysis': {'plate_number': '12가3456', 'ocr_confidence': 0.9, 'reasons': []},
                 'session_id': 's1', 'recognized_at': '2026-01-01', 'retry_attempts': 0, 'duration_ms': 50}
        result = db.save(event, b'jpeg-crop')
        self.assertEqual(result['status'], 'MANUAL_REVIEW')
        self.assertIn('no_matching_vehicle', result['reasons'])
        self.assertIn(b'jpeg-crop', cursor.commands[-1][1])

    def test_duplicate_is_skipped_before_reservation_lookup_or_insert(self):
        for status in ('confirmed', 'manual_review'):
            with self.subTest(status=status):
                cursor = FakeCursor([], duplicate=(91,))
                db = PlateDatabase('test', {'camera_id': '0', 'recognition_type': 'ENTRY', 'port_id': 1, 'voyage_id': 2, 'voyage_stop_id': 3}, lambda _: FakeConnection(cursor))
                event = {'status': status, 'analysis': {'plate_number': '12가-3456', 'ocr_confidence': 0.99, 'reasons': []},
                         'session_id': 'new-session', 'recognized_at': '2026-01-01', 'retry_attempts': 0, 'duration_ms': 50}
                self.assertEqual(db.save(event, b'jpeg'), {'status': 'DUPLICATE', 'inserted': False, 'existing_log_id': 91})
                self.assertEqual(len(cursor.commands), 2)

    def test_mismatched_camera_type_is_rejected(self):
        for camera, kind in [('0', 'LOADING'), ('1', 'ENTRY'), ('2', 'LOADING'), ('9', 'ENTRY')]:
            with self.subTest(camera=camera, kind=kind):
                with self.assertRaises(ValueError):
                    PlateDatabase('test', {'camera_id': camera, 'recognition_type': kind,
                                           'port_id': 1, 'voyage_id': 2, 'voyage_stop_id': 3})


class RuntimeIntegrationTests(unittest.TestCase):
    def test_video_worker_emits_event_at_end_without_camera(self):
        import time
        from pathlib import Path
        from camera_runtime import Trial
        now = time.monotonic()

        class Capture:
            finished = False
            error = None
            def __init__(self): self.index = 0
            def next(self, previous, cancel_event=None):
                self.index += 1
                if self.index > 2:
                    self.finished = True
                    return None
                return self.index, now + (self.index - 1) * 0.5, np.zeros((40, 80, 3), dtype=np.uint8)

        class Reader:
            def __init__(self, *args): pass
            def recognize(self, crop): return {'raw_text': '12가3456', 'ocr_confidence': 0.99}

        trial = Trial('fake', Path(__file__).resolve().parents[1], 'yolo', 'ocr', 'cpu', 320, 0.5)
        trial.capture = Capture()
        detections = [{'bbox': [5, 5, 65, 20], 'detection_confidence': 0.9, 'polygon': None}]
        with patch('camera_runtime.TrOCRReader', Reader), \
             patch('camera_runtime.detections_for', return_value=detections), \
             patch('ultralytics.YOLO', lambda *_: object()):
            trial._run()
        self.assertEqual(len(trial.results), 1)
        self.assertEqual(trial.results[0]['plate'], '12가3456')
        self.assertEqual(trial.results[0]['status'], 'candidate')
        self.assertEqual(trial.results[0]['database']['status'], 'NOT_CONFIGURED')


if __name__ == '__main__':
    unittest.main()

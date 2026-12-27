import unittest
import numpy as np
from camera_runtime import assess_quality, analyze_candidates, FrameTracker


class QualityReviewTests(unittest.TestCase):
    def test_bad_quality_metrics_detected_and_occlusion_is_unknown(self):
        img = np.zeros((10, 20, 3), np.uint8)
        quality = assess_quality(img)
        self.assertEqual(quality['decision'], 'request_better_frame')
        self.assertEqual(quality['metrics']['occlusion'], 'unknown')

    def test_number_hangul_difference_is_suspicion(self):
        result = analyze_candidates([
            {'raw_text': '12가3456', 'ocr_confidence': 0.8},
            {'raw_text': '12 1 3456', 'ocr_confidence': 0.7},
        ])
        self.assertIn('digit_hangul_type_disagreement_suspected', result['reasons'])

    def test_tracking_interval_and_separate_results(self):
        t = FrameTracker(ocr_interval=0.5)
        tracks = t.update([[0, 0, 100, 30], [200, 0, 300, 30]], 0)
        a, b = tracks[0][1], tracks[1][1]
        t.add(a, 0, {'plate_number': '12가3456', 'raw_text': '12가3456', 'ocr_confidence': 0.9, 'reasons': []})
        t.add(b, 0, {'plate_number': '34나5678', 'raw_text': '34나5678', 'ocr_confidence': 0.8, 'reasons': []})
        self.assertFalse(t.due(a, 0.49))
        self.assertTrue(t.due(a, 0.5))
        tracks = t.update([[200, 0, 300, 30], [0, 0, 100, 30]], 0.2)
        self.assertEqual(tracks[0][0], 2)
        self.assertEqual(tracks[1][0], 1)


if __name__ == '__main__':
    unittest.main()

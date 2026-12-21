import unittest
from unittest.mock import patch, Mock
from types import SimpleNamespace
from io import StringIO
from run_quality_review import write_final
import numpy as np
from plate_quality_review import DeferredReview, FrameTracker, RetryConfig, assess_quality, analyze_candidates


class RetryAfterTrackTests(unittest.TestCase):
    def setUp(self):
        self.tracker = FrameTracker(max_age=1)
        self.review = DeferredReview(RetryConfig(target=.985, min_sample_gap=0))
        self.image = np.random.default_rng(1).integers(0, 255, (12, 35, 3), dtype=np.uint8)
        self.quality = assess_quality(self.image)
        self.box = [0, 0, 35, 12]
        self.det = {'bbox': self.box}
        self.track = self.tracker.update([self.box], 0)[0][1]
        self.observe(.85, 0)

    def observe(self, confidence, time):
        result = analyze_candidates([{'raw_text': '12가3456', 'ocr_confidence': confidence}])
        self.review.observe(self.track, result, int(time * 100), time, self.quality, self.det)
        self.review.keep_image(self.track, self.image, self.quality, self.det, int(time * 100), time, result)

    def finish_expired(self, time):
        self.tracker.update([], time)
        for tid, track in self.tracker.pop_expired():
            self.review.enqueue(tid, track, 'video', time, 'track_lost')

    def test_short_gap_and_active_track_do_not_retry(self):
        self.tracker.update([self.box], .5)
        self.finish_expired(1.4)
        self.assertFalse(self.review.pending)
        self.tracker.update([self.box], 1.45)
        self.assertFalse(self.review.pending)
        self.finish_expired(2.46)
        self.assertEqual(len(self.review.pending), 1)
        self.assertTrue(self.review.pending[0]['ended'])

    def test_short_lived_plate_keeps_image_until_expiry(self):
        self.finish_expired(.3)
        self.assertFalse(self.review.pending)
        self.finish_expired(1.01)
        self.assertEqual(len(self.review.pending), 1)
        with patch('plate_quality_review.enhance_plate', lambda image: image):
            result = self.review.step(lambda _: {'raw_text': '12가3456', 'ocr_confidence': .99})
        self.assertEqual(result['status'], 'confirmed')
        self.assertEqual(result['retry_attempts'], 1)

    def test_target_met_means_no_retry_even_at_end(self):
        self.observe(.985, .1)
        tid, track = self.tracker.finish()[0]
        result = self.review.enqueue(tid, track, 'video', 1, 'video_end')
        self.assertEqual(result['retry_attempts'], 0)
        self.assertFalse(self.review.pending)

    def test_below_80_does_not_retry_and_remains_review(self):
        self.track = {'seen': 0.0}
        self.observe(.7999, 0)
        final=self.review.enqueue(7,self.track,'video',1,'video_end')
        self.assertEqual(final['retry_attempts'],0)
        self.assertEqual(final['status'],'retry_skipped_low_confidence')
        self.assertFalse(final['analysis']['review_required'])
        self.assertIn('retry_below_min_confidence',final['analysis']['reasons'])
        self.assertFalse(self.review.pending)

    def test_skipped_track_not_written_to_final_or_review_queue(self):
        self.track={'seen':0.0}
        self.observe(.79,0)
        final=self.review.enqueue(7,self.track,'video',1,'video_end')
        output=StringIO();store=Mock()
        write_final(final,output,store,'run',SimpleNamespace(calibration=None,ocr='a',retry_ocr='b'))
        self.assertEqual(output.getvalue(),'')
        store.put.assert_not_called()

    def test_eligible_track_written_to_final_and_review_queue(self):
        self.track={'seen':0.0}
        self.observe(.8,0)
        self.review.enqueue(7,self.track,'video',1,'video_end')
        with patch('plate_quality_review.enhance_plate',lambda image:image):
            final=self.review.step(lambda _: {'raw_text':'12가3457','ocr_confidence':.9})
        output=StringIO();store=Mock()
        write_final(final,output,store,'run',SimpleNamespace(calibration=None,ocr='a',retry_ocr='b'))
        self.assertIn('manual_review',output.getvalue())
        store.put.assert_called_once()

    def test_80_exactly_allows_one_retry(self):
        self.track = {'seen': 0.0}
        self.observe(.8, 0)
        self.assertIsNone(self.review.enqueue(7,self.track,'video',1,'video_end'))
        self.assertEqual(len(self.review.pending),1)

    def test_no_ocr_does_not_retry(self):
        track={'seen':0.0}
        final=self.review.enqueue(8,track,'video',1,'video_end')
        self.assertEqual(final['retry_attempts'],0)
        self.assertEqual(final['status'],'retry_skipped_low_confidence')
        self.assertFalse(final['analysis']['confirmed'])
        self.assertIsNone(final['max_ordinary_confidence'])
        self.assertIn('retry_below_min_confidence',final['analysis']['reasons'])

    def test_reconnect_moving_track_and_wait_again(self):
        tracker=FrameTracker(max_age=1)
        boxes=[[284,160,338,176],[295,160,355,179],[318,167,364,185],[329,171,378,187],[334,171,387,189],[346,171,405,191]]
        times=[15.495,15.661,15.745,15.828,15.911,15.995]
        for box,t in zip(boxes,times):
            self.assertEqual(tracker.update([box],t)[0][0],1)
        tracker.update([],16.3)
        tid,track=tracker.update([[427,191,488,215]],16.578)[0]
        self.assertEqual(tid,1)
        tracker.update([],17.5)
        self.assertFalse(tracker.pop_expired())
        tracker.update([],17.6)
        self.assertEqual(tracker.pop_expired()[0][0],1)

    def test_ambiguous_reconnection_is_not_guessed(self):
        tracker=FrameTracker(max_age=1)
        tracker.update([[0,0,40,20],[70,0,110,20]],0)
        ids=[x[0] for x in tracker.update([[34,0,74,20]],.5)]
        self.assertNotIn(ids[0],[1,2])

    def test_below_target_is_retried_at_end(self):
        self.observe(.984, .1)
        tid, track = self.tracker.finish()[0]
        self.assertIsNone(self.review.enqueue(tid, track, 'video', 1, 'video_end'))
        self.assertEqual(len(self.review.pending), 1)


if __name__ == '__main__':
    unittest.main()


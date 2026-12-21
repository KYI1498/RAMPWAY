import unittest
from plate_quality_review import FrameTracker

class TrackingTests(unittest.TestCase):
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


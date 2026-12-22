import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch
import numpy as np
from camera_runtime import Trial
from rampway_review import RampwayReview
from plate_quality_review import analyze_candidates

ROOT = Path(__file__).resolve().parents[1]

class Worker:
    def __init__(self): self.items=[]
    def submit(self,event,crop): self.items.append((event,crop)); return True

def final(session, plate, seen, status='confirmed'):
    return {'track_id':1,'session_id':session,'last_seen':seen,'status':status,
            'analysis':{'plate_number':plate,'ocr_confidence':.99,'reasons':[]},
            'selected_crop':np.ones((10,40,3),dtype=np.uint8)}

class OneResultTests(unittest.TestCase):
    def make_trial(self):
        trial=Trial('s',ROOT,'y','o','cpu',320,.25)
        trial.db_worker=Worker()
        return trial

    def test_dedup_tracks_extends_while_seen_then_allows_five_second_reentry(self):
        trial=self.make_trial()
        trial._append_final(final('one','12가3456',10))
        trial._append_final(final('two','12가3456',14.9))
        self.assertEqual(len(trial.db_worker.items),1)
        trial._observe_recent_plate('12가3456',19)
        trial._append_final(final('three','12가3456',23.9))
        self.assertEqual(len(trial.db_worker.items),1)
        trial._append_final(final('four','12가3456',28.9))
        self.assertEqual(len(trial.db_worker.items),2)

    def test_other_plate_and_camera_are_independent_and_unknown_is_not_silenced(self):
        trial=self.make_trial(); other=self.make_trial()
        trial._append_final(final('one','12가3456',10))
        trial._append_final(final('two','12가3457',10))
        trial._append_final(final('unknown1','',10,'manual_review'))
        trial._append_final(final('unknown2','',10,'manual_review'))
        other._append_final(final('same-on-other-camera','12가3456',10))
        self.assertEqual(len(trial.db_worker.items),4)
        self.assertEqual(len(other.db_worker.items),1)

    def test_database_failure_does_not_mark_a_successful_dedup(self):
        trial=self.make_trial()
        trial._append_final(final('one','12가3456',10))
        trial._db_finished('one',{'status':'DB_ERROR'})
        trial._append_final(final('two','12가3456',11))
        self.assertEqual(len(trial.db_worker.items),2)
        self.assertEqual(trial.results[0]['status'],'db_error')

    def test_pending_and_current_reads_are_not_published_as_final_results(self):
        trial=self.make_trial();trial.current=[{'plate':'12가3456'}]
        trial._append_final(final('one','12가3456',10))
        self.assertEqual(trial.snapshot(),{'current':[],'results':[]})
        trial._db_finished('one',{'status':'MANUAL_REVIEW','reasons':['no_matching_vehicle']})
        visible=trial.snapshot()['results']
        self.assertEqual(len(visible),1)
        self.assertEqual(visible[0]['status'],'manual_review')
        self.assertEqual(visible[0]['database']['status'],'MANUAL_REVIEW')
        self.assertTrue(trial.recent_crop('one').startswith(b'\xff\xd8'))

    def test_unmatched_vehicle_manual_result_is_suppressed_during_same_presence(self):
        trial=self.make_trial()
        trial._append_final(final('one','12가3456',10))
        trial._db_finished('one',{'status':'MANUAL_REVIEW','reasons':['no_matching_vehicle']})
        trial._append_final(final('two','12가3456',12))
        self.assertEqual(len(trial.db_worker.items),1)
        self.assertEqual(len(trial.results),1)

    def test_disagreeing_ocr_is_not_suppressed_as_same_car(self):
        trial=self.make_trial()
        trial._append_final(final('one','12가3456',10))
        uncertain=final('two','12가3456',11,'manual_review')
        uncertain['analysis']['candidates']=[{'valid':True,'plate_number':'12가3456'},
                                               {'valid':True,'plate_number':'12가3457'}]
        trial._append_final(uncertain)
        self.assertEqual(len(trial.db_worker.items),2)

    def test_equal_confidence_keeps_earliest_image(self):
        review=RampwayReview();track={'seen':4,'first_seen':0}
        result=analyze_candidates([{'raw_text':'12가3456','ocr_confidence':.99}])
        for frame,timestamp in [(3,3.),(1,1.)]:
            review.keep_image(track,np.full((10,40,3),frame,np.uint8),{},
                              {'detection_confidence':.9},frame,timestamp,result)
        event=review.enqueue(1,track,'source',4,'track_lost')
        self.assertEqual(event['status'],'confirmed')
        self.assertEqual(int(event['selected_crop'][0,0,0]),1)
        self.assertIsNone(review.enqueue(1,track,'source',5,'track_lost'))

    def test_ten_frames_finalize_once_and_stop_ocr_while_visible(self):
        import time
        now=time.monotonic()
        class Capture:
            finished=False; error=None
            def __init__(self): self.index=0
            def next(self,previous):
                self.index+=1
                if self.index>13: self.finished=True; return None
                return self.index,now+(self.index-1)*.5,np.zeros((40,80,3),dtype=np.uint8)
        class Reader:
            calls=0
            def __init__(self,*args): pass
            def recognize(self,crop):
                Reader.calls+=1
                return {'raw_text':'12가3456','ocr_confidence':.99}
        trial=self.make_trial();trial.capture=Capture()
        detections=[{'bbox':[5,5,65,20],'detection_confidence':.9,'polygon':None}]
        with patch('run_quality_review.TrOCRReader',Reader), \
             patch('run_quality_review.detections_for',return_value=detections), \
             patch('ultralytics.YOLO',lambda *_:object()):
            trial._run()
        self.assertEqual(Reader.calls,10)
        self.assertEqual(len(trial.db_worker.items),1)
        self.assertEqual(len(trial.results),1)
        self.assertEqual(trial.results[0]['plate'],'12가3456')
        self.assertTrue(trial.db_worker.items[0][1].startswith(b'\xff\xd8'))

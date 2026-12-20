import unittest
from unittest.mock import patch
from types import SimpleNamespace
import numpy as np
from plate_quality_review import analyze_candidates, FrameTracker, QualityConfig
from rampway_review import RampwayReview
from rampway_db import PlateDatabase
from run_quality_review import handle_frame


class RampwayFlowTests(unittest.TestCase):
    def setUp(self):
        self.review = RampwayReview()
        self.track = {'seen': 1, 'first_seen': 0}

    def add(self, frame, text, confidence):
        crop = np.full((12, 60, 3), frame, dtype=np.uint8)
        result = analyze_candidates([{'raw_text':text,'ocr_confidence':confidence}])
        self.review.keep_image(self.track,crop,{}, {'detection_confidence':.9},frame,frame/2,result)

    def finish(self):
        return self.review.enqueue(1,self.track,'source',2,'track_lost')

    def test_top_ten_and_two_agree(self):
        for n in range(11): self.add(n, '12가3456', .50+n/100)
        images=self.review.state(self.track)['images']
        self.assertEqual(len(images),10)
        self.assertNotIn(0,[x['frame'] for x in images])
        result=self.finish()
        self.assertEqual(result['analysis']['plate_number'],'12가3456')
        self.assertEqual(result['status'],'confirmed')
        self.assertEqual(result['retry_attempts'],0)
        self.assertEqual(int(result['selected_crop'][0,0,0]),10)

    def test_disagreement_retry_once_and_selected_crop_matches(self):
        self.add(1,'12가3456',.9);self.add(2,'12가3457',.8)
        self.assertIsNone(self.finish())
        result=self.review.step(lambda _: {'raw_text':'12가3457','ocr_confidence':.95})
        self.assertEqual(result['analysis']['plate_number'],'12가3457')
        self.assertEqual(int(result['selected_crop'][0,0,0]),2)
        self.assertEqual(result['retry_attempts'],1)
        self.assertIsNone(self.review.step(lambda _: self.fail('more than one retry')))

    def test_insufficient_and_retry_disagreement(self):
        self.add(1,'12가3456',.9)
        self.assertEqual(self.finish()['analysis']['reasons'],['insufficient_frames'])
        self.setUp();self.add(1,'12가3456',.9);self.add(2,'12가3457',.8);self.finish()
        event=self.review.step(lambda _: {'raw_text':'12가3458','ocr_confidence':.9})
        self.assertEqual(event['status'],'manual_review')
        self.assertEqual(event['analysis']['reasons'],['retry_disagreement'])

    def test_invalid_and_valid_disagreement_can_be_retried(self):
        self.add(1,'1234',.9);self.add(2,'12가3457',.8)
        self.assertIsNone(self.finish())
        result=self.review.step(lambda _: {'raw_text':'12가3457','ocr_confidence':.9})
        self.assertEqual(result['analysis']['plate_number'],'12가3457')
        self.assertEqual(result['status'],'confirmed')

    def test_real_handle_frame_connects_ocr_to_buffer(self):
        tracker=FrameTracker(ocr_interval=.5)
        reader=SimpleNamespace(recognize=lambda image:{'raw_text':'12가3456','ocr_confidence':.9})
        args=SimpleNamespace(imgsz=320,conf=.25,yolo_device='cpu',quality_config=QualityConfig(),
                             no_quality_gate=False,calibration=None)
        detector_result=[{'bbox':[5,5,65,20],'detection_confidence':.9,'polygon':None}]
        with patch('run_quality_review.detections_for',return_value=detector_result):
            for frame,timestamp in enumerate((0.,.5)):
                handle_frame(np.zeros((40,80,3),dtype=np.uint8),'fake',frame,timestamp,None,reader,
                             tracker,None,args,'test',self.review)
        track=next(iter(tracker.tracks.values()))
        final=self.review.enqueue(1,track,'fake',1,'track_lost')
        self.assertEqual(final['status'],'confirmed')
        self.assertEqual(final['analysis']['plate_number'],'12가3456')


class FakeCursor:
    def __init__(self, matches): self.matches=matches;self.commands=[]
    def __enter__(self): return self
    def __exit__(self,*a): pass
    def execute(self, sql, args): self.commands.append((sql,args))
    def fetchall(self): return self.matches
    def fetchone(self): return (12,)

class FakeConnection:
    def __init__(self, cursor): self.cur=cursor
    def __enter__(self): return self
    def __exit__(self,*a): pass
    def cursor(self): return self.cur


class DatabaseTests(unittest.TestCase):
    def test_camera_type_uses_vehicle_state_and_reservation_stops(self):
        for kind,state in [('ENTRY','RESERVED'),('LOADING','CHECKED_IN'),('UNLOADING','LOADED')]:
            with self.subTest(kind=kind):
                cursor=FakeCursor([(5,)])
                db=PlateDatabase('test', {'camera_code':'0','recognition_type':kind,'port_id':1,'voyage_id':2,'voyage_stop_id':3},lambda _:FakeConnection(cursor))
                event={'status':'confirmed','analysis':{'plate_number':'12가3456','ocr_confidence':.9,'reasons':[]},
                       'session_id':'s1','recognized_at':'2026-01-01','retry_attempts':0,'duration_ms':50}
                self.assertEqual(db.save(event,b'crop')['status'],'SUCCESS')
                sql,args=cursor.commands[0]
                self.assertEqual(args[4],state)
                self.assertIn('r.boarding_stop_id=s.id',sql)
                self.assertIn('r.alighting_stop_id=s.id',sql)
                self.assertNotIn('rv.boarding_order',sql)
                self.assertNotIn('rv.alighting_order',sql)

    def test_no_match_goes_to_manual_review_and_stores_only_jpeg(self):
        cursor=FakeCursor([])
        db=PlateDatabase('test', {'camera_code':'1','recognition_type':'ENTRY','port_id':1,'voyage_id':2,'voyage_stop_id':3},lambda _:FakeConnection(cursor))
        event={'status':'confirmed','analysis':{'plate_number':'12가3456','ocr_confidence':.9,'reasons':[]},
               'session_id':'s1','recognized_at':'2026-01-01','retry_attempts':0,'duration_ms':50}
        result=db.save(event,b'jpeg-crop')
        self.assertEqual(result['status'],'MANUAL_REVIEW')
        self.assertIn('no_matching_vehicle',result['reasons'])
        self.assertIn(b'jpeg-crop',cursor.commands[-1][1])
        self.assertIn('ON CONFLICT (recognition_session_id) DO NOTHING',cursor.commands[-1][0])
        insert_sql, insert_args = cursor.commands[-1]
        self.assertIn('camera_code', insert_sql)
        self.assertNotIn('camera_id', insert_sql)
        self.assertEqual(insert_args[1], '1')

    def test_saved_crop_uses_camera_code_only(self):
        cursor=FakeCursor([])
        cursor.fetchone=lambda: (b'crop', 'image/jpeg')
        db=PlateDatabase('test', {'camera_code':'0','recognition_type':'ENTRY','port_id':1,'voyage_id':2,'voyage_stop_id':3},lambda _:FakeConnection(cursor))
        self.assertEqual(db.read_crop('s1'),(b'crop','image/jpeg'))
        self.assertIn('camera_code=%s',cursor.commands[0][0])
        self.assertNotIn('camera_id',cursor.commands[0][0])

    def test_unique_match_is_candidate_for_backend(self):
        cursor=FakeCursor([(5,)])
        db=PlateDatabase('test', {'camera_code':'1','recognition_type':'ENTRY','port_id':1,'voyage_id':2,'voyage_stop_id':3},lambda _:FakeConnection(cursor))
        event={'status':'confirmed','analysis':{'plate_number':'12가3456','ocr_confidence':.9,'reasons':[]},
               'session_id':'s1','recognized_at':'2026-01-01','retry_attempts':0,'duration_ms':50}
        self.assertEqual(db.save(event,b'jpeg')['status'],'SUCCESS')


class RuntimeIntegrationTests(unittest.TestCase):
    def test_video_worker_emits_event_at_end_without_camera(self):
        import time
        from camera_runtime import Trial
        now=time.monotonic()
        class Capture:
            finished=False
            error=None
            def __init__(self): self.index=0
            def next(self,previous):
                self.index+=1
                if self.index>2:
                    self.finished=True
                    return None
                return self.index, now+(self.index-1)*.5, np.zeros((40,80,3),dtype=np.uint8)
        class Reader:
            def __init__(self,*args): pass
            def recognize(self,crop): return {'raw_text':'12가3456','ocr_confidence':.9}
        class Retry:
            def __init__(self,*args): self.reader=None
            def recognize(self,crop): raise AssertionError('unexpected retry')
        trial=Trial('fake',None,'yolo','ocr','retry','cpu',320,.25)
        from pathlib import Path
        trial.project=Path(__file__).resolve().parents[1]
        trial.capture=Capture()
        detections=[{'bbox':[5,5,65,20],'detection_confidence':.9,'polygon':None}]
        with patch('run_quality_review.TrOCRReader',Reader), patch('run_quality_review.LazyRetryReader',Retry), \
             patch('run_quality_review.detections_for',return_value=detections), patch('ultralytics.YOLO',lambda *_:object()):
            trial._run()
        self.assertEqual(len(trial.results),1)
        self.assertEqual(trial.results[0]['plate'],'12가3456')
        self.assertEqual(trial.results[0]['status'],'candidate')
        self.assertEqual(trial.results[0]['database']['status'],'NOT_CONFIGURED')


if __name__ == '__main__': unittest.main()

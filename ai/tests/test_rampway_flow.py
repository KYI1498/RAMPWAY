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
        for n in range(11): self.add(n, '12가3456', .989+n/1000)
        images=self.review.state(self.track)['images']
        self.assertEqual(len(images),10)
        self.assertNotIn(0,[x['frame'] for x in images])
        result=self.finish()
        self.assertEqual(result['analysis']['plate_number'],'12가3456')
        self.assertEqual(result['status'],'confirmed')
        self.assertEqual(result['retry_attempts'],0)
        self.assertEqual(int(result['selected_crop'][0,0,0]),10)
        self.assertEqual(result['duration_ms'],2000)

    def test_disagreement_goes_directly_to_manual_review(self):
        self.add(1,'12가3456',.9); self.add(2,'12가3457',.8)
        result=self.finish()
        self.assertEqual(result['status'],'manual_review')
        self.assertEqual(result['analysis']['reasons'],['ordinary_disagreement'])
        self.assertEqual(result['retry_attempts'],0)
        self.assertEqual(int(result['selected_crop'][0,0,0]),1)

    def test_single_or_invalid_results_require_review(self):
        self.add(1,'12가3456',.9)
        self.assertEqual(self.finish()['analysis']['reasons'],['insufficient_frames'])
        self.setUp(); self.add(1,'1234',.9); self.add(2,'1234',.8)
        self.assertEqual(self.finish()['analysis']['reasons'],['invalid_plate_format'])

    def test_both_confidences_must_reach_threshold_without_rounding(self):
        for scores, expected in [((.985, .985), 'confirmed'),
                                 ((.9999, .9849999), 'manual_review'),
                                 ((.9849, .9848), 'manual_review')]:
            with self.subTest(scores=scores):
                self.setUp()
                self.add(1, '12가3456', scores[0]); self.add(2, '12가3456', scores[1])
                result=self.finish()
                self.assertEqual(result['status'], expected)
                if expected == 'manual_review':
                    self.assertIn('ocr_confidence_below_threshold',result['analysis']['reasons'])
                    self.assertEqual(int(result['selected_crop'][0,0,0]),1)

    def test_same_frame_does_not_count_twice(self):
        self.add(1, '12가3456', .99); self.add(1, '12가3456', .99)
        self.assertEqual(self.finish()['analysis']['reasons'], ['insufficient_frames'])

    def test_real_handle_frame_connects_ocr_to_buffer(self):
        tracker=FrameTracker(ocr_interval=.5)
        reader=SimpleNamespace(recognize=lambda image:{'raw_text':'12가3456','ocr_confidence':.99})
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
    def __init__(self, matches, duplicate=None): self.matches=matches;self.commands=[];self.duplicate=duplicate
    def __enter__(self): return self
    def __exit__(self,*a): pass
    def execute(self, sql, args): self.commands.append((sql,args))
    def fetchall(self): return self.matches
    def fetchone(self):
        if 'SELECT id FROM public.plate_logs' in self.commands[-1][0]: return self.duplicate
        return (12,)

class FakeConnection:
    def __init__(self, cursor): self.cur=cursor
    def __enter__(self): return self
    def __exit__(self,*a): pass
    def cursor(self): return self.cur


class DatabaseTests(unittest.TestCase):
    def test_threshold_gates_database_lookup(self):
        for second, expected, expected_queries in [(.985, 'SUCCESS', 2), (.9849, 'MANUAL_REVIEW', 1)]:
            with self.subTest(second=second):
                review=RampwayReview()
                track={'seen': 1, 'first_seen': 0}
                for frame, score in [(1, .99), (2, second)]:
                    result=analyze_candidates([{'raw_text':'12가3456','ocr_confidence':score}])
                    review.keep_image(track, np.ones((10,40,3),dtype=np.uint8), {},
                                      {'detection_confidence':.9}, frame, frame/2, result)
                final=review.enqueue(1,track,'source',2,'track_lost')
                cursor=FakeCursor([(5,)])
                db=PlateDatabase('test', {'camera_id':'0','recognition_type':'ENTRY',
                                         'port_id':1,'voyage_id':2,'voyage_stop_id':3},lambda _:FakeConnection(cursor))
                self.assertEqual(db.save(final,b'crop')['status'],expected)
                self.assertEqual(len(cursor.commands),expected_queries+2)

    def test_disagreement_is_saved_as_manual_review_with_crop(self):
        cursor=FakeCursor([])
        db=PlateDatabase('test', {'camera_id':'0','recognition_type':'ENTRY',
                                 'port_id':1,'voyage_id':2,'voyage_stop_id':3},lambda _:FakeConnection(cursor))
        event={'status':'manual_review', 'analysis':{'plate_number':'12가3456','ocr_confidence':.9,
               'reasons':['ordinary_disagreement']}, 'session_id':'s1',
               'recognized_at':'2026-01-01', 'retry_attempts':0, 'retry_details':None, 'duration_ms':50}
        self.assertEqual(db.save(event,b'jpeg-crop')['status'],'MANUAL_REVIEW')
        self.assertEqual(len(cursor.commands),3)  # 중복 조회 뒤 예약 일치 조회 없이 검토 대상으로 저장
        self.assertIn(b'jpeg-crop',cursor.commands[-1][1])

    def test_camera_type_uses_vehicle_state_and_reservation_stops(self):
        for camera,kind,state in [('0','ENTRY','RESERVED'),('1','LOADING','CHECKED_IN'),('2','UNLOADING','LOADED')]:
            with self.subTest(kind=kind):
                cursor=FakeCursor([(5,)])
                db=PlateDatabase('test', {'camera_id':camera,'recognition_type':kind,'port_id':1,'voyage_id':2,'voyage_stop_id':3},lambda _:FakeConnection(cursor))
                event={'status':'confirmed','analysis':{'plate_number':'12가3456','ocr_confidence':.9,'reasons':[]},
                       'session_id':'s1','recognized_at':'2026-01-01','retry_attempts':0,'duration_ms':50}
                self.assertEqual(db.save(event,b'crop')['status'],'SUCCESS')
                sql,args=cursor.commands[2]
                self.assertEqual(args[4],state)
                self.assertIn('r.alighting_stop_id=s.id' if camera == '2' else 'r.boarding_stop_id=s.id',sql)
                self.assertNotIn('r.boarding_stop_id=s.id' if camera == '2' else 'r.alighting_stop_id=s.id',sql)
                self.assertNotIn('rv.boarding_order',sql)
                self.assertNotIn('rv.alighting_order',sql)

    def test_no_match_goes_to_manual_review_and_stores_only_jpeg(self):
        cursor=FakeCursor([])
        db=PlateDatabase('test', {'camera_id':'0','recognition_type':'ENTRY','port_id':1,'voyage_id':2,'voyage_stop_id':3},lambda _:FakeConnection(cursor))
        event={'status':'confirmed','analysis':{'plate_number':'12가3456','ocr_confidence':.9,'reasons':[]},
               'session_id':'s1','recognized_at':'2026-01-01','retry_attempts':0,'duration_ms':50}
        result=db.save(event,b'jpeg-crop')
        self.assertEqual(result['status'],'MANUAL_REVIEW')
        self.assertIn('no_matching_vehicle',result['reasons'])
        self.assertIn(b'jpeg-crop',cursor.commands[-1][1])
        self.assertIn('ON CONFLICT (recognition_session_id) DO NOTHING',cursor.commands[-1][0])
        insert_sql, insert_args = cursor.commands[-1]
        self.assertIn('camera_id', insert_sql)
        self.assertNotIn('camera_code', insert_sql)
        self.assertEqual(insert_args[1], '0')

    def test_saved_crop_uses_camera_id_only(self):
        cursor=FakeCursor([])
        cursor.fetchone=lambda: (b'crop', 'image/jpeg')
        db=PlateDatabase('test', {'camera_id':'0','recognition_type':'ENTRY','port_id':1,'voyage_id':2,'voyage_stop_id':3},lambda _:FakeConnection(cursor))
        self.assertEqual(db.read_crop('s1'),(b'crop','image/jpeg'))
        self.assertIn('camera_id=%s',cursor.commands[0][0])
        self.assertNotIn('camera_code',cursor.commands[0][0])

    def test_unique_match_is_candidate_for_backend(self):
        cursor=FakeCursor([(5,)])
        db=PlateDatabase('test', {'camera_id':'0','recognition_type':'ENTRY','port_id':1,'voyage_id':2,'voyage_stop_id':3},lambda _:FakeConnection(cursor))
        event={'status':'confirmed','analysis':{'plate_number':'12가3456','ocr_confidence':.9,'reasons':[]},
               'session_id':'s1','recognized_at':'2026-01-01','retry_attempts':0,'duration_ms':50}
        self.assertEqual(db.save(event,b'jpeg')['status'],'SUCCESS')

    def test_duplicate_is_skipped_before_reservation_lookup_or_insert(self):
        for status in ('confirmed', 'manual_review'):
            with self.subTest(status=status):
                cursor=FakeCursor([],duplicate=(91,))
                db=PlateDatabase('test', {'camera_id':'0','recognition_type':'ENTRY','port_id':1,'voyage_id':2,'voyage_stop_id':3},lambda _:FakeConnection(cursor))
                event={'status':status,'analysis':{'plate_number':'12가-3456','ocr_confidence':.99,'reasons':[]},
                       'session_id':'new-session','recognized_at':'2026-01-01','retry_attempts':0,'duration_ms':50}
                self.assertEqual(db.save(event,b'jpeg'),{'status':'DUPLICATE','inserted':False,'existing_log_id':91})
                self.assertEqual(len(cursor.commands),2)
                self.assertIn('pg_advisory_xact_lock',cursor.commands[0][0])
                self.assertEqual(cursor.commands[1][1],(2,3,'ENTRY','12가3456'))
                self.assertIn('corrected_plate_number',cursor.commands[1][0])

    def test_mismatched_camera_type_is_rejected(self):
        for camera, kind in [('0','LOADING'), ('1','ENTRY'), ('2','LOADING'), ('9','ENTRY')]:
            with self.subTest(camera=camera, kind=kind):
                with self.assertRaises(ValueError):
                    PlateDatabase('test', {'camera_id':camera,'recognition_type':kind,
                                          'port_id':1,'voyage_id':2,'voyage_stop_id':3})


class RuntimeIntegrationTests(unittest.TestCase):
    def test_video_worker_emits_event_at_end_without_camera(self):
        import time
        from camera_runtime import Trial
        now=time.monotonic()
        class Capture:
            finished=False
            error=None
            def __init__(self): self.index=0
            def next(self,previous,cancel_event=None):
                self.index+=1
                if self.index>2:
                    self.finished=True
                    return None
                return self.index, now+(self.index-1)*.5, np.zeros((40,80,3),dtype=np.uint8)
        class Reader:
            def __init__(self,*args): pass
            def recognize(self,crop): return {'raw_text':'12가3456','ocr_confidence':.99}
        trial=Trial('fake',None,'yolo','ocr','cpu',320,.25)
        from pathlib import Path
        trial.project=Path(__file__).resolve().parents[1]
        trial.capture=Capture()
        detections=[{'bbox':[5,5,65,20],'detection_confidence':.9,'polygon':None}]
        with patch('run_quality_review.TrOCRReader',Reader), \
             patch('run_quality_review.detections_for',return_value=detections), patch('ultralytics.YOLO',lambda *_:object()):
            trial._run()
        self.assertEqual(len(trial.results),1)
        self.assertEqual(trial.results[0]['plate'],'12가3456')
        self.assertEqual(trial.results[0]['status'],'candidate')
        self.assertEqual(trial.results[0]['database']['status'],'NOT_CONFIGURED')


if __name__ == '__main__': unittest.main()

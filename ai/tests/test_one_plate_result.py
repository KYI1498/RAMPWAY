import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch
import numpy as np
from camera_runtime import Trial
from rampway_review import RampwayReview
from plate_quality_review import analyze_candidates, FrameTracker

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

    def test_detection_presence_extends_without_ocr_then_allows_five_second_reentry(self):
        tracker=FrameTracker(max_age=5, reconnect_min_gap=0)
        box=[5,5,65,20]
        self.assertEqual(tracker.update([box],0)[0][0],1)
        tracker.update([],1.5)
        self.assertEqual(tracker.update([box],4.9)[0][0],1)
        self.assertEqual(tracker.update([box],8)[0][0],1)
        tracker.update([],12.9)
        self.assertEqual(tracker.pop_expired(),[])
        self.assertEqual(tracker.update([box],13)[0][0],2)
        self.assertEqual(tracker.pop_expired()[0][0],1)

    def test_same_visual_plate_reconnects_after_large_move_without_ocr(self):
        import cv2
        image=np.full((40,160,3),240,np.uint8)
        cv2.putText(image,'81 5020',(8,29),cv2.FONT_HERSHEY_SIMPLEX,.9,(10,10,10),2)
        feature=FrameTracker.appearance(image)
        self.assertIsNotNone(feature)
        tracker=FrameTracker(max_age=5,reconnect_min_gap=0,appearance_match=True)
        tid,track=tracker.update([[10,10,170,50]],0,[feature])[0]
        # 위치가 겹치지도 않고 이동 예측 범위 밖이지만 동일한 영상 패턴이다.
        moved=FrameTracker.appearance(cv2.resize(image,(100,25)))
        self.assertEqual(tracker.update([[500,300,600,325]],.2,[moved])[0][0],tid)
        self.assertEqual(tracker.update([[20,10,120,35]],5.2,[moved])[0][0],2)

    def test_ambiguous_visual_matches_do_not_join_distinct_tracks(self):
        vector=np.array([1,0],dtype=np.float32)
        tracker=FrameTracker(max_age=5,reconnect_min_gap=0,appearance_match=True)
        tracker.update([[0,0,40,15],[200,0,240,15]],0,[vector,vector])
        tid,_=tracker.update([[500,300,540,315]],1,[vector])[0]
        self.assertEqual(tid,3)

    def test_verified_new_track_reconnects_to_finalized_track_without_new_event(self):
        tracker=FrameTracker(max_age=5, reconnect_min_gap=0)
        review=RampwayReview()
        old_id,old=tracker.update([[0,0,60,20]],0)[0]
        result=analyze_candidates([{'raw_text':'12가3456','ocr_confidence':.99}])
        for frame in (1,2):
            review.keep_image(old,np.zeros((20,60,3),np.uint8),{}, {'detection_confidence':.9},frame,frame/2,result)
        first=review.enqueue(old_id,old,'source',1,'buffer_full')
        new_id,new=tracker.update([[500,300,560,320]],2)[0]
        for frame in (3,4):
            review.keep_image(new,np.zeros((20,60,3),np.uint8),{}, {'detection_confidence':.9},frame,frame/2,result)
        plates=[{'track_id':new_id,'analysis':review.summary(new)}]
        review.reconnect_finalized(tracker,plates)
        self.assertEqual(plates[0]['track_id'],old_id)
        self.assertTrue(review.is_finalized(tracker.tracks[old_id]))
        self.assertEqual(review.state(tracker.tracks[old_id])['session_id'],first['session_id'])
        self.assertIsNone(review.enqueue(old_id,tracker.tracks[old_id],'source',2,'track_lost'))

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

    def test_duplicate_database_result_does_not_add_frontend_result(self):
        trial=self.make_trial()
        trial._append_final(final('existing','12가3456',10))
        trial._db_finished('existing',{'status':'MANUAL_REVIEW','inserted':True})
        trial._append_final(final('duplicate','12가3456',11))
        self.assertIsNotNone(trial.recent_crop('duplicate'))
        trial._db_finished('duplicate',{'status':'DUPLICATE','inserted':False})
        self.assertEqual([item['session_id'] for item in trial.snapshot()['results']],['existing'])
        self.assertIsNone(trial.recent_crop('duplicate'))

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

    def test_distinct_detection_sessions_are_not_suppressed_by_same_ocr_text(self):
        trial=self.make_trial()
        trial._append_final(final('one','12가3456',10))
        trial._db_finished('one',{'status':'MANUAL_REVIEW','reasons':['no_matching_vehicle']})
        trial._append_final(final('two','12가3456',12))
        self.assertEqual(len(trial.db_worker.items),2)
        self.assertEqual(len(trial.results),2)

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

    def test_full_buffer_does_not_finalize_low_confidence_while_plate_is_visible(self):
        review=RampwayReview();track={'seen':6,'first_seen':0}
        for frame in range(12):
            confidence=.844 if frame<10 else .99
            result=analyze_candidates([{'raw_text':'12가3456','ocr_confidence':confidence}])
            review.keep_image(track,np.full((10,40,3),frame,np.uint8),{},
                              {'detection_confidence':.9},frame,frame/2,result)
            if frame<11:self.assertFalse(review.ready(track))
        self.assertTrue(review.ready(track))
        self.assertEqual(len(review.state(track)['images']),10)
        event=review.enqueue(1,track,'source',6,'buffer_full')
        self.assertEqual(event['status'],'confirmed')
        self.assertEqual(event['analysis']['ocr_confidence'],.99)
        self.assertEqual(int(event['selected_crop'][0,0,0]),10)

    def test_low_confidence_only_finalizes_when_detection_expires(self):
        review=RampwayReview();track={'seen':1,'first_seen':0}
        result=analyze_candidates([{'raw_text':'12가3456','ocr_confidence':.844}])
        for frame in (1,2):
            review.keep_image(track,np.ones((10,40,3),np.uint8),{}, {'detection_confidence':.9},frame,frame/2,result)
        self.assertIsNone(review.enqueue(1,track,'source',2,'stream_end'))
        event=review.enqueue(1,track,'source',6,'track_lost')
        self.assertEqual(event['status'],'manual_review')
        self.assertIsNone(review.enqueue(1,track,'source',6,'track_lost'))

    def test_ten_frames_finalize_once_and_stop_ocr_while_visible(self):
        import time
        now=time.monotonic()
        class Capture:
            finished=False; error=None
            def __init__(self): self.index=0
            def next(self,previous,cancel_event=None):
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

    def test_finalized_track_survives_short_detection_loss_and_reenters_after_five_seconds(self):
        import time
        now=time.monotonic()
        box={'bbox':[5,5,65,20],'detection_confidence':.9,'polygon':None}
        moved={'bbox':[10,5,70,20],'detection_confidence':.9,'polygon':None}
        observations=[(i*.5,[box]) for i in range(10)]
        observations += [(5,[]),(7,[moved]),(7.5,[moved]),(10,[]) ]
        observations += [(12.5+i*.5,[box]) for i in range(10)]
        class Capture:
            finished=False;error=None
            def __init__(self):self.index=0
            def next(self,previous,cancel_event=None):
                if self.index>=len(observations):self.finished=True;return None
                timestamp,_=observations[self.index];self.index+=1
                return self.index,now+timestamp,np.zeros((40,80,3),dtype=np.uint8)
        class Reader:
            calls=0
            def __init__(self,*args):pass
            def recognize(self,crop):
                Reader.calls+=1
                # 재등장 유예 중 OCR이 재실행된다면 잘못된 문자열을 반환하도록 시뮬레이션한다.
                partial=5 <= observations[trial.capture.index-1][0] < 12.5
                return {'raw_text':'기누4' if partial else '12가3456','ocr_confidence':.99}
        trial=self.make_trial();trial.capture=Capture()
        with patch('run_quality_review.TrOCRReader',Reader), \
             patch('run_quality_review.detections_for',side_effect=[d for _,d in observations]), \
             patch('ultralytics.YOLO',lambda *_:object()):
            trial._run()
        self.assertEqual(Reader.calls,20)
        self.assertEqual(len(trial.db_worker.items),2)
        self.assertEqual([x['plate'] for x in trial.results],['12가3456','12가3456'])
        self.assertNotEqual(trial.results[0]['session_id'],trial.results[1]['session_id'])

import unittest
from types import SimpleNamespace
from unittest.mock import patch
import numpy as np
from plate_quality_review import (DeferredReview, RetryConfig, FrameTracker, assess_quality,
                                  recognize_original, analyze_candidates, recognize_with_review)
from run_quality_review import handle_frame, write_final
import io, tempfile
from pathlib import Path
from plate_quality_review import ReviewStore

class DeferredTests(unittest.TestCase):
    def setUp(self):
        self.img=np.random.default_rng(4).integers(25,230,(40,160,3),dtype=np.uint8)
        self.q=assess_quality(self.img)
        self.det={'bbox':[0,0,160,40],'detection_confidence':.99,'polygon':None}
        self.tracker=FrameTracker();self.track=self.tracker.update([self.det['bbox']],0)[0][1]
        self.review=DeferredReview()
    def observe(self,frame,conf,text='12가3456',keep=True):
        result=analyze_candidates([{'raw_text':text,'ocr_confidence':conf}])
        self.review.observe(self.track,result,frame,frame*.5,self.q,self.det)
        if keep:self.review.keep_image(self.track,self.img,self.q,self.det,frame,frame*.5,result)
    def test_original_one_call_and_blur_allowed(self):
        img=np.full((40,160,3),100,np.uint8);q=assess_quality(img);calls=[]
        r=recognize_original(img,lambda _:calls.append(1) or {'raw_text':'12가3456','ocr_confidence':.4},q,RetryConfig())
        self.assertEqual(len(calls),1);self.assertFalse(r['ocr_skipped'])
    def test_bounded_independent_crops_and_retry_only_after_end(self):
        for i in range(10):self.observe(i,.72+i*.02)
        state=self.review.state(self.track)
        self.assertEqual(len(state['images']),3)
        self.assertFalse(np.shares_memory(self.img,state['images'][0]['crop']))
        self.assertIsNone(self.review.step(lambda _:self.fail('must not run during tracking')))
        self.assertIsNone(self.review.enqueue(1,self.track,'video',6,'track_lost'))
        calls=[]
        def reader(_):calls.append(1);return {'raw_text':'12가3456','ocr_confidence':.97}
        with patch('plate_quality_review.enhance_plate',lambda img:img):result=self.review.step(reader)
        self.assertEqual(len(calls),1);self.assertEqual(result['status'],'confirmed');self.assertFalse(state['images'])
    def test_high_not_lost_and_no_retry(self):
        self.observe(0,.96);self.observe(1,.91)
        for i in range(2,40):self.observe(i,.7)
        final=self.review.enqueue(1,self.track,'video',20,'video_end')
        self.assertEqual(final['status'],'confirmed');self.assertEqual(final['retry_attempts'],0)
        self.assertFalse(self.review.pending)
    def test_high_single_frame_confirmed_no_retry(self):
        self.observe(0,.97)
        final=self.review.enqueue(1,self.track,'video',1,'video_end')
        self.assertEqual(final['status'],'confirmed');self.assertEqual(final['retry_attempts'],0)
    def test_invalid_high_does_not_prevent_retry(self):
        self.observe(0,.99,'1234');self.observe(1,.6)
        self.assertIsNone(self.review.enqueue(1,self.track,'v',2,'video_end'))
        self.assertEqual(len(self.review.pending),1)
    def test_retry_limit_and_timeout(self):
        for i in range(5):self.observe(i,.85)
        self.review.enqueue(1,self.track,'v',3,'track_lost')
        with patch('plate_quality_review.enhance_plate',lambda img:img):
            final=self.review.step(lambda _: {'raw_text':'12가3456','ocr_confidence':.7})
            self.assertIsNone(self.review.step(lambda _: self.fail('추가 재판독 금지')))
        self.assertEqual(final['retry_attempts'],1);self.assertEqual(final['status'],'manual_review')
        self.track={"seen":0.0};self.observe(0,.85)
        self.review.enqueue(2,self.track,'v',0,'track_lost')
        final=self.review.expire_pending(5.01)[0]
        self.assertIn('retry_queue_timeout',final['analysis']['reasons']);self.assertFalse(self.review.pending)
    def test_original_and_enhanced_agreement_confirms(self):
        self.observe(0,.91);self.review.enqueue(1,self.track,'v',1,'video_end')
        with patch('plate_quality_review.enhance_plate',lambda img:img):
            final=self.review.step(lambda _: {'raw_text':'12가3456','ocr_confidence':.99})
        self.assertEqual(final['status'],'confirmed');self.assertEqual(final['analysis']['matching_frames'],1)
        self.assertTrue(final['analysis']['matching_original_enhanced'])
    def test_moving_plate_remains_one_track(self):
        tracker=FrameTracker()
        boxes=[[432,730,522,759],[459,741,549,768],[487,753,600,783],[540,775,648,805],[594,797,702,829]]
        ids=[tracker.update([box],i/12)[0][0] for i,box in enumerate(boxes)]
        self.assertEqual(ids,[1]*len(boxes))
    def test_two_plates_remain_separate(self):
        tracker=FrameTracker()
        for i in range(5):
            found=tracker.update([[i*10,0,i*10+40,20],[200-i*10,0,240-i*10,20]],i*.1)
            self.assertEqual([item[0] for item in found],[1,2])
    def test_disagreement_does_not_confirm(self):
        self.observe(0,.91);self.review.enqueue(1,self.track,'v',1,'video_end')
        with patch('plate_quality_review.enhance_plate',lambda img:img):
            final=self.review.step(lambda _: {'raw_text':'12가3457','ocr_confidence':.99})
        self.assertEqual(final['status'],'manual_review')
        self.assertFalse(final['analysis']['matching_original_enhanced'])
    def test_image_primary_and_retry_use_distinct_readers(self):
        calls=[]
        with patch('plate_quality_review.enhance_plate',lambda img:img):
            result=recognize_with_review(self.img,
                lambda _: calls.append('일반') or {'raw_text':'12가3456','ocr_confidence':.7}, self.q,
                retry_recognize=lambda _: calls.append('재판독') or {'raw_text':'12가3456','ocr_confidence':.99})
        self.assertEqual(calls,['일반','재판독'])
        self.assertEqual(len(result['candidates']),2)
    def test_single_retry_even_with_multiple_candidates(self):
        for i in range(6):self.observe(i,.85)
        self.assertGreater(len(self.review.state(self.track)['images']),1)
        self.review.enqueue(1,self.track,'v',5,'video_end')
        calls=[]
        with patch('plate_quality_review.enhance_plate',lambda img:img):
            final=self.review.step(lambda _:calls.append(1) or {'raw_text':'12가3456','ocr_confidence':.7})
            self.assertIsNone(self.review.step(lambda _: self.fail('추가 재판독 금지')))
        self.assertEqual(calls,[1]);self.assertEqual(final['retry_attempts'],1)
    def test_high_retry_matching_strongest_original_on_another_frame_confirms(self):
        self.observe(0,.91,'12가3456')
        self.observe(1,.85,'12가3457')
        self.review.enqueue(1,self.track,'v',2,'video_end')
        with patch('plate_quality_review.enhance_plate',lambda img:img):
            final=self.review.step(lambda _: {'raw_text':'12가3456','ocr_confidence':.99})
        self.assertEqual(final['status'],'confirmed')
        self.assertTrue(final['analysis']['retry_agreement'])
    def test_high_retry_disagreeing_with_strongest_original_needs_review(self):
        self.observe(0,.91,'12가3456')
        self.review.enqueue(1,self.track,'v',2,'video_end')
        with patch('plate_quality_review.enhance_plate',lambda img:img):
            final=self.review.step(lambda _: {'raw_text':'12가3457','ocr_confidence':.9998})
        self.assertEqual(final['status'],'manual_review')
        self.assertIn('retry_disagreement',final['analysis']['reasons'])
        self.assertEqual(final['retry_attempts'],1)
    def test_tracking_expiry_and_eof(self):
        self.tracker.update([],0.7);self.assertFalse(self.tracker.pop_expired())
        self.tracker.update([],1.1);self.assertEqual(self.tracker.pop_expired()[0][0],1)
        self.tracker.update([self.det['bbox']],2);self.assertEqual(self.tracker.finish()[0][0],2)
        self.assertFalse(self.tracker.finish())
    def test_integration_normal_frame_then_final_db(self):
        frame=np.pad(self.img,((10,10),(10,10),(0,0)),constant_values=100)
        det={**self.det,'bbox':[10,10,170,50]}
        args=SimpleNamespace(imgsz=640,conf=.25,yolo_device='cpu',quality_config=None,
                             no_quality_gate=False,retry_threshold=.95,review_threshold=.8,calibration=None,
                             ocr='primary',retry_ocr='retry')
        calls=[]
        reader=SimpleNamespace(recognize=lambda _:calls.append(1) or {'raw_text':'12가3456','ocr_confidence':.85})
        tracker=FrameTracker();review=DeferredReview()
        with tempfile.TemporaryDirectory() as tmp:
            store=ReviewStore(Path(tmp)/'q.db')
            with patch('run_quality_review.detections_for',return_value=[det]):
                event=handle_frame(frame,'v',0,0,None,reader,tracker,store,args,'run',review)
            self.assertEqual(len(calls),1);self.assertFalse(store.list());self.assertTrue(event['plates'][0]['analysis']['provisional'])
            tid,track=tracker.finish()[0];review.enqueue(tid,track,'v',1,'video_end')
            with patch('plate_quality_review.enhance_plate',lambda img:img):final=review.step(reader.recognize)
            out=io.StringIO();write_final(final,out,store,'run',args)
            self.assertEqual(len(calls),2);self.assertEqual(len(store.list()),1);self.assertIn('track_final',out.getvalue());store.close()
if __name__=='__main__':unittest.main()

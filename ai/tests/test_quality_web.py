import sys,unittest,importlib.util
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch
import numpy as np
root=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(root));sys.path.insert(0,str(root/'plate_quality_review'))
import camera_runtime as app
import run_quality_review as runner
from plate_quality_review import FrameTracker,QualityConfig,assess_quality
from rampway_review import RampwayReview
class QualityWebTests(unittest.TestCase):
 def test_dark_warning_while_ocr_still_runs(self):
  frame=np.zeros((100,240,3),np.uint8);det={'bbox':[20,20,180,70],'detection_confidence':.9,'polygon':None}
  calls=[];reader=SimpleNamespace(recognize=lambda crop:calls.append(1) or {'raw_text':'12가3456','ocr_confidence':.9})
  args=SimpleNamespace(imgsz=640,conf=.25,yolo_device='cpu',quality_config=QualityConfig(),no_quality_gate=False,target_threshold=.985,review_threshold=.8,calibration=None)
  with patch.object(runner,'detections_for',return_value=[det]):
   e=runner.handle_frame(frame,'s',1,1.,None,reader,FrameTracker(),None,args,'r',RampwayReview())
  quality=app.display_quality(e['plates'][0]['quality'])
  self.assertEqual(calls,[1]);self.assertIn('underexposed',quality['issues']);self.assertTrue(quality['guidance'])
  self.assertEqual(quality['occlusion'],'unknown');self.assertIsNone(quality['metrics']['tilt_degrees'])
  self.assertFalse(quality['thresholds_validated'])
 def test_small_and_clipped_detected(self):
  crop=np.random.default_rng(2).integers(40,220,(10,30,3),dtype=np.uint8)
  q=app.display_quality(assess_quality(crop,[0,0,30,10],(100,100,3),None))
  self.assertIn('plate_too_small',q['issues']);self.assertIn('frame_boundary_clipped',q['issues'])
 def test_missing_quality_does_not_claim_no_issues(self):
  self.assertFalse(app.display_quality(None)['available'])
 def test_detection_boxes_are_drawn_on_a_copy_of_the_same_frame(self):
  frame=np.zeros((100,200,3),np.uint8)
  marked=app.draw_plate_boxes(frame,[{'bbox':[30,20,120,60]}])
  self.assertEqual(frame[20,30].tolist(),[0,0,0])
  self.assertEqual(marked[20,30].tolist(),[0,220,60])
  self.assertIs(app.draw_plate_boxes(frame,[]),frame)
 def test_detection_confidence_is_shown_above_the_box(self):
  frame=np.zeros((100,240,3),np.uint8)
  marked=app.draw_plate_boxes(frame,[{'bbox':[20,40,150,80],'detection_confidence':.876}])
  self.assertGreater(np.count_nonzero(marked[:38,:,1]),0)
  self.assertEqual(np.count_nonzero(frame),0)
 def test_stream_uses_matching_annotated_frame_when_running(self):
  import cv2
  frame=np.zeros((100,200,3),np.uint8)
  class Capture:
   finished=False
   def next_jpeg(self,previous):
    if previous:self.finished=True;return None
    ok, image=cv2.imencode('.jpg',frame)
    return (1,0.,image.tobytes())
  trial=app.Trial('',root,None,None,'cpu',640,.25)
  trial.capture=Capture();trial.state='판독 중';trial.annotated_sequence=1
  trial.annotated_frame=app.draw_plate_boxes(frame,[{'bbox':[30,20,120,60]}])
  packet=next(trial.stream());jpeg=packet.split(b'\r\n\r\n',1)[1].removesuffix(b'\r\n')
  displayed=cv2.imdecode(np.frombuffer(jpeg,np.uint8),cv2.IMREAD_COLOR)
  self.assertGreater(int(displayed[20,30,1]),100)
 def test_quality_monitor_is_off_by_default(self):
  trial=app.Trial('',root,None,None,'cpu',640,.25)
  self.assertFalse(trial.status()['quality_monitor'])
 def test_ocr_interval_limits_consecutive_detected_frames(self):
  frame=np.zeros((100,240,3),np.uint8);det={'bbox':[20,20,180,70],'detection_confidence':.9,'polygon':None}
  calls=[];reader=SimpleNamespace(recognize=lambda crop:calls.append(1) or {'raw_text':'12가3456','ocr_confidence':.9})
  args=SimpleNamespace(imgsz=640,conf=.25,yolo_device='cpu',quality_config=QualityConfig(),no_quality_gate=False,target_threshold=.985,review_threshold=.8,calibration=None)
  tracker=FrameTracker(ocr_interval=.5);review=RampwayReview()
  with patch.object(runner,'detections_for',return_value=[det]):
   runner.handle_frame(frame,'s',1,1.,None,reader,tracker,None,args,'r',review)
   runner.handle_frame(frame,'s',2,1.05,None,reader,tracker,None,args,'r',review)
   runner.handle_frame(frame,'s',3,1.5,None,reader,tracker,None,args,'r',review)
  self.assertEqual(len(calls),2)
 def test_short_plate_requires_two_actual_observations(self):
  monitor=app.OcclusionMonitor(); short={'raw_text':'12가34','ocr_confidence':.85}
  self.assertFalse(monitor.update(1,short))
  self.assertFalse(monitor.update(1,None))  # OCR을 하지 않은 프레임은 관측으로 세지 않는다.
  self.assertTrue(monitor.update(1,short))
  self.assertFalse(monitor.update(2,short))  # 다른 차량의 이력과 섞이지 않는다.
 def test_degradation_after_readable_result_and_recovery(self):
  monitor=app.OcclusionMonitor()
  good={'raw_text':'12가3456','ocr_confidence':.97,'valid':True}
  bad={'raw_text':'12가3456','ocr_confidence':.70,'valid':True}
  self.assertFalse(monitor.update(3,good))
  self.assertFalse(monitor.update(3,bad))
  self.assertTrue(monitor.update(3,bad))
  self.assertTrue(monitor.update(3,good))
  self.assertFalse(monitor.update(3,good))
 def test_lost_track_does_not_leak_to_next_track(self):
  monitor=app.OcclusionMonitor();short={'raw_text':'12가','ocr_confidence':.8}
  monitor.update(4,short);self.assertTrue(monitor.update(4,short))
  monitor.forget(4);self.assertFalse(monitor.update(4,short))
 def test_missing_confidence_is_not_treated_as_occlusion(self):
  monitor=app.OcclusionMonitor()
  for _ in range(3):self.assertFalse(monitor.update(5,{'raw_text':'', 'ocr_confidence':None}))
if __name__=='__main__':unittest.main()

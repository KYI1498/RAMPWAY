import tempfile,unittest,sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parent))
import numpy as np
from plate_quality_review import (assess_quality,recognize_with_review,analyze_candidates,FrameTracker,ReviewStore)
from calibrate_ocr_confidence import fit_isotonic,predict,evaluate

class QualityReviewTests(unittest.TestCase):
    def test_bad_quality_skips_ocr_and_occlusion_is_unknown(self):
        img=np.zeros((10,20,3),np.uint8)
        quality=assess_quality(img)
        calls=[]
        def recognize(_):calls.append(1);return {'raw_text':'12가3456','ocr_confidence':.9}
        result=recognize_with_review(img,recognize,quality)
        self.assertEqual(quality['decision'],'request_better_frame')
        self.assertEqual(quality['metrics']['occlusion'],'unknown')
        self.assertTrue(result['ocr_skipped']);self.assertFalse(calls)
        self.assertTrue(result['review_required'])
    def test_retry_and_disagreement_are_reviewed(self):
        rng=np.random.default_rng(2);img=rng.integers(30,220,(50,180,3),dtype=np.uint8)
        quality=assess_quality(img)
        outputs=iter([{'raw_text':'12가3456','ocr_confidence':.6},{'raw_text':'12나3456','ocr_confidence':.8}])
        result=recognize_with_review(img,lambda _:next(outputs),quality,gate=False)
        self.assertEqual(result['plate_number'],'12나3456')
        self.assertIn('candidate_disagreement',result['reasons'])
        self.assertTrue(result['review_required']);self.assertFalse(result['confidence_calibrated'])
    def test_number_hangul_difference_is_suspicion(self):
        result=analyze_candidates([{'raw_text':'12가3456','ocr_confidence':.8},
                                   {'raw_text':'12 1 3456','ocr_confidence':.7}])
        self.assertIn('digit_hangul_type_disagreement_suspected',result['reasons'])
    def test_tracking_interval_and_separate_results(self):
        t=FrameTracker(ocr_interval=.5);tracks=t.update([[0,0,100,30],[200,0,300,30]],0)
        a,b=tracks[0][1],tracks[1][1]
        t.add(a,0,{'plate_number':'12가3456','raw_text':'12가3456','ocr_confidence':.9,'reasons':[]})
        t.add(b,0,{'plate_number':'34나5678','raw_text':'34나5678','ocr_confidence':.8,'reasons':[]})
        self.assertFalse(t.due(a,.49));self.assertTrue(t.due(a,.5))
        tracks=t.update([[200,0,300,30],[0,0,100,30]],.2)
        self.assertEqual(tracks[0][0],2);self.assertEqual(tracks[1][0],1)
        self.assertEqual(t.summarize(tracks[0][1])['plate_number'],'34나5678')
    def test_queue_update_and_resolve(self):
        with tempfile.TemporaryDirectory() as temp:
            store=ReviewStore(Path(temp)/'review.db')
            store.put('run',1,{'frame':1});store.put('run',1,{'frame':2})
            self.assertEqual(len(store.list()),1);self.assertEqual(store.list()[0]['payload']['frame'],2)
            self.assertTrue(store.resolve(store.list()[0]['id']));self.assertEqual(store.list(),[])
            self.assertEqual(len(store.list('resolved')),1);store.close()
    def test_calibration_monotonic_and_holdout(self):
        blocks=fit_isotonic([(.1,0),(.2,1),(.3,0),(.9,1)])
        ps=[predict(blocks,x/10) for x in range(11)]
        self.assertEqual(ps,sorted(ps))
        summary=evaluate([(.1,0),(.9,1)],blocks)
        self.assertEqual(summary['count'],2);self.assertGreaterEqual(summary['brier'],0)
if __name__=='__main__':unittest.main()

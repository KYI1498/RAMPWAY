import unittest
from unittest.mock import Mock
import numpy as np
from plate_quality_review import assess_quality, recognize_original, OcrConfig

class OrdinaryOcrTests(unittest.TestCase):
    def test_ordinary_ocr_is_called_once(self):
        image=np.full((40,160,3),100,np.uint8)
        reader=Mock(return_value={'raw_text':'12가3456','ocr_confidence':.4})
        result=recognize_original(image,reader,assess_quality(image),OcrConfig(),gate=False)
        self.assertEqual(reader.call_count,1)
        self.assertFalse(result['ocr_skipped'])

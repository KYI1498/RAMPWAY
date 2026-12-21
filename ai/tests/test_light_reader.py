"""경량 OCR의 자동 감지와 일반·재판독 결과 형식을 확인한다."""
import tempfile
import unittest
from pathlib import Path

import numpy as np
import torch

from plate_transformer_engine import PlateTransformer, PlateTransformerOCR
from run_quality_review import LazyRetryReader, TrOCRReader


class LightReaderTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory()
        cls.path = Path(cls.temp.name) / 'light.pt'
        model = PlateTransformer(classes=3, dim=32, layers=1)
        with torch.no_grad():
            for p in model.parameters():
                p.zero_()
            model.head.bias[1] = 8.0
        torch.save({'state_dict': model.state_dict(), 'chars': '가1',
                    'dim': 32, 'layers': 1}, cls.path)
        cls.image = np.full((30, 100, 3), 128, dtype=np.uint8)

    @classmethod
    def tearDownClass(cls):
        cls.temp.cleanup()

    def test_light_reader_matches_viewer_output(self):
        expected = PlateTransformerOCR(self.path, 'cpu').recognize(self.image)
        reader = TrOCRReader(self.path, 'cpu')
        result = reader.recognize(self.image)
        self.assertEqual(expected[0], '가')
        self.assertEqual(result['raw_text'], expected[0])
        self.assertAlmostEqual(result['ocr_confidence'], expected[1], places=6)

    def test_retry_loads_light_model_lazily(self):
        reader = LazyRetryReader(self.path, 'cpu')
        self.assertIsNone(reader.reader)
        self.assertEqual(reader.recognize(self.image)['raw_text'], '가')
        self.assertIsNotNone(reader.reader)

    def test_unknown_checkpoint_is_rejected(self):
        path = Path(self.temp.name) / 'other.pt'
        torch.save({'state_dict': {}}, path)
        with self.assertRaisesRegex(ValueError, '지원하지 않는 OCR PT'):
            TrOCRReader(path, 'cpu')


if __name__ == '__main__':
    unittest.main()

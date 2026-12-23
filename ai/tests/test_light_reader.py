"""경량 OCR의 자동 감지와 일반 OCR 결과 형식을 확인한다."""
import tempfile
import unittest
from pathlib import Path

import numpy as np
import torch

from plate_transformer_engine import PlateTransformer, PlateTransformerV4, PlateTransformerOCR
from run_quality_review import TrOCRReader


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

    def test_v4_checkpoint_uses_64_steps_and_saved_preprocessing(self):
        path = Path(self.temp.name) / 'v4.pt'
        model = PlateTransformerV4(classes=3, dim=32, layers=1)
        torch.save({'state_dict': model.state_dict(), 'chars': '가1', 'dim': 32,
                    'layers': 1, 'arch': 'col_concat', 'width': 256, 'height': 64,
                    'preprocess': 'warp_letterbox', 'margin': .08}, path)
        reader = TrOCRReader(path, 'cpu')
        self.assertIsInstance(reader.model, PlateTransformerV4)
        self.assertEqual(reader.model.position.shape[1], 64)
        self.assertEqual(reader.light_reader.preprocess, 'warp_letterbox')
        self.assertEqual(reader.crop_margin, .08)
        result = reader.recognize(self.image)
        self.assertIsInstance(result['raw_text'], str)
        self.assertGreaterEqual(result['ocr_confidence'], 0.0)
        self.assertLessEqual(result['ocr_confidence'], 1.0)

    def test_unknown_checkpoint_is_rejected(self):
        path = Path(self.temp.name) / 'other.pt'
        torch.save({'state_dict': {}}, path)
        with self.assertRaisesRegex(ValueError, '지원하지 않는 OCR PT'):
            TrOCRReader(path, 'cpu')


if __name__ == '__main__':
    unittest.main()

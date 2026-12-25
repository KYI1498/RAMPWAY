"""경량 OCR의 자동 감지와 일반 OCR 결과 형식을 확인한다."""
import tempfile
import unittest
from pathlib import Path

import numpy as np
import torch

from camera_runtime import PlateTransformerOCR, TrOCRReader
import torch.nn as nn


def _make_conv(cin, cout, stride):
    return nn.Sequential(nn.Conv2d(cin, cout, 3, stride, 1, bias=False), nn.BatchNorm2d(cout), nn.ReLU(inplace=True))


class PlateTransformer(nn.Module):
    def __init__(self, classes, dim, layers):
        super().__init__()
        self.cnn = nn.Sequential(
            _make_conv(3, 32, (2, 2)), _make_conv(32, 64, (2, 2)),
            _make_conv(64, 128, (2, 1)), _make_conv(128, 192, (2, 1)),
            _make_conv(192, 256, (2, 1)), nn.Conv2d(256, dim, 1),
        )
        self.position = nn.Parameter(torch.zeros(1, 128, dim))
        layer = nn.TransformerEncoderLayer(dim, 4, 4 * dim, dropout=.1, activation='gelu', batch_first=True)
        self.encoder = nn.TransformerEncoder(layer, layers, enable_nested_tensor=False)
        self.head = nn.Linear(dim, classes)

    def forward(self, images):
        x = self.cnn(images).flatten(2).transpose(1, 2)
        return self.head(self.encoder(x + self.position))


class PlateTransformerV4(nn.Module):
    def __init__(self, classes, dim, layers, width=256, dropout=.15):
        super().__init__()
        self.time_steps = width // 4
        self.cnn = nn.Sequential(
            _make_conv(3, 32, (2, 2)), _make_conv(32, 64, (2, 2)),
            _make_conv(64, 128, (2, 1)), _make_conv(128, 192, (2, 1)),
            _make_conv(192, 256, (2, 1)), nn.Conv2d(256, dim, 1),
        )
        self.proj = nn.Sequential(nn.Linear(dim * 2, dim), nn.LayerNorm(dim))
        self.position = nn.Parameter(torch.zeros(1, self.time_steps, dim))
        layer = nn.TransformerEncoderLayer(dim, 4, 4 * dim, dropout=dropout, activation='gelu', batch_first=True)
        self.encoder = nn.TransformerEncoder(layer, layers, enable_nested_tensor=False)
        self.head = nn.Linear(dim, classes)

    def forward(self, images):
        f = self.cnn(images)
        b, c, h, w = f.shape
        x = self.proj(f.permute(0, 3, 1, 2).reshape(b, w, c * h))
        return self.head(self.encoder(x + self.position[:, :w, :]))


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

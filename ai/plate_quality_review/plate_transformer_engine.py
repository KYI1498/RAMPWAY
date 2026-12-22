"""번호판 전용 CNN·Transformer·CTC 체크포인트의 뷰어 실행기."""
from pathlib import Path

import cv2
import numpy as np
from PIL import Image
import torch
from torch import nn


def _conv(cin, cout, stride):
    return nn.Sequential(nn.Conv2d(cin, cout, 3, stride, 1, bias=False),
                         nn.BatchNorm2d(cout), nn.ReLU(inplace=True))


class PlateTransformer(nn.Module):
    """train_plate_transformer.py의 모델 구조와 순서를 일치시킨다."""
    def __init__(self, classes, dim, layers):
        super().__init__()
        self.cnn = nn.Sequential(
            _conv(3, 32, (2, 2)), _conv(32, 64, (2, 2)),
            _conv(64, 128, (2, 1)), _conv(128, 192, (2, 1)),
            _conv(192, 256, (2, 1)), nn.Conv2d(256, dim, 1),
        )
        self.position = nn.Parameter(torch.zeros(1, 128, dim))
        layer = nn.TransformerEncoderLayer(dim, 4, 4 * dim, dropout=.1,
                                           activation='gelu', batch_first=True)
        self.encoder = nn.TransformerEncoder(layer, layers, enable_nested_tensor=False)
        self.head = nn.Linear(dim, classes)

    def forward(self, images):
        x = self.cnn(images).flatten(2).transpose(1, 2)
        return self.head(self.encoder(x + self.position))


class PlateTransformerOCR:
    def __init__(self, path, device, checkpoint=None):
        path = Path(path)
        self.device = torch.device(device)
        if not path.is_file() or path.suffix.lower() not in ('.pt', '.pth'):
            raise ValueError('경량 Transformer의 .pt 또는 .pth 모델 파일을 선택하세요.')
        obj = checkpoint if checkpoint is not None else torch.load(path, map_location='cpu', weights_only=True)
        if not isinstance(obj, dict) or not {'state_dict', 'chars', 'dim', 'layers'} <= obj.keys():
            raise ValueError('번호판 경량 Transformer 체크포인트가 아닙니다.')
        self.chars = obj['chars']
        dim, layers = obj['dim'], obj['layers']
        if (not isinstance(self.chars, str) or not self.chars or len(set(self.chars)) != len(self.chars)
                or not isinstance(dim, int) or dim <= 0 or dim % 4
                or not isinstance(layers, int) or layers <= 0):
            raise ValueError('체크포인트의 글자 목록 또는 모델 설정이 올바르지 않습니다.')
        self.model = PlateTransformer(len(self.chars) + 1, dim, layers)
        self.model.load_state_dict(obj['state_dict'], strict=True)
        self.model = self.model.to(self.device).eval()
        self.description = f'경량 Transformer · {path.name} · 저장된 글자 목록/CTC'
        self.source = str(path)
        self.config = {'engine': 'plate_transformer'}

    @torch.inference_mode()
    def recognize(self, crop_bgr):
        if crop_bgr is None or crop_bgr.size == 0:
            return '', 0.0
        # 학습 코드와 같은 RGB 변환, 256x64 늘리기 및 [-1, 1] 정규화.
        rgb = cv2.cvtColor(crop_bgr, cv2.COLOR_BGR2RGB)
        image = Image.fromarray(rgb).resize((256, 64), Image.Resampling.BILINEAR)
        array = np.asarray(image, dtype=np.float32) / 127.5 - 1.0
        batch = torch.from_numpy(array.transpose(2, 0, 1).copy()).unsqueeze(0).to(self.device)
        probabilities, ids = self.model(batch).float().softmax(-1).max(-1)
        previous, text, confidence = 0, [], []
        for index, score in zip(ids[0].cpu().tolist(), probabilities[0].cpu().tolist()):
            if index != 0:
                if index != previous:
                    text.append(self.chars[index - 1])
                    confidence.append(score)
                else:
                    confidence[-1] = max(confidence[-1], score)
            previous = index
        return ''.join(text), sum(confidence) / len(confidence) if confidence else 0.0

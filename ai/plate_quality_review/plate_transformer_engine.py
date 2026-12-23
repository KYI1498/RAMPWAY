"""번호판 전용 CNN·Transformer·CTC 체크포인트의 뷰어 실행기."""
import math
import re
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
    """기존 V1~V3 체크포인트(row_major, T=128) 호환 구조."""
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


class PlateTransformerV4(nn.Module):
    """V4 체크포인트(col_concat, 세로->채널 결합, 좌->우 단조 시퀀스)."""
    def __init__(self, classes, dim, layers, width=256, dropout=.15):
        super().__init__()
        self.time_steps = width // 4
        self.cnn = nn.Sequential(
            _conv(3, 32, (2, 2)), _conv(32, 64, (2, 2)),
            _conv(64, 128, (2, 1)), _conv(128, 192, (2, 1)),
            _conv(192, 256, (2, 1)), nn.Conv2d(256, dim, 1),
        )
        self.proj = nn.Sequential(nn.Linear(dim * 2, dim), nn.LayerNorm(dim))
        self.position = nn.Parameter(torch.zeros(1, self.time_steps, dim))
        layer = nn.TransformerEncoderLayer(dim, 4, 4 * dim, dropout=dropout,
                                           activation='gelu', batch_first=True)
        self.encoder = nn.TransformerEncoder(layer, layers, enable_nested_tensor=False)
        self.head = nn.Linear(dim, classes)

    def forward(self, images):
        f = self.cnn(images)
        b, c, h, w = f.shape
        x = self.proj(f.permute(0, 3, 1, 2).reshape(b, w, c * h))
        return self.head(self.encoder(x + self.position[:, :w, :]))


def _unfold_two_line(rgb, target_h=64, top_end=0.56, bot_start=0.42, gap=4):
    h, w = rgb.shape[:2]
    top = rgb[:max(2, min(h, int(round(h * top_end)))), :]
    bot = rgb[max(0, min(h - 2, int(round(h * bot_start)))):, :]
    parts = []
    for strip in (top, bot):
        sh, sw = strip.shape[:2]
        if sh < 1 or sw < 1:
            continue
        nw = max(1, int(round(sw * (target_h / sh))))
        parts.append(cv2.resize(strip, (nw, target_h), interpolation=cv2.INTER_LINEAR))
    if len(parts) != 2:
        return rgb
    spacer = np.full((target_h, gap, 3), 128, dtype=np.uint8)
    return np.concatenate([parts[0], spacer, parts[1]], axis=1)


def _letterbox(rgb, target_w=256, target_h=64, pad_value=128):
    h, w = rgb.shape[:2]
    if h < 1 or w < 1:
        return np.full((target_h, target_w, 3), pad_value, dtype=np.uint8)
    scale = min(target_w / w, target_h / h)
    nw = max(1, min(target_w, int(round(w * scale))))
    nh = max(1, min(target_h, int(round(h * scale))))
    interp = cv2.INTER_AREA if scale < 1.0 else cv2.INTER_LINEAR
    resized = cv2.resize(rgb, (nw, nh), interpolation=interp)
    canvas = np.full((target_h, target_w, 3), pad_value, dtype=np.uint8)
    x0, y0 = (target_w - nw) // 2, (target_h - nh) // 2
    canvas[y0:y0 + nh, x0:x0 + nw] = resized
    return canvas


MOTORCYCLE_PATTERN = re.compile(r"[가-힣]{3,6}[0-9]{4}")

# 한국 번호판 실제 허용 규격 (후처리 제약 및 엄격 형식 검증용)
VALID_REGIONS = (
    "서울", "부산", "대구", "인천", "광주", "대전", "울산", "세종",
    "경기", "강원", "충북", "충남", "전북", "전남", "경북", "경남", "제주",
)
VALID_PLATE_HANGUL = frozenset(
    "가나다라마"
    "거너더러머버서어저"
    "고노도로모보소오조"
    "구누두루무부수우주"
    "하허호"
    "바사아자"
    "배"
    "육해공국합"
    "외영준협"
)
STRICT_PATTERN = re.compile(
    rf"(?:{'|'.join(VALID_REGIONS)})?[0-9]{{2,3}}[{''.join(sorted(VALID_PLATE_HANGUL))}][0-9]{{4}}"
)

MAX_PLATE_LENGTH = 10


def strict_valid_plate(s, allow_motorcycle=True):
    return 0 < len(s) <= MAX_PLATE_LENGTH and bool(
        STRICT_PATTERN.fullmatch(s) or (allow_motorcycle and MOTORCYCLE_PATTERN.fullmatch(s))
    )


def _logsumexp(a, b):
    if a == -math.inf:
        return b
    if b == -math.inf:
        return a
    if a > b:
        return a + math.log1p(math.exp(b - a))
    return b + math.log1p(math.exp(a - b))


def ctc_prefix_beam_decode_single(log_probs_np, chars, beam_size=12, top_k=6):
    """단일 샘플(T, C) log-prob 배열에서 CTC Prefix Beam Search 수행 후 규격 일치 최적 후보 선택."""
    t_len, c_len = log_probs_np.shape
    # beams: prefix(str) -> (p_blank, p_non_blank)
    beams = {"": (0.0, -math.inf)}
    for t in range(t_len):
        row = log_probs_np[t]
        # 속도 최적화: 매 스텝 상위 top_k + blank만 확장
        k = min(top_k, c_len)
        top_ids = np.argpartition(row, -k)[-k:]
        if 0 not in top_ids:
            top_ids = np.append(top_ids, 0)
        next_beams = {}
        for prefix, (pb, pnb) in beams.items():
            ptot = _logsumexp(pb, pnb)
            last_ch = prefix[-1] if prefix else None
            for idx in top_ids:
                lp = float(row[idx])
                if lp < -12.0:
                    continue
                if idx == 0:
                    nb_b, nb_nb = next_beams.get(prefix, (-math.inf, -math.inf))
                    next_beams[prefix] = (_logsumexp(nb_b, ptot + lp), nb_nb)
                else:
                    ch = chars[idx - 1]
                    new_prefix = prefix + ch
                    if ch == last_ch:
                        # 동일 글자 반복: 이전이 blank인 경우만 새 글자 추가
                        nb_b, nb_nb = next_beams.get(prefix, (-math.inf, -math.inf))
                        next_beams[prefix] = (nb_b, _logsumexp(nb_nb, pnb + lp))
                        nb_b2, nb_nb2 = next_beams.get(new_prefix, (-math.inf, -math.inf))
                        next_beams[new_prefix] = (nb_b2, _logsumexp(nb_nb2, pb + lp))
                    else:
                        nb_b2, nb_nb2 = next_beams.get(new_prefix, (-math.inf, -math.inf))
                        next_beams[new_prefix] = (nb_b2, _logsumexp(nb_nb2, ptot + lp))
        # 상위 beam_size 유지
        if len(next_beams) > beam_size:
            scored = sorted(
                next_beams.items(),
                key=lambda kv: _logsumexp(kv[1][0], kv[1][1]),
                reverse=True,
            )[:beam_size]
            beams = dict(scored)
        else:
            beams = next_beams

    ranked = sorted(
        ((p, _logsumexp(pb, pnb)) for p, (pb, pnb) in beams.items()),
        key=lambda x: x[1],
        reverse=True,
    )
    if not ranked:
        return "", 0.0, False
    # 한국 번호판 규격(STRICT_PATTERN) 일치 후보 우선 선택
    for cand, score in ranked:
        if strict_valid_plate(cand):
            return cand, math.exp(score / max(1, len(cand))), True
    # 없으면 최상위 후보 반환
    best_p, best_s = ranked[0]
    return best_p, math.exp(best_s / max(1, len(best_p))), False


def decode_beam(logits, chars, beam_size=12):
    log_probs = logits.float().log_softmax(-1).cpu().numpy()
    return [ctc_prefix_beam_decode_single(lp, chars, beam_size=beam_size) for lp in log_probs]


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
        self.arch = obj.get('arch', 'row_major')
        if self.arch == 'col_concat':
            self.width = int(obj.get('width', 256))
            self.height = int(obj.get('height', 64))
            self.preprocess = obj.get('preprocess', 'warp_unfold_letterbox')
            self.two_line_ratio = float(obj.get('two_line_ratio', 2.2))
            self.margin = float(obj.get('margin', 0.08))
            dropout = float(obj.get('dropout', 0.15))
            self.model = PlateTransformerV4(len(self.chars) + 1, dim, layers, width=self.width, dropout=dropout)
            self.description = f'경량 Transformer V4 · {path.name} · col_concat/{self.preprocess}'
        elif self.arch == 'row_major':
            self.width, self.height = 256, 64
            self.preprocess = 'stretch'
            self.two_line_ratio = 0.0
            self.margin = 0.03
            self.model = PlateTransformer(len(self.chars) + 1, dim, layers)
            self.description = f'경량 Transformer · {path.name} · 저장된 글자 목록/CTC'
        else:
            raise ValueError(f'지원하지 않는 경량 OCR 구조: {self.arch}')
        self.model.load_state_dict(obj['state_dict'], strict=True)
        self.model = self.model.to(self.device).eval()
        self.source = str(path)
        self.config = {'engine': 'plate_transformer', 'arch': self.arch, 'preprocess': self.preprocess}

    @torch.inference_mode()
    def recognize(self, crop_bgr):
        if crop_bgr is None or crop_bgr.size == 0:
            return '', 0.0
        rgb = cv2.cvtColor(crop_bgr, cv2.COLOR_BGR2RGB)
        if self.arch == 'col_concat':
            if 'unfold' in self.preprocess and rgb.shape[0] > 0 and (rgb.shape[1] / rgb.shape[0]) < self.two_line_ratio:
                rgb = _unfold_two_line(rgb, target_h=self.height)
            if 'letterbox' in self.preprocess:
                array = _letterbox(rgb, self.width, self.height, pad_value=128).astype(np.float32) / 127.5 - 1.0
            else:
                array = cv2.resize(rgb, (self.width, self.height), interpolation=cv2.INTER_LINEAR).astype(np.float32) / 127.5 - 1.0
        else:
            # 기존 V1~V3와 동일한 256x64 늘리기 및 [-1, 1] 정규화.
            image = Image.fromarray(rgb).resize((256, 64), Image.Resampling.BILINEAR)
            array = np.asarray(image, dtype=np.float32) / 127.5 - 1.0
        batch = torch.from_numpy(array.transpose(2, 0, 1).copy()).unsqueeze(0).to(self.device)
        logits = self.model(batch)
        if self.arch == 'col_concat':
            text, confidence, _ = decode_beam(logits, self.chars, beam_size=12)[0]
            return text, min(1.0, confidence) if text else 0.0
        probabilities, ids = logits.float().softmax(-1).max(-1)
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

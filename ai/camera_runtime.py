"""단일 카메라의 실시간 번호판 판독을 확인하는 로컬 웹 시험 서버."""
import argparse
import json
import math
import re
import sys
import tempfile
import threading
import time
import unicodedata
from collections import Counter
from contextlib import asynccontextmanager
from dataclasses import asdict, dataclass
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace
from uuid import uuid4

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
GPU_INFERENCE_LOCK = threading.RLock()

import cv2
import numpy as np
from fastapi import FastAPI, HTTPException
from fastapi.responses import FileResponse, StreamingResponse
from fastapi.staticfiles import StaticFiles

# ==============================================================================
# 번호판 규격·품질 측정·후보 분석 (구 plate_quality_review 기능 통합)
# ==============================================================================

PLATE_PATTERN = re.compile(r'^((?:[가-힣]{2})?[0-9]{1,3})([가-힣])([0-9]{4})$')
MOTORCYCLE_PATTERN = re.compile(r'[가-힣]{3,6}[0-9]{4}')
VALID_REGIONS = (
    '서울', '부산', '대구', '인천', '광주', '대전', '울산', '세종',
    '경기', '강원', '충북', '충남', '전북', '전남', '경북', '경남', '제주',
)
VALID_PLATE_HANGUL = frozenset(
    '가나다라마'
    '거너더러머버서어저'
    '고노도로모보소오조'
    '구누두루무부수우주'
    '하허호'
    '바사아자'
    '배'
    '육해공국합'
    '외영준협'
)
STRICT_PATTERN = re.compile(
    rf"(?:{'|'.join(VALID_REGIONS)})?[0-9]{{2,3}}[{''.join(sorted(VALID_PLATE_HANGUL))}][0-9]{{4}}"
)
MAX_PLATE_LENGTH = 10


def normalize(text):
    """번호판 문자열을 정규화하고 숫자와 한글만 남깁니다."""
    return re.sub(r'[^0-9가-힣]', '', unicodedata.normalize('NFC', str(text or '')))


def strict_valid_plate(text, allow_motorcycle=True):
    return 0 < len(text) <= MAX_PLATE_LENGTH and bool(
        STRICT_PATTERN.fullmatch(text) or (allow_motorcycle and MOTORCYCLE_PATTERN.fullmatch(text))
    )


def edit_distance(a, b):
    """두 번호판 문자열 사이의 편집 거리(Levenshtein)를 계산합니다."""
    if a == b:
        return 0
    if not a:
        return len(b)
    if not b:
        return len(a)
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        curr = [i]
        for j, cb in enumerate(b, 1):
            cost = 0 if ca == cb else 1
            curr.append(min(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost))
        prev = curr
    return prev[-1]


@dataclass(frozen=True)
class QualityConfig:
    min_width: int = 48
    min_height: int = 14
    min_mean: float = 18.0
    max_mean: float = 245.0
    min_laplacian: float = 20.0
    max_clip_fraction: float = 0.70
    max_tilt_degrees: float = 15.0


@dataclass(frozen=True)
class OcrConfig:
    target: float = 0.95
    review_threshold: float = 0.8


def _tilt_from_polygon(polygon):
    if polygon is None:
        return None
    try:
        pts = np.asarray(polygon, dtype=np.float32).reshape(-1, 2)
        if len(pts) < 3 or not np.isfinite(pts).all():
            return None
        corners = cv2.boxPoints(cv2.minAreaRect(pts))
        edges = np.roll(corners, -1, axis=0) - corners
        v = edges[np.argmax(np.linalg.norm(edges, axis=1))]
        angle = math.degrees(math.atan2(float(v[1]), float(v[0])))
        return round(abs((angle + 90.0) % 180.0 - 90.0), 2)
    except (ValueError, cv2.error):
        return None


def assess_quality(crop, bbox=None, frame_shape=None, polygon=None, config=None):
    """크롭의 크기·노출·선명도(라플라시안 분산)·기울기·화면 잘림을 측정합니다."""
    config = config or QualityConfig()
    if not isinstance(crop, np.ndarray) or crop.size == 0 or crop.ndim not in (2, 3):
        raise ValueError('번호판 이미지가 비어 있거나 올바르지 않습니다.')
    h, w = crop.shape[:2]
    gray = cv2.cvtColor(crop, cv2.COLOR_BGR2GRAY) if crop.ndim == 3 else crop
    mean = float(gray.mean())
    sharpness = float(cv2.Laplacian(gray, cv2.CV_64F).var())
    dark_fraction = float(np.mean(gray <= 10))
    bright_fraction = float(np.mean(gray >= 245))
    tilt = _tilt_from_polygon(polygon)
    clipped = None
    if bbox is not None and frame_shape is not None:
        x1, y1, x2, y2 = bbox
        fh, fw = frame_shape[:2]
        clipped = bool(x1 <= 0 or y1 <= 0 or x2 >= fw or y2 >= fh)
    issues = []
    if w < config.min_width or h < config.min_height:
        issues.append('plate_too_small')
    if mean < config.min_mean or dark_fraction >= config.max_clip_fraction:
        issues.append('underexposed')
    if mean > config.max_mean or bright_fraction >= config.max_clip_fraction:
        issues.append('overexposed')
    if sharpness < config.min_laplacian:
        issues.append('blur_suspected')
    if tilt is not None and tilt > config.max_tilt_degrees:
        issues.append('tilt_suspected')
    if clipped:
        issues.append('frame_boundary_clipped')
    blocking = {'plate_too_small', 'underexposed', 'overexposed', 'blur_suspected', 'frame_boundary_clipped'}
    blocked = bool(blocking.intersection(issues))
    tips = {
        'plate_too_small': '번호판이 더 크게 보이는 프레임을 확보하세요.',
        'underexposed': '조명을 개선하거나 더 밝은 프레임을 확보하세요.',
        'overexposed': '빛 반사를 줄이거나 밝기가 적절한 프레임을 확보하세요.',
        'blur_suspected': '초점을 맞추고 흔들림이 적은 프레임을 확보하세요.',
        'tilt_suspected': '번호판이 정면에 가깝게 보이는 프레임을 확인하세요.',
        'frame_boundary_clipped': '번호판 전체가 화면 안에 들어오게 다시 촬영하세요.',
    }
    return {
        'decision': 'request_better_frame' if blocked else 'try_ocr',
        'guidance': [tips[issue] for issue in issues],
        'issues': issues,
        'thresholds_validated': False,
        'metrics': {
            'width': w,
            'height': h,
            'mean_brightness': round(mean, 2),
            'laplacian_variance': round(sharpness, 2),
            'dark_fraction': round(dark_fraction, 4),
            'bright_fraction': round(bright_fraction, 4),
            'tilt_degrees': tilt,
            'frame_boundary_clipped': clipped,
            'occlusion': 'unknown',
        },
        'config': asdict(config),
    }


def _charset_type(c):
    return 'digit' if c.isdigit() else ('hangul' if '가' <= c <= '힣' else 'other')


def analyze_candidates(candidates, quality=None, target_threshold=0.95, review_threshold=0.8):
    """OCR 후보의 번호판 형식·신뢰도·불일치를 분석합니다."""
    if not candidates:
        return {
            'plate_number': '', 'raw_text': '', 'valid': False, 'ocr_confidence': None,
            'confidence_calibrated': False, 'review_required': True,
            'reasons': ['ocr_not_run'], 'candidates': [],
        }
    copies = []
    for c in candidates:
        raw = str(c.get('raw_text', ''))
        text = normalize(raw)
        conf = float(c.get('ocr_confidence', 0.0))
        if not math.isfinite(conf) or not 0 <= conf <= 1:
            raise ValueError('OCR 신뢰도는 0~1 사이의 유한한 값이어야 합니다.')
        copies.append({
            **c, 'raw_text': raw, 'plate_number': text,
            'valid': bool(PLATE_PATTERN.fullmatch(text)), 'ocr_confidence': conf,
        })
    frequencies = Counter(c['plate_number'] for c in copies if c['plate_number'])
    best = max(copies, key=lambda c: (c['valid'], frequencies[c['plate_number']], c['ocr_confidence']))
    reasons = []
    if not best['valid']:
        reasons.append('plate_format_invalid')
    if best['ocr_confidence'] < review_threshold:
        reasons.append('low_raw_confidence')
    texts = {c['plate_number'] for c in copies if c['plate_number']}
    if len(texts) > 1:
        reasons.append('candidate_disagreement')
    arr = list(texts)
    equal_length_pairs = [(a, b) for i, a in enumerate(arr) for b in arr[i + 1:] if len(a) == len(b)]
    if any(len(a) != len(b) for i, a in enumerate(arr) for b in arr[i + 1:]):
        reasons.append('candidate_length_disagreement')
    if any(x != y and _charset_type(x) == _charset_type(y) == 'digit'
           for a, b in equal_length_pairs for x, y in zip(a, b)):
        reasons.append('digit_disagreement_suspected')
    if any(x != y and _charset_type(x) == _charset_type(y) == 'hangul'
           for a, b in equal_length_pairs for x, y in zip(a, b)):
        reasons.append('hangul_disagreement_suspected')
    if any(len(a) == len(b) and any(_charset_type(x) != _charset_type(y) for x, y in zip(a, b))
           for i, a in enumerate(arr) for b in arr[i + 1:]):
        reasons.append('digit_hangul_type_disagreement_suspected')
    if quality:
        reasons += [x for x in quality['issues'] if x not in reasons]
    return {
        **best, 'review_required': bool(reasons), 'reasons': reasons,
        'confidence_calibrated': False, 'estimated_correct_probability': None,
        'agreement_counts': dict(frequencies), 'candidates': copies,
    }


def recognize_original(crop, recognize_once, quality, config, gate=True):
    """일반 OCR을 한 번 실행하고 필요 시 최소 크기 차단을 적용합니다."""
    if gate and 'plate_too_small' in quality['issues']:
        result = analyze_candidates([])
        result.update(ocr_skipped=True, reasons=['quality_gate', 'plate_too_small'])
        return result
    first = dict(recognize_once(crop), method='original')
    result = analyze_candidates([first], target_threshold=config.target, review_threshold=config.review_threshold)
    result['ocr_skipped'] = False
    return result


# ==============================================================================
# 번호판 전용 경량 Transformer OCR 모델 (구 plate_transformer_engine.py 통합)
# ==============================================================================

def _make_conv_block(cin, cout, stride):
    import torch.nn as nn
    return nn.Sequential(
        nn.Conv2d(cin, cout, 3, stride, 1, bias=False),
        nn.BatchNorm2d(cout),
        nn.ReLU(inplace=True),
    )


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


def _logsumexp(a, b):
    if a == -math.inf:
        return b
    if b == -math.inf:
        return a
    if a > b:
        return a + math.log1p(math.exp(b - a))
    return b + math.log1p(math.exp(a - b))


def _ctc_prefix_beam_decode_single(log_probs_np, chars, beam_size=12, top_k=6):
    t_len, c_len = log_probs_np.shape
    beams = {'': (0.0, -math.inf)}
    for t in range(t_len):
        row = log_probs_np[t]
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
                        nb_b, nb_nb = next_beams.get(prefix, (-math.inf, -math.inf))
                        next_beams[prefix] = (nb_b, _logsumexp(nb_nb, pnb + lp))
                        nb_b2, nb_nb2 = next_beams.get(new_prefix, (-math.inf, -math.inf))
                        next_beams[new_prefix] = (nb_b2, _logsumexp(nb_nb2, pb + lp))
                    else:
                        nb_b2, nb_nb2 = next_beams.get(new_prefix, (-math.inf, -math.inf))
                        next_beams[new_prefix] = (nb_b2, _logsumexp(nb_nb2, ptot + lp))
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
        return '', 0.0, False
    for cand, score in ranked:
        if strict_valid_plate(cand):
            return cand, math.exp(score / max(1, len(cand))), True
    best_p, best_s = ranked[0]
    return best_p, math.exp(best_s / max(1, len(best_p))), False


class PlateTransformerOCR:
    """번호판 전용 경량 CNN·Transformer·CTC 체크포인트 실행기."""
    def __init__(self, path, device, checkpoint=None):
        import torch
        from torch import nn

        class PlateTransformer(nn.Module):
            def __init__(self, classes, dim, layers):
                super().__init__()
                self.cnn = nn.Sequential(
                    _make_conv_block(3, 32, (2, 2)), _make_conv_block(32, 64, (2, 2)),
                    _make_conv_block(64, 128, (2, 1)), _make_conv_block(128, 192, (2, 1)),
                    _make_conv_block(192, 256, (2, 1)), nn.Conv2d(256, dim, 1),
                )
                self.position = nn.Parameter(torch.zeros(1, 128, dim))
                layer = nn.TransformerEncoderLayer(
                    dim, 4, 4 * dim, dropout=.1, activation='gelu', batch_first=True
                )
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
                    _make_conv_block(3, 32, (2, 2)), _make_conv_block(32, 64, (2, 2)),
                    _make_conv_block(64, 128, (2, 1)), _make_conv_block(128, 192, (2, 1)),
                    _make_conv_block(192, 256, (2, 1)), nn.Conv2d(256, dim, 1),
                )
                self.proj = nn.Sequential(nn.Linear(dim * 2, dim), nn.LayerNorm(dim))
                self.position = nn.Parameter(torch.zeros(1, self.time_steps, dim))
                layer = nn.TransformerEncoderLayer(
                    dim, 4, 4 * dim, dropout=dropout, activation='gelu', batch_first=True
                )
                self.encoder = nn.TransformerEncoder(layer, layers, enable_nested_tensor=False)
                self.head = nn.Linear(dim, classes)

            def forward(self, images):
                f = self.cnn(images)
                b, c, h, w = f.shape
                x = self.proj(f.permute(0, 3, 1, 2).reshape(b, w, c * h))
                return self.head(self.encoder(x + self.position[:, :w, :]))

        self.torch = torch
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
        elif self.arch == 'row_major':
            self.width, self.height = 256, 64
            self.preprocess = 'stretch'
            self.two_line_ratio = 0.0
            self.margin = 0.03
            self.model = PlateTransformer(len(self.chars) + 1, dim, layers)
        else:
            raise ValueError(f'지원하지 않는 경량 OCR 구조: {self.arch}')
        self.model.load_state_dict(obj['state_dict'], strict=True)
        self.model = self.model.to(self.device).eval()

    def recognize(self, crop_bgr):
        from PIL import Image
        torch = self.torch
        if crop_bgr is None or crop_bgr.size == 0:
            return '', 0.0
        rgb = cv2.cvtColor(crop_bgr, cv2.COLOR_BGR2RGB)
        with torch.inference_mode():
            if self.arch == 'col_concat':
                if 'unfold' in self.preprocess and rgb.shape[0] > 0 and (rgb.shape[1] / rgb.shape[0]) < self.two_line_ratio:
                    rgb = _unfold_two_line(rgb, target_h=self.height)
                if 'letterbox' in self.preprocess:
                    array = _letterbox(rgb, self.width, self.height, pad_value=128).astype(np.float32) / 127.5 - 1.0
                else:
                    array = cv2.resize(rgb, (self.width, self.height), interpolation=cv2.INTER_LINEAR).astype(np.float32) / 127.5 - 1.0
            else:
                image = Image.fromarray(rgb).resize((256, 64), Image.Resampling.BILINEAR)
                array = np.asarray(image, dtype=np.float32) / 127.5 - 1.0
            batch = torch.from_numpy(array.transpose(2, 0, 1).copy()).unsqueeze(0).to(self.device)
            logits = self.model(batch)
            if self.arch == 'col_concat':
                log_probs = logits.float().log_softmax(-1).cpu().numpy()
                text, confidence, _ = _ctc_prefix_beam_decode_single(log_probs[0], self.chars, beam_size=12)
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


class TrOCRReader:
    """기존 TrOCR과 번호판 전용 경량 Transformer 체크포인트를 읽어 추론합니다."""
    def __init__(self, path, device):
        import torch
        self.torch = torch
        self.device = torch.device(device)
        path = Path(path)
        self.light_reader = None
        self.crop_margin = .03
        bundle = None
        if path.is_file() and path.suffix.lower() in ('.pt', '.pth'):
            bundle = torch.load(path, map_location='cpu', weights_only=True)
            if isinstance(bundle, dict) and {'state_dict', 'chars', 'dim', 'layers'} <= bundle.keys() and 'format' not in bundle:
                self.light_reader = PlateTransformerOCR(path, self.device, checkpoint=bundle)
                self.model = self.light_reader.model
                self.crop_margin = self.light_reader.margin
                return
            if not isinstance(bundle, dict) or bundle.get('format') != 'ko-trocr-v1':
                raise ValueError('지원하지 않는 OCR PT 형식입니다. TrOCR 또는 경량 Transformer 모델을 지정하세요.')
        elif not path.is_dir():
            raise FileNotFoundError(f'TrOCR 모델을 찾을 수 없습니다: {path}')
        from transformers import (
            AutoTokenizer, TrOCRProcessor, ViTImageProcessor,
            VisionEncoderDecoderConfig, VisionEncoderDecoderModel, GenerationConfig,
        )

        def processors(folder):
            cfg = folder / 'processor_config.json'
            raw = json.loads(cfg.read_text(encoding='utf8')) if cfg.is_file() else {}
            nested = raw.get('image_processor')
            processor = (
                ViTImageProcessor(**nested)
                if isinstance(nested, dict) and nested.get('image_processor_type') == 'ViTImageProcessor'
                else TrOCRProcessor.from_pretrained(folder, local_files_only=True)
            )
            return processor, AutoTokenizer.from_pretrained(folder, local_files_only=True)

        if path.is_dir():
            if not (path / 'config.json').exists() and (path / 'best' / 'config.json').is_file():
                path = path / 'best'
            self.processor, self.tokenizer = processors(path)
            self.model = VisionEncoderDecoderModel.from_pretrained(path, local_files_only=True).float().to(self.device).eval()
        else:
            files = bundle.get('files')
            required = {'config.json', 'generation_config.json', 'tokenizer_config.json', 'tokenizer.json'}
            allowed = required | {
                'processor_config.json', 'preprocessor_config.json', 'special_tokens_map.json',
                'added_tokens.json', 'vocab.txt', 'vocab.json', 'merges.txt',
                'tokenizer.model', 'sentencepiece.bpe.model', 'spiece.model', 'chat_template.jinja',
            }
            if (not isinstance(files, dict) or not required <= files.keys() or files.keys() - allowed
                    or not all(isinstance(x, bytes) and len(x) <= 20_000_000 for x in files.values())):
                raise ValueError('TrOCR PT의 설정 파일이 올바르지 않습니다.')
            with tempfile.TemporaryDirectory(prefix='plate-ocr-') as temp:
                folder = Path(temp)
                for name, data in files.items():
                    (folder / name).write_bytes(data)
                self.processor, self.tokenizer = processors(folder)
                config = VisionEncoderDecoderConfig.from_pretrained(folder, local_files_only=True)
                generation = GenerationConfig.from_pretrained(folder, local_files_only=True)
            dtype = torch.float16 if bundle.get('optimization') == 'fp16' and self.device.type == 'cuda' else torch.float32
            self.model, info = VisionEncoderDecoderModel.from_pretrained(
                None, config=config, state_dict=bundle['state_dict'],
                torch_dtype=dtype, local_files_only=True, output_loading_info=True,
            )
            for key in ('missing_keys', 'unexpected_keys', 'mismatched_keys', 'error_msgs'):
                if info.get(key):
                    raise ValueError(f'모델 가중치 복원 실패: {key}: {info[key]}')
            self.model.generation_config = generation
            self.model = self.model.to(self.device).eval()

    def recognize(self, crop):
        if self.light_reader is not None:
            text, confidence = self.light_reader.recognize(crop)
            return {'raw_text': text, 'ocr_confidence': confidence}
        from PIL import Image
        torch = self.torch
        rgb = cv2.cvtColor(crop, cv2.COLOR_BGR2RGB)
        with torch.inference_mode():
            pixels = self.processor(images=Image.fromarray(rgb), return_tensors='pt').pixel_values.to(
                device=self.device, dtype=self.model.dtype
            )
            output = self.model.generate(
                pixel_values=pixels, max_new_tokens=32, num_beams=1, do_sample=False,
                return_dict_in_generate=True, output_scores=True,
            )
            text = self.tokenizer.batch_decode(output.sequences, skip_special_tokens=True)[0].strip()
            probabilities = []
            if output.scores:
                scores = self.model.compute_transition_scores(
                    output.sequences, output.scores, normalize_logits=True
                )[0]
                ids = output.sequences[0, -len(output.scores):]
                probabilities = [
                    float(x.exp().item()) for token, x in zip(ids.tolist(), scores)
                    if token not in set(self.tokenizer.all_special_ids)
                ]
        return {'raw_text': text, 'ocr_confidence': float(np.mean(probabilities)) if probabilities else 0.0}


def detections_for(detector, frame, imgsz, conf, device):
    """YOLO 결과에서 유효한 박스·신뢰도·선택적 외곽선을 추출합니다."""
    result = detector.predict(source=frame, imgsz=imgsz, conf=conf, iou=.45, device=device, verbose=False)[0]
    h, w = frame.shape[:2]
    items = []
    if result.boxes is None:
        return items
    polygons = result.masks.xy if result.masks is not None else []
    for i, box in enumerate(result.boxes):
        x1, y1, x2, y2 = map(int, box.xyxy[0].tolist())
        x1, y1 = max(0, x1), max(0, y1)
        x2, y2 = min(w, x2), min(h, y2)
        if x2 <= x1 or y2 <= y1:
            continue
        polygon = polygons[i].tolist() if i < len(polygons) and len(polygons[i]) >= 3 else None
        items.append({'bbox': [x1, y1, x2, y2], 'detection_confidence': float(box.conf[0]), 'polygon': polygon})
    return items


# ==============================================================================
# 추적기 (FrameTracker) 및 다수결 판독 정책 (RampwayReview)
# ==============================================================================

def iou(a, b):
    x1, y1 = max(a[0], b[0]), max(a[1], b[1])
    x2, y2 = min(a[2], b[2]), min(a[3], b[3])
    inter = max(0, x2 - x1) * max(0, y2 - y1)
    union = max(0, a[2] - a[0]) * max(0, a[3] - a[1]) + max(0, b[2] - b[0]) * max(0, b[3] - b[1]) - inter
    return inter / union if union else 0.0


class FrameTracker:
    """영상 속 탐지 박스를 시간·움직임·외형에 따라 추적합니다."""
    def __init__(self, max_age=1.0, min_iou=.2, ocr_interval=.0, max_history=10,
                 reconnect_min_gap=.0, appearance_match=False):
        self.max_age = max_age
        self.min_iou = min_iou
        self.ocr_interval = ocr_interval
        self.max_history = max_history
        self.reconnect_min_gap = reconnect_min_gap
        self.appearance_match = appearance_match
        self.tracks = {}
        self.next_id = 1
        self.expired = []

    def predicted_box(self, track, timestamp):
        previous = track.get('previous_box')
        previous_seen = track.get('previous_seen')
        elapsed = timestamp - track['seen']
        if previous is None or previous_seen is None or not 0 < elapsed <= self.max_age:
            return track['box']
        interval = track['seen'] - previous_seen
        if interval <= 0:
            return track['box']
        ratio = min(elapsed / interval, 10.0)
        current = track['box']
        predicted = [current[k] + ratio * (current[k] - previous[k]) for k in range(4)]
        for a, b in ((0, 2), (1, 3)):
            old = current[b] - current[a]
            new = predicted[b] - predicted[a]
            if old <= 0 or not .5 * old <= new <= 2 * old:
                return current
        return predicted

    def update(self, boxes, timestamp, appearances=None):
        expired = [i for i, t in self.tracks.items() if timestamp - t['seen'] >= self.max_age]
        for i in expired:
            self.expired.append((i, self.tracks.pop(i)))
        pairs = sorted(
            ((max(iou(t['box'], box), iou(self.predicted_box(t, timestamp), box)), i, j)
             for i, t in self.tracks.items() for j, box in enumerate(boxes)),
            reverse=True,
        )
        used_tracks = set()
        used_boxes = set()
        matches = {}
        for overlap, i, j in pairs:
            if overlap < self.min_iou:
                break
            if i not in used_tracks and j not in used_boxes:
                used_tracks.add(i)
                used_boxes.add(j)
                matches[j] = i
        reconnect = []
        for i, t in self.tracks.items():
            if i in used_tracks or not self.reconnect_min_gap <= timestamp - t['seen'] < self.max_age:
                continue
            current = t['box']
            previous = t.get('previous_box')
            prev_time = t.get('previous_seen')
            width = current[2] - current[0]
            height = current[3] - current[1]
            if width <= 0 or height <= 0:
                continue
            cx = (current[0] + current[2]) / 2
            cy = (current[1] + current[3]) / 2
            if previous is not None and prev_time is not None and t['seen'] > prev_time:
                factor = min((timestamp - t['seen']) / (t['seen'] - prev_time), 10.0)
                cx += factor * (cx - (previous[0] + previous[2]) / 2)
                cy += factor * (cy - (previous[1] + previous[3]) / 2)
            for j, box in enumerate(boxes):
                if j in used_boxes:
                    continue
                w = box[2] - box[0]
                h = box[3] - box[1]
                if not .65 * width <= w <= 1.55 * width or not .65 * height <= h <= 1.55 * height:
                    continue
                dx = ((box[0] + box[2]) / 2 - cx) / width
                dy = ((box[1] + box[3]) / 2 - cy) / height
                if dx * dx + dy * dy <= 1.25 ** 2:
                    reconnect.append((i, j))
        track_count = {i: sum(a == i for a, b in reconnect) for i, j in reconnect}
        box_count = {j: sum(b == j for a, b in reconnect) for i, j in reconnect}
        for i, j in reconnect:
            if track_count[i] == 1 and box_count[j] == 1:
                matches[j] = i
                used_tracks.add(i)
                used_boxes.add(j)
        if self.appearance_match and appearances is not None:
            similar = []
            for i, track in self.tracks.items():
                if i in used_tracks:
                    continue
                references = track.get('appearances', [])
                for j, feature in enumerate(appearances):
                    if j in used_boxes or feature is None or not references:
                        continue
                    score = max(float(np.dot(feature, ref)) for ref in references)
                    if score >= .91:
                        similar.append((i, j))
            for i, j in similar:
                if sum(a == i for a, b in similar) == 1 and sum(b == j for a, b in similar) == 1:
                    matches[j] = i
                    used_tracks.add(i)
                    used_boxes.add(j)
        found = []
        for j, box in enumerate(boxes):
            tid = matches.get(j)
            if tid is None:
                tid = self.next_id
                self.next_id += 1
                self.tracks[tid] = {
                    'box': box, 'first_seen': timestamp, 'seen': timestamp, 'last_ocr': None, 'history': []
                }
            track = self.tracks[tid]
            if j in matches:
                track['previous_box'] = track['box']
                track['previous_seen'] = track['seen']
            track['box'] = box
            track['seen'] = timestamp
            if self.appearance_match and appearances is not None and appearances[j] is not None:
                references = track.setdefault('appearances', [])
                references.append(appearances[j])
                del references[:-3]
            found.append((tid, track))
        return found

    @staticmethod
    def appearance(crop):
        if crop is None or crop.size == 0 or crop.shape[0] < 12 or crop.shape[1] < 40:
            return None
        gray = cv2.cvtColor(crop, cv2.COLOR_BGR2GRAY)
        gray = cv2.resize(gray, (96, 32), interpolation=cv2.INTER_AREA).astype(np.float32)
        detail = gray - cv2.GaussianBlur(gray, (0, 0), 2.0)
        norm = float(np.linalg.norm(detail))
        if norm < 3.0 * math.sqrt(detail.size):
            return None
        return (detail / norm).reshape(-1)

    def pop_expired(self):
        expired, self.expired = self.expired, []
        return expired

    def finish(self):
        remaining = self.pop_expired() + list(self.tracks.items())
        self.tracks.clear()
        return remaining

    def due(self, track, timestamp):
        if self.ocr_interval <= 0:
            return True
        return track['last_ocr'] is None or timestamp - track['last_ocr'] >= self.ocr_interval - 1e-9

    def add(self, track, timestamp, result):
        track['last_ocr'] = timestamp
        track['history'].append({'frame_time': timestamp, 'result': result})
        track['history'] = track['history'][-self.max_history:]


class RampwayReview:
    """YOLO 0.5 이상 + 번호판 규격 일치 + OCR 신뢰도 98.5% 이상 최대 10장(선명도·크기 우선) 다수결 정책."""
    def __init__(self, min_detection_conf=0.5, max_images=10, min_images=2, min_ocr_conf=0.985):
        self.config = SimpleNamespace(target=min_ocr_conf, review_threshold=.8)
        self.min_detection_conf = min_detection_conf
        self.max_images = max_images
        self.min_images = min_images
        self.min_ocr_conf = min_ocr_conf

    def state(self, track):
        return track.setdefault('rampway_review', {
            'images': [], 'ordinary_calls': 0,
            'session_id': str(uuid4()), 'recognized_at': datetime.now(timezone.utc),
            'finalized': False, 'final_summary': None,
        })

    def is_finalized(self, track):
        return self.state(track).get('finalized', False)

    @staticmethod
    def _quality_sort_key(candidate):
        """안 잘림 > 선명도(라플라시안 분산) > 크기(해상도 면적) > OCR 신뢰도 > 먼저 촬영된 순."""
        return (
            1 if not candidate.get('clipped') else 0,
            float(candidate.get('sharpness') or 0.0),
            int(candidate.get('area') or 0),
            float(candidate.get('ocr_confidence') or 0.0),
            -float(candidate.get('frame_time') or 0.0),
            -int(candidate.get('frame') or 0),
        )

    def _vote(self, images):
        """보관된 유효 이미지(규격 일치 & 신뢰도 98.5% 이상)들을 다수결로 집계합니다.

        반환: (selected_plate, selected_candidate, reason, is_tie)
        """
        valid_images = [
            img for img in images
            if img.get('valid') and img.get('plate_number') and float(img.get('ocr_confidence') or 0.0) >= self.min_ocr_conf
        ]
        if len(valid_images) < self.min_images:
            return '', None, 'insufficient_frames', False
        counts = Counter(img['plate_number'] for img in valid_images)
        top_count = max(counts.values())
        winners = [plate for plate, count in counts.items() if count == top_count]
        if len(winners) > 1:
            # 동률(예: 5:5, 2:2:2:2:2): 아직 차량이 보이면 더 선명한 프레임으로 갱신 시도
            best = max(valid_images, key=self._quality_sort_key)
            return '', best, 'ordinary_disagreement', True
        winner = winners[0]
        winner_images = [img for img in valid_images if img['plate_number'] == winner]
        selected = max(winner_images, key=self._quality_sort_key)
        return winner, selected, None, False

    def ready(self, track):
        """최대 10장이 모이고 다수결 단독 1위가 정해졌을 때만 즉시 확정합니다.

        동률일 때는 선명도/크기 우선으로 사진을 계속 갱신하며 판독을 이어갑니다.
        """
        state = self.state(track)
        if state.get('finalized') or len(state['images']) < self.max_images:
            return False
        plate, _, reason, is_tie = self._vote(state['images'])
        return bool(plate and reason is None and not is_tie)

    def reconnect_finalized(self, tracker, plates):
        """끊어진 추적에서 다수결로 확인된 기존 번호판의 신원을 연결합니다."""
        visible_ids = {plate['track_id'] for plate in plates}
        for plate in plates:
            track_id = plate['track_id']
            track = tracker.tracks[track_id]
            state = self.state(track)
            if state['finalized']:
                continue
            text, _, reason, is_tie = self._vote(state['images'])
            if not text or reason is not None or is_tie:
                continue
            if sum(p['analysis'].get('plate_number') == text for p in plates) != 1:
                continue
            matches = []
            for previous_id, previous in tracker.tracks.items():
                if previous_id in visible_ids or previous_id == track_id:
                    continue
                old = self.state(previous)
                if not old['finalized']:
                    continue
                summary = old['final_summary']
                if (summary['plate_number'] == text and not summary['reasons'] and
                        track['seen'] - previous['seen'] < tracker.max_age):
                    matches.append(previous_id)
            if len(matches) != 1:
                continue
            previous_id = matches[0]
            previous = tracker.tracks[previous_id]
            track['rampway_review'] = self.state(previous)
            track['first_seen'] = previous['first_seen']
            track['appearances'] = (previous.get('appearances', []) + track.get('appearances', []))[-3:]
            tracker.tracks[previous_id] = track
            del tracker.tracks[track_id]
            visible_ids.remove(track_id)
            visible_ids.add(previous_id)
            plate['track_id'] = previous_id
            plate['analysis'] = self.summary(track)

    def observe(self, track, result, frame_id, timestamp, quality, detection, method='original'):
        self.state(track)

    def keep_image(self, track, crop, quality, detection, frame_id, timestamp, result=None):
        """YOLO 0.5 이상 + 번호판 규격 일치 + OCR 신뢰도 98.5% 이상만 선명도·크기 우선으로 최대 10장 유지."""
        if self.is_finalized(track) or not result or result.get('ocr_skipped') or result.get('ocr_confidence') is None:
            return
        det_conf = detection.get('detection_confidence')
        if det_conf is None or float(det_conf) < self.min_detection_conf:
            return
        if not bool(result.get('valid')) or not (result.get('plate_number') or ''):
            return
        ocr_conf = float(result['ocr_confidence'])
        if ocr_conf < self.min_ocr_conf:
            return
        state = self.state(track)
        if any(x['frame'] == frame_id for x in state['images']):
            return
        metrics = (quality or {}).get('metrics') or {}
        width = int(metrics.get('width') or (crop.shape[1] if isinstance(crop, np.ndarray) and crop.ndim >= 2 else 0))
        height = int(metrics.get('height') or (crop.shape[0] if isinstance(crop, np.ndarray) and crop.ndim >= 2 else 0))
        sharpness = float(metrics.get('laplacian_variance') or 0.0)
        clipped = bool(metrics.get('frame_boundary_clipped'))
        candidate = {
            'frame': frame_id,
            'frame_time': timestamp,
            'crop': crop.copy(),
            'plate_number': result.get('plate_number') or '',
            'raw_text': result.get('raw_text') or '',
            'valid': True,
            'ocr_confidence': ocr_conf,
            'detection_confidence': float(det_conf),
            'sharpness': sharpness,
            'area': width * height,
            'clipped': clipped,
        }
        state['images'].append(candidate)
        state['images'].sort(key=self._quality_sort_key, reverse=True)
        del state['images'][self.max_images:]

    def summary(self, track):
        state = self.state(track)
        if state.get('finalized'):
            return state['final_summary']
        images = state['images']
        if not images:
            return {
                'plate_number': '', 'ocr_confidence': None, 'confirmed': False,
                'valid': False, 'reasons': [], 'review_required': False,
            }
        plate, selected, _, _ = self._vote(images)
        best = selected or images[0]
        return {
            'plate_number': plate or best['plate_number'],
            'raw_text': best['raw_text'],
            'ocr_confidence': best['ocr_confidence'],
            'valid': best['valid'],
            'confirmed': False,
            'reasons': [],
            'review_required': False,
        }

    def _final(self, item, plate='', selected=None, reason=None):
        track = item['track']
        state = self.state(track)
        images = state['images']
        best = selected or (images[0] if images else None)
        original = images[0] if images else None
        counts = dict(Counter(img['plate_number'] for img in images if img.get('plate_number')))
        result = {
            'event_type': 'track_final',
            'source': item['source'],
            'track_id': item['track_id'],
            'session_id': state['session_id'],
            'recognized_at': state['recognized_at'],
            'last_seen': track['seen'],
            'duration_ms': max(0, round((item['timestamp'] - track.get('first_seen', item['timestamp'])) * 1000)),
            'ordinary_ocr_calls': state['ordinary_calls'],
            # 기존 DB 스키마 호환용. 새 결과는 항상 0과 NULL이다.
            'retry_attempts': 0,
            'retry_details': None,
            'original_plate_number': original['plate_number'] if original else None,
            'selected_crop': best['crop'] if best else None,
            'detection_confidence': best['detection_confidence'] if best else None,
            'status': 'confirmed' if plate and not reason else 'manual_review',
            'analysis': {
                'plate_number': plate or (best['plate_number'] if best else ''),
                'ocr_confidence': best['ocr_confidence'] if best else None,
                'confirmed': bool(plate and not reason),
                'reasons': [reason] if reason else [],
                'review_required': bool(reason),
                'vote_counts': counts,
                'candidates': [{k: v for k, v in x.items() if k != 'crop'} for x in images[:2]],
            },
        }
        state['final_summary'] = dict(result['analysis'], confirmed=False)
        state['finalized'] = True
        state['images'] = []
        return result

    def enqueue(self, track_id, track, source, timestamp, end_reason):
        state = self.state(track)
        if state.get('finalized'):
            return None
        images = state['images']
        item = {'track_id': track_id, 'track': track, 'source': str(source), 'timestamp': timestamp}
        plate, selected, reason, _ = self._vote(images)
        if reason is not None:
            # 유효 사진(규격 일치 & 신뢰도 98.5% 이상)이 2장 미만이면 프론트/DB로 보내지 않는다.
            if end_reason == 'stream_end' or reason == 'insufficient_frames':
                state['finalized'] = True
                state['images'] = []
                return None
            return self._final(item, selected=selected, reason=reason)
        return self._final(item, plate=plate, selected=selected)


def handle_frame(frame, source, frame_id, timestamp, detector, reader, tracker, store, args, run_id, deferred=None):
    """한 프레임의 탐지·추적·품질 측정·OCR(YOLO 신뢰도 0.5 이상)·후보 보관을 수행합니다."""
    detections = detections_for(detector, frame, args.imgsz, args.conf, args.yolo_device)
    appearances = None
    if tracker.appearance_match:
        appearances = [tracker.appearance(frame[y1:y2, x1:x2]) for x1, y1, x2, y2 in (d['bbox'] for d in detections)]
    tracks = tracker.update([d['bbox'] for d in detections], timestamp, appearances)
    min_det_conf = getattr(deferred, 'min_detection_conf', 0.5) if deferred is not None else 0.0
    events = []
    for detection, (track_id, track) in zip(detections, tracks):
        x1, y1, x2, y2 = detection['bbox']
        crop = frame[y1:y2, x1:x2]
        quality = assess_quality(crop, detection['bbox'], frame.shape, detection['polygon'], args.quality_config)
        margin = getattr(reader, 'crop_margin', .03)
        px, py = round((x2 - x1) * margin), round((y2 - y1) * margin)
        height, width = frame.shape[:2]
        ocr_crop = frame[max(0, y1 - py):min(height, y2 + py), max(0, x1 - px):min(width, x2 + px)]
        finalized = deferred is not None and deferred.is_finalized(track)
        det_ok = float(detection.get('detection_confidence') or 0.0) >= min_det_conf
        # 0.15초 주기 제약 없이, YOLO 신뢰도 0.5 이상인 프레임에서 바로 OCR 실행
        due = not finalized and det_ok and tracker.due(track, timestamp) and (
            deferred is None or not deferred.summary(track)['confirmed']
        )
        result = None
        if due:
            config = deferred.config if deferred is not None else OcrConfig()
            result = recognize_original(ocr_crop, reader.recognize, quality, config, gate=False)
            if not result['ocr_skipped'] and deferred is not None:
                deferred.state(track)['ordinary_calls'] += 1
                deferred.observe(track, result, frame_id, timestamp, quality, detection)
            tracker.add(track, timestamp, result)
        if deferred is not None:
            track['last_frame'] = frame_id
            deferred.keep_image(track, ocr_crop, quality, detection, frame_id, timestamp, result)
            summary = deferred.summary(track)
        else:
            summary = analyze_candidates([])
        current_skipped = bool(result and result['ocr_skipped'])
        reasons = set(summary['reasons'])
        event = {
            'source': str(source),
            'frame': frame_id,
            'video_time_seconds': round(timestamp, 3),
            'track_id': track_id,
            **detection,
            'quality': quality,
            'ocr_attempted': bool(due and not current_skipped),
            'ocr_skipped_for_quality': current_skipped,
            'latest_attempt': result,
            'analysis': {**summary, 'reasons': sorted(reasons), 'review_required': bool(reasons)},
            'caution': '품질 판정과 오류 유형은 검증 전 휴리스틱이며, 신뢰도는 보정되지 않았습니다.',
        }
        if deferred is not None:
            event['candidate_buffer_size'] = len(deferred.state(track)['images'])
            event['analysis']['review_required'] = False
            event['analysis']['provisional'] = True
        events.append(event)
    return {
        'source': str(source),
        'frame': frame_id,
        'video_time_seconds': round(timestamp, 3),
        'status': 'detected' if events else 'no_detection',
        'plates': events,
    }


# ==============================================================================
# 웹 스트림·화면 상태 관리
# ==============================================================================

def display_quality(quality):
    """측정 불가와 경고 없음을 구분해 현재 프레임의 품질 안내를 전달한다."""
    if not isinstance(quality, dict):
        return {
            'available': False, 'issues': [], 'guidance': [], 'metrics': {},
            'occlusion': 'unknown', 'thresholds_validated': False,
        }
    metrics = quality.get('metrics') or {}
    return {
        'available': True,
        'issues': list(quality.get('issues') or []),
        'guidance': list(quality.get('guidance') or []),
        'metrics': {
            'width': metrics.get('width'),
            'height': metrics.get('height'),
            'mean_brightness': metrics.get('mean_brightness'),
            'laplacian_variance': metrics.get('laplacian_variance'),
            'tilt_degrees': metrics.get('tilt_degrees'),
            'frame_boundary_clipped': metrics.get('frame_boundary_clipped'),
        },
        'occlusion': 'unknown',
        'thresholds_validated': bool(quality.get('thresholds_validated', False)),
    }


class MemoryStore:
    def put(self, *args, **kwargs):
        pass


def draw_plate_boxes(frame, plates):
    if not plates:
        return frame
    annotated = frame.copy()
    height, width = annotated.shape[:2]
    for plate in plates:
        x1, y1, x2, y2 = map(int, plate['bbox'])
        x1, x2 = max(0, min(width - 1, x1)), max(0, min(width - 1, x2))
        y1, y2 = max(0, min(height - 1, y1)), max(0, min(height - 1, y2))
        if x2 > x1 and y2 > y1:
            cv2.rectangle(annotated, (x1, y1), (x2, y2), (0, 220, 60), 2)
            confidence = plate.get('detection_confidence')
            if isinstance(confidence, (int, float)) and 0 <= confidence <= 1:
                label = f'YOLO {confidence * 100:.1f}%'
                text_y = y1 - 5 if y1 >= 18 else min(height - 1, y1 + 16)
                cv2.putText(annotated, label, (x1, text_y), cv2.FONT_HERSHEY_SIMPLEX,
                            .5, (0, 220, 60), 2, cv2.LINE_AA)
    return annotated


class OcclusionMonitor:
    def __init__(self):
        self.tracks = {}

    def update(self, track_id, attempt=None):
        state = self.tracks.setdefault(track_id, {'baseline': None, 'bad': 0, 'good': 0, 'suspected': False})
        if attempt is None:
            return state['suspected']
        text = re.sub(r'[^0-9가-힣]', '', str(attempt.get('raw_text') or ''))
        confidence = attempt.get('ocr_confidence')
        if not isinstance(confidence, (int, float)) or not 0 <= confidence <= 1:
            return state['suspected']
        baseline = state['baseline']
        short = len(text) <= 5
        degraded = bool(baseline and (len(text) < len(baseline['text']) - 1 or
                                      confidence <= baseline['confidence'] - .20))
        if short or degraded:
            state['bad'] += 1
            state['good'] = 0
            if state['bad'] >= 2:
                state['suspected'] = True
        else:
            state['bad'] = 0
            state['good'] += 1
            if state['good'] >= 2:
                state['suspected'] = False
        if attempt.get('valid') and confidence >= .80 and len(text) >= 6:
            if baseline is None or confidence > baseline['confidence']:
                state['baseline'] = {'text': text, 'confidence': confidence}
        return state['suspected']

    def forget(self, track_id):
        self.tracks.pop(track_id, None)


class Trial:
    """단일 카메라의 수신·판독 스레드와 화면에 보여 줄 결과를 관리합니다."""
    def __init__(self, source, project, yolo, ocr, device, imgsz, conf, quality_monitor=False, database=None):
        self.source, self.project = source, project
        self.yolo, self.ocr = yolo, ocr
        self.device, self.imgsz, self.conf = device, imgsz, conf
        self.quality_monitor = quality_monitor
        self.lock = threading.RLock()
        self.annotation_ready = threading.Condition(self.lock)
        self.capture = None
        self.worker = None
        self.stop_event = threading.Event()
        self.state = '중지'
        self.error = None
        self.current = []
        self.current_crops = {}
        self.recent_crops = {}
        self.results = []
        # 6-1: 한 번 판독 완료된 번호판은 최대 1초 동안 비슷한 번호판(1글자 차이) 재반환 차단
        self.similar_cooldown_seconds = 1.0
        self.recent_finalized = {}
        self.frames = 0
        self.annotated_frame = None
        self.annotated_sequence = 0
        self.annotated_received_at = None
        self.overlay_received_at = None
        self.overlay_size = None
        self.reader = self.detector = None
        self.db_worker = None
        if database is not None:
            from rampway_db import DatabaseWorker
            self.db_worker = DatabaseWorker(database, self._db_finished)

    def _is_suppressed_similar(self, plate_number, now):
        """직전 1초 이내 판독된 번호판과 편집거리 1 이내인지 검사합니다."""
        normalized = normalize(plate_number)
        if not normalized:
            return False
        expired = [k for k, ts in self.recent_finalized.items() if now - ts > self.similar_cooldown_seconds]
        for k in expired:
            self.recent_finalized.pop(k, None)
        for recent_plate in self.recent_finalized:
            if edit_distance(normalized, recent_plate) <= 1:
                return True
        return False

    def _remember_finalized(self, plate_number, now):
        normalized = normalize(plate_number)
        if normalized:
            self.recent_finalized[normalized] = now

    def _db_finished(self, session_id, result):
        with self.lock:
            if result.get('status') == 'DUPLICATE':
                self.results = [item for item in self.results if item.get('session_id') != session_id]
                self.recent_crops.pop(session_id, None)
                return
            for item in self.results:
                if item.get('session_id') == session_id:
                    item['database'] = result
                    item['status'] = (
                        'matched_candidate' if result.get('status') == 'SUCCESS' else
                        'manual_review' if result.get('status') == 'MANUAL_REVIEW' else 'db_error'
                    )
                    break

    def open_camera(self):
        sys.path.insert(0, str(self.project))
        from camera_gpu_test import LatestCapture
        self.capture = LatestCapture(self.source, replay_file=Path(self.source).is_file())
        self.capture.start()

    def status(self):
        with self.lock:
            cap = self.capture
            return {
                'camera_ready': bool(cap and cap.sequence and not cap.finished and not cap.error),
                'camera_error': (cap.error or ('카메라 연결이 종료됐습니다.' if cap.finished else None))
                if cap else '카메라가 시작되지 않았습니다.',
                'recognition': self.state,
                'error': self.error,
                'processed_frames': self.frames,
                'quality_monitor': self.quality_monitor,
            }

    def snapshot(self):
        with self.lock:
            finished = [item for item in self.results if item['database']['status'] != 'PENDING']
            return {'current': [], 'results': list(reversed(finished))}

    def overlay(self):
        with self.lock:
            age = None if self.overlay_received_at is None else max(0, (time.monotonic() - self.overlay_received_at) * 1000)
            active = self.state == '판독 중' and not self.stop_event.is_set()
            return {
                'frameSize': self.overlay_size,
                'ageMs': age,
                'plates': [
                    {'trackId': p['track_id'], 'bbox': p['bbox'], 'confidence': p['detection_confidence']}
                    for p in self.current
                ] if active and self.overlay_size is not None else [],
            }

    def current_crop(self, track_id):
        with self.lock:
            crop = self.current_crops.get(track_id)
            return None if crop is None else crop.copy()

    def recent_crop(self, session_id):
        with self.lock:
            return self.recent_crops.get(session_id)

    def start(self):
        with self.lock:
            if self.worker and self.worker.is_alive():
                if self.stop_event.is_set():
                    raise HTTPException(409, '이전 판독이 종료 중입니다. 잠시 뒤 다시 시도해 주세요.')
                return
            if not self.capture or self.capture.finished:
                raise HTTPException(503, '카메라에 연결되어 있지 않습니다. 서버를 재시작하세요.')
            self.stop_event.clear()
            self.error = None
            self.current = []
            self.current_crops = {}
            self.recent_crops = {}
            self.results = []
            self.recent_finalized = {}
            self.frames = 0
            self.annotated_frame = None
            self.annotated_sequence = 0
            self.annotated_received_at = None
            self.state = '모델 준비 중'
            self.worker = threading.Thread(target=self._run, name='ocr-worker', daemon=True)
            self.worker.start()

    def stop(self):
        with self.lock:
            if self.worker and self.worker.is_alive():
                self.state = '종료 중'
                self.stop_event.set()
            else:
                self.state = '중지'
            self.annotation_ready.notify_all()

    def _append_final(self, final):
        if not final:
            return
        a = final['analysis']
        plate_number = a.get('plate_number') or ''
        now = time.monotonic()
        with self.lock:
            # 6-1: 직전 1초 이내 판독된 번호판과 편집거리 1 이내면 중복 오인식으로 차단 (확정·수동검토 공통)
            if plate_number and self._is_suppressed_similar(plate_number, now):
                return
            if plate_number:
                self._remember_finalized(plate_number, now)
        item = {
            'track_id': final['track_id'],
            'plate': plate_number,
            'confidence': a.get('ocr_confidence'),
            'status': 'candidate' if final['status'] == 'confirmed' else 'manual_review',
            'reasons': a.get('reasons', []),
            'original': {'plate': final.get('original_plate_number')},
            'session_id': final['session_id'],
            'database': {'status': 'PENDING' if self.db_worker else 'NOT_CONFIGURED'},
            'at': time.strftime('%H:%M:%S'),
        }
        crop = final.get('selected_crop')
        encoded = None
        if crop is not None:
            ok, jpeg = cv2.imencode('.jpg', crop, [cv2.IMWRITE_JPEG_QUALITY, 85])
            if ok:
                encoded = jpeg.tobytes()
        with self.lock:
            self.results.append(item)
            self.results = self.results[-100:]
            if encoded:
                self.recent_crops[final['session_id']] = encoded
                while len(self.recent_crops) > 20:
                    self.recent_crops.pop(next(iter(self.recent_crops)))
        if self.db_worker:
            if crop is not None and encoded is None:
                final['analysis']['reasons'].append('crop_encoding_failed')
                final['status'] = 'manual_review'
            if not self.db_worker.submit(final, encoded):
                self._db_finished(final['session_id'], {'status': 'DB_ERROR', 'reason': 'queue_full'})

    def _run(self):
        tracker = review = None
        try:
            import torch
            from ultralytics import YOLO
            if self.device.startswith('cuda') and not torch.cuda.is_available():
                raise RuntimeError('CUDA를 사용할 수 없습니다. GPU 환경을 확인하세요.')
            with GPU_INFERENCE_LOCK:
                if self.reader is None:
                    self.reader = TrOCRReader(self.ocr, self.device)
                if self.detector is None:
                    self.detector = YOLO(str(self.yolo))
            # 확정 전 일반 OCR을 추적별로 0.5초 간격으로 실행합니다.
            # 판독 완료 여부와 관계없이 탐지 박스가 마지막으로 관측된 뒤 5초까지 추적 ID를 유지한다.
            tracker = FrameTracker(max_age=self.reentry_seconds, ocr_interval=.5, reconnect_min_gap=0.0,
                                   appearance_match=True)
            occlusion = OcclusionMonitor()
            quality_ocr_times = {}
            review = RampwayReview(min_detection_conf=max(0.5, float(self.conf)))
            options = SimpleNamespace(
                imgsz=self.imgsz, conf=self.conf, yolo_device=self.device,
                quality_config=QualityConfig(), no_quality_gate=False,
                target_threshold=.985, review_threshold=.8, calibration=None,
            )
            with self.lock:
                if not self.stop_event.is_set():
                    self.state = '판독 중'
            previous = 0
            while not self.stop_event.is_set():
                received = self.capture.next(previous)
                if received is None:
                    if self.capture.finished:
                        raise RuntimeError(self.capture.error or '카메라 연결이 종료됐습니다.')
                    continue
                previous, received_at, frame = received
                # 실시간 추적의 5초 유예는 노트북에서 프레임을 받은 단조시계 기준이다.
                with GPU_INFERENCE_LOCK:
                    event = handle_frame(
                        frame, self.source, previous, received_at, self.detector,
                        self.reader, tracker, MemoryStore(), options, 'web-trial', review,
                    )
                review.reconnect_finalized(tracker, event['plates'])
                for tid, track in tracker.pop_expired():
                    occlusion.forget(tid)
                    quality_ocr_times.pop(tid, None)
                    self._append_final(review.enqueue(tid, track, self.source, received_at, 'track_lost'))
                active = []
                current_crops = {}
                quality_ocr_used = False
                for plate in event['plates']:
                    a = plate['analysis']
                    tid = plate['track_id']
                    track = tracker.tracks.get(tid)
                    if track is not None and review.ready(track):
                        # RampwayReview 기준을 충족한 상위 판독을 관측 종료 전 최종 검토로 넘긴다.
                        self._append_final(review.enqueue(tid, track, self.source, received_at, 'buffer_full'))
                    x1, y1, x2, y2 = map(int, plate['bbox'])
                    h, w = frame.shape[:2]
                    x1, x2 = max(0, min(w, x1)), max(0, min(w, x2))
                    y1, y2 = max(0, min(h, y1)), max(0, min(h, y2))
                    box = [x1, y1, x2, y2]
                    if x2 > x1 and y2 > y1:
                        current_crops[tid] = frame[y1:y2, x1:x2].copy()
                    attempt = plate['latest_attempt'] if plate['ocr_attempted'] else None
                    if (self.quality_monitor and attempt is None and a.get('confirmed') and not quality_ocr_used and
                            received_at - quality_ocr_times.get(tid, float('-inf')) >= 1.0):
                        x1, y1, x2, y2 = plate['bbox']
                        px, py = round((x2 - x1) * .03), round((y2 - y1) * .03)
                        h, w = frame.shape[:2]
                        crop = frame[max(0, y1 - py):min(h, y2 + py), max(0, x1 - px):min(w, x2 + px)]
                        quality_ocr_times[tid] = received_at
                        quality_ocr_used = True
                        try:
                            with GPU_INFERENCE_LOCK:
                                attempt = self.reader.recognize(crop)
                        except Exception:
                            attempt = None
                    quality = display_quality(plate.get('quality'))
                    if self.quality_monitor and occlusion.update(tid, attempt):
                        quality['occlusion'] = 'suspected'
                        quality['issues'].append('occlusion_or_clipping_suspected')
                        quality['guidance'].append('가림·잘림 또는 촬영 상태 저하가 의심됩니다. 번호판 전체가 보이는 화면을 확인하세요.')
                    active.append({
                        'track_id': plate['track_id'],
                        'plate': a.get('plate_number') or '',
                        'bbox': box,
                        'crop_available': tid in current_crops,
                        'crop_version': previous,
                        'detection_confidence': plate.get('detection_confidence'),
                        'confidence': a.get('ocr_confidence'),
                        'confirmed': a.get('confirmed', False),
                        'quality': quality,
                    })
                annotated = draw_plate_boxes(frame, event['plates'])
                with self.lock:
                    self.current = active
                    self.current_crops = current_crops
                    self.frames += 1
                    self.annotated_frame = annotated
                    self.annotated_sequence = previous
                    self.annotated_received_at = received_at
                    self.overlay_received_at = received_at
                    self.overlay_size = [frame.shape[1], frame.shape[0]]
                    self.annotation_ready.notify_all()
        except Exception as exc:
            with self.lock:
                self.error = f'{type(exc).__name__}: {exc}'
                self.state = '오류'
        finally:
            if tracker is not None and review is not None:
                for tid, track in tracker.finish():
                    self._append_final(review.enqueue(tid, track, self.source, track['seen'], 'stream_end'))
            with self.lock:
                self.current = []
                self.current_crops = {}
                if self.state != '오류':
                    self.state = '중지'
                self.annotation_ready.notify_all()

    def stream(self):
        capture = self.capture
        previous = 0
        displayed_annotation = 0
        sent = 0
        last_log = time.monotonic()
        while capture is not None and self.capture is capture:
            with self.annotation_ready:
                recognizing = self.state == '판독 중'
                if recognizing:
                    self.annotation_ready.wait_for(
                        lambda: self.state != '판독 중' or
                        (self.annotated_frame is not None and self.annotated_sequence != displayed_annotation) or
                        self.capture is not capture or capture.finished,
                        timeout=1.0,
                    )
                    if self.state != '판독 중':
                        continue
                    if self.capture is not capture or capture.finished:
                        return
                    if self.annotated_frame is None or self.annotated_sequence == displayed_annotation:
                        continue
                    frame = self.annotated_frame.copy()
                    displayed_annotation = self.annotated_sequence
                    received_at = self.annotated_received_at
                else:
                    displayed_annotation = 0
            if recognizing:
                ok, encoded = cv2.imencode('.jpg', frame, [cv2.IMWRITE_JPEG_QUALITY, 85])
                if not ok:
                    continue
                payload = encoded.tobytes()
            else:
                item = capture.next_jpeg(previous)
                if item is None:
                    if self.capture is not capture or capture.finished:
                        return
                    continue
                previous, received_at, payload = item
            if self.capture is not capture or capture.finished:
                return
            age_ms = max(0, (time.monotonic() - received_at) * 1000) if received_at is not None else 0
            header = (
                f'--frame\r\nContent-Type: image/jpeg\r\nContent-Length: {len(payload)}\r\n'
                f'X-AI-Receive-Age-Ms: {age_ms:.1f}\r\n\r\n'
            ).encode('ascii')
            yield header + payload + b'\r\n'
            sent += 1
            now = time.monotonic()
            if now - last_log >= 2.0:
                print(
                    f'[STREAM] {sent / (now - last_log):.1f}fps | 크기 {len(payload) / 1024:.1f}KB | '
                    f'AI 수신 후 {age_ms:.0f}ms | 모드 {"인식(박스)" if recognizing else "원본"}',
                    flush=True,
                )
                sent = 0
                last_log = now

    def close(self):
        self.stop()
        if self.worker:
            self.worker.join(timeout=10)
        if self.capture:
            self.capture.close()


def make_app(trial):
    @asynccontextmanager
    async def lifespan(app):
        trial.open_camera()
        try:
            yield
        finally:
            trial.close()

    app = FastAPI(lifespan=lifespan)
    app.mount('/static', StaticFiles(directory=ROOT / 'static'), name='static')

    @app.get('/')
    def index():
        return FileResponse(ROOT / 'static' / 'index.html')

    @app.get('/api/cameras/1/status')
    def status():
        return trial.status()

    @app.post('/api/cameras/1/recognition/start')
    def start():
        trial.start()
        return trial.status()

    @app.post('/api/cameras/1/recognition/stop')
    def stop():
        trial.stop()
        return trial.status()

    @app.get('/api/cameras/1/stream')
    def stream():
        return StreamingResponse(
            trial.stream(),
            media_type='multipart/x-mixed-replace; boundary=frame',
            headers={'Cache-Control': 'no-store, no-cache', 'X-Accel-Buffering': 'no'},
        )

    @app.get('/api/results')
    def results():
        return trial.snapshot()

    return app


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', default='http://192.168.10.6:8000/video')
    parser.add_argument('--project', type=Path, default=ROOT)
    parser.add_argument('--yolo', type=Path, default=ROOT / 'models' / 'Rwdetect.pt')
    parser.add_argument('--ocr', type=Path, default=ROOT / 'models' / 'RwOCR.pt')
    parser.add_argument('--device', default='cuda:0')
    parser.add_argument('--imgsz', type=int, default=960)
    parser.add_argument('--conf', type=float, default=.5)
    parser.add_argument('--port', type=int, default=8001)
    parser.add_argument('--quality-monitor', action='store_true', help='시험용 가림 의심 안내와 추가 OCR을 켭니다.')
    args = parser.parse_args()
    import uvicorn
    trial = Trial(args.source, args.project, args.yolo, args.ocr, args.device, args.imgsz, args.conf, args.quality_monitor)
    uvicorn.run(make_app(trial), host='127.0.0.1', port=args.port, log_level='warning')

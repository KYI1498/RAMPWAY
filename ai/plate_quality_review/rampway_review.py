"""RampWay 영상용 판독 정책. 업무 확정은 백엔드의 책임이다."""
from datetime import datetime, timezone
from uuid import uuid4
from types import SimpleNamespace


class RampwayReview:
    def __init__(self):
        self.config = SimpleNamespace(target=.985, review_threshold=.8)

    def state(self, track):
        return track.setdefault('rampway_review', {
            'images': [], 'ordinary_calls': 0,
            'session_id': str(uuid4()), 'recognized_at': datetime.now(timezone.utc),
            'finalized': False, 'final_summary': None,
        })

    def is_finalized(self, track):
        return self.state(track).get('finalized', False)

    def ready(self, track):
        return not self.is_finalized(track) and len(self.state(track)['images']) >= 10

    def observe(self, track, result, frame_id, timestamp, quality, detection, method='original'):
        self.state(track)

    def keep_image(self, track, crop, quality, detection, frame_id, timestamp, result=None):
        if self.is_finalized(track) or not result or result.get('ocr_skipped') or result.get('ocr_confidence') is None:
            return
        state = self.state(track)
        candidate = {'frame': frame_id, 'frame_time': timestamp, 'crop': crop.copy(),
                     'plate_number': result.get('plate_number') or '',
                     'raw_text': result.get('raw_text') or '', 'valid': bool(result.get('valid')),
                     'ocr_confidence': float(result['ocr_confidence']),
                     'detection_confidence': detection.get('detection_confidence')}
        if any(x['frame'] == frame_id for x in state['images']):
            return
        state['images'].append(candidate)
        # 신뢰도가 같으면 먼저 촬영한 프레임을 대표 사진으로 남긴다.
        state['images'].sort(key=lambda x: (-x['ocr_confidence'], x['frame_time'], x['frame']))
        del state['images'][10:]

    def summary(self, track):
        state = self.state(track)
        if state.get('finalized'):
            return state['final_summary']
        images = state['images']
        if not images:
            return {'plate_number': '', 'ocr_confidence': None, 'confirmed': False,
                    'valid': False, 'reasons': [], 'review_required': False}
        best = images[0]
        # 확정 전에는 계속 OCR을 수행한다. 사용자가 정의한 최종 판정은 추적 종료 후.
        return {'plate_number': best['plate_number'], 'raw_text': best['raw_text'],
                'ocr_confidence': best['ocr_confidence'], 'valid': best['valid'],
                'confirmed': False, 'reasons': [], 'review_required': False}

    def _final(self, item, plate='', selected=None, reason=None):
        track = item['track']; state = self.state(track); images = state['images']
        best = selected or (images[0] if images else None)
        original = images[0] if images else None
        result = {'event_type': 'track_final', 'source': item['source'], 'track_id': item['track_id'],
                  'session_id': state['session_id'], 'recognized_at': state['recognized_at'],
                  'last_seen': track['seen'],
                  'duration_ms': max(0, round((item['timestamp'] - track.get('first_seen', item['timestamp'])) * 1000)),
                  'ordinary_ocr_calls': state['ordinary_calls'],
                  # 기존 DB 스키마 호환용. 새 결과는 항상 0과 NULL이다.
                  'retry_attempts': 0, 'retry_details': None,
                  'original_plate_number': original['plate_number'] if original else None,
                  'selected_crop': best['crop'] if best else None,
                  'detection_confidence': best['detection_confidence'] if best else None,
                  'status': 'confirmed' if plate and not reason else 'manual_review',
                  'analysis': {'plate_number': plate or (best['plate_number'] if best else ''),
                               'ocr_confidence': best['ocr_confidence'] if best else None,
                               'confirmed': bool(plate and not reason), 'reasons': [reason] if reason else [],
                               'review_required': bool(reason),
                               'candidates': [{k:v for k,v in x.items() if k != 'crop'} for x in images[:2]]}}
        state['final_summary'] = dict(result['analysis'], confirmed=False)
        state['finalized'] = True
        state['images'] = []
        return result

    def enqueue(self, track_id, track, source, timestamp, end_reason):
        state = self.state(track); images = state['images']
        if state.get('finalized'):
            return None
        item = {'track_id': track_id, 'track': track, 'source': str(source), 'timestamp': timestamp}
        if len(images) < 2:
            return self._final(item, reason='insufficient_frames')
        a, b = images[:2]
        if a['plate_number'] == b['plate_number']:
            if a['valid'] and b['valid']:
                # 표시용 반올림 전의 두 점수 모두 기준을 충족해야 한다.
                if a['ocr_confidence'] < self.config.target or b['ocr_confidence'] < self.config.target:
                    return self._final(item, reason='ocr_confidence_below_threshold')
                return self._final(item, plate=a['plate_number'], selected=a)
            return self._final(item, reason='invalid_plate_format')
        return self._final(item, reason='ordinary_disagreement')

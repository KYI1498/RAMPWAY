"""RampWay 영상용 판독 정책. 업무 확정은 백엔드의 책임이다."""
from datetime import datetime, timezone
import time
from uuid import uuid4
from plate_quality_review import analyze_candidates, RetryConfig


class RampwayReview:
    def __init__(self, max_pending=16):
        self.pending = []
        self.max_pending = max_pending
        self.config = RetryConfig()

    def state(self, track):
        return track.setdefault('rampway_review', {
            'images': [], 'ordinary_calls': 0, 'attempts': 0, 'errors': [],
            'session_id': str(uuid4()), 'recognized_at': datetime.now(timezone.utc),
        })

    def observe(self, track, result, frame_id, timestamp, quality, detection, method='original'):
        self.state(track)

    def keep_image(self, track, crop, quality, detection, frame_id, timestamp, result=None):
        if not result or result.get('ocr_skipped') or result.get('ocr_confidence') is None:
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
        state['images'].sort(key=lambda x: x['ocr_confidence'], reverse=True)
        del state['images'][10:]

    def summary(self, track):
        images = self.state(track)['images']
        if not images:
            return {'plate_number': '', 'ocr_confidence': None, 'confirmed': False,
                    'valid': False, 'reasons': [], 'review_required': False}
        best = images[0]
        # 확정 전에는 계속 OCR을 수행한다. 사용자가 정의한 최종 판정은 추적 종료 후.
        return {'plate_number': best['plate_number'], 'raw_text': best['raw_text'],
                'ocr_confidence': best['ocr_confidence'], 'valid': best['valid'],
                'confirmed': False, 'reasons': [], 'review_required': False}

    def _final(self, item, plate='', selected=None, reason=None, retry=None):
        track = item['track']; state = self.state(track); images = state['images']
        best = selected or (images[0] if images else None)
        original = images[0] if images else None
        result = {'event_type': 'track_final', 'source': item['source'], 'track_id': item['track_id'],
                  'session_id': state['session_id'], 'recognized_at': state['recognized_at'],
                  'duration_ms': max(0, round((time.monotonic()-track.get('first_seen', time.monotonic()))*1000)),
                  'ordinary_ocr_calls': state['ordinary_calls'], 'retry_attempts': state['attempts'],
                  'retry_errors': state['errors'], 'retry_details': retry,
                  'original_plate_number': original['plate_number'] if original else None,
                  'selected_crop': best['crop'] if best else None,
                  'detection_confidence': best['detection_confidence'] if best else None,
                  'status': 'confirmed' if plate and not reason else 'manual_review',
                  'analysis': {'plate_number': plate or (best['plate_number'] if best else ''),
                               'ocr_confidence': best['ocr_confidence'] if best else None,
                               'confirmed': bool(plate and not reason), 'reasons': [reason] if reason else [],
                               'candidates': [{k:v for k,v in x.items() if k != 'crop'} for x in images[:2]]}}
        state['images'] = []
        return result

    def enqueue(self, track_id, track, source, timestamp, end_reason):
        state = self.state(track); images = state['images']
        item = {'track_id': track_id, 'track': track, 'source': str(source)}
        if len(images) < 2:
            return self._final(item, reason='insufficient_frames')
        a, b = images[:2]
        if a['plate_number'] == b['plate_number']:
            if a['valid'] and b['valid']:
                return self._final(item, plate=a['plate_number'], selected=a)
            return self._final(item, reason='invalid_plate_format')
        if len(self.pending) >= self.max_pending:
            return self._final(item, reason='retry_queue_full')
        self.pending.append(item)
        return None

    def step(self, recognize_once):
        if not self.pending:
            return None
        item = self.pending.pop(0); state = self.state(item['track']); a, b = state['images'][:2]
        state['attempts'] = 1
        details = {'ordinary_results': [a['plate_number'], b['plate_number']]}
        try:
            value = analyze_candidates([recognize_once(a['crop'])])
            details.update(retry_result=value['plate_number'], retry_confidence=value['ocr_confidence'])
            for candidate in (a, b):
                if value['valid'] and candidate['valid'] and value['plate_number'] == candidate['plate_number']:
                    return self._final(item, plate=candidate['plate_number'], selected=candidate, retry=details)
            return self._final(item, reason='retry_disagreement', retry=details)
        except Exception as exc:
            state['errors'].append(type(exc).__name__)
            return self._final(item, reason='retry_error', retry=details)

    def expire_pending(self, timestamp):
        return []

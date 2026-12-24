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
        # 기준을 충족하지 못한 경우 번호판이 사라질 때까지 더 좋은 프레임을 기다린다.
        images = self.state(track)['images']
        return not self.is_finalized(track) and len(images) >= 10 and self._review_reason(images) is None

    def _review_reason(self, images):
        if len(images) < 2:
            return 'insufficient_frames'
        a, b = images[:2]
        if a['plate_number'] != b['plate_number']:
            return 'ordinary_disagreement'
        if not a['valid'] or not b['valid']:
            return 'invalid_plate_format'
        if a['ocr_confidence'] < self.config.target or b['ocr_confidence'] < self.config.target:
            return 'ocr_confidence_below_threshold'
        return None

    def reconnect_finalized(self, tracker, plates):
        """끊어진 추적에서 두 고신뢰 판독으로 기존 번호판의 신원을 확인한다.

        기존 추적은 탐지 시각으로 만료되며, 동시에 보이는 차량끼리는 연결하지 않는다.
        """
        visible_ids = {plate['track_id'] for plate in plates}
        for plate in plates:
            track_id = plate['track_id']
            track = tracker.tracks[track_id]
            state = self.state(track)
            if state['finalized'] or self._review_reason(state['images']) is not None:
                continue
            text = state['images'][0]['plate_number']
            # 같은 프레임에서 이미 관측 중인 번호판은 별개의 추적으로 둔다.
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
        reason = self._review_reason(images)
        if reason is not None:
            # 인식 중지나 서버 종료만으로는 번호판이 5초간 사라졌다고 판단할 수 없다.
            if end_reason == 'stream_end':
                return None
            return self._final(item, reason=reason)
        return self._final(item, plate=images[0]['plate_number'], selected=images[0])

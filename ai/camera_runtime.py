"""단일 카메라의 실시간 번호판 판독을 확인하는 로컬 웹 시험 서버."""
import argparse
import re
import sys
import threading
import time
from contextlib import asynccontextmanager
from pathlib import Path
from types import SimpleNamespace

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
GPU_INFERENCE_LOCK = threading.RLock()

import cv2
from fastapi import FastAPI, HTTPException
from fastapi.responses import FileResponse, StreamingResponse
from fastapi.staticfiles import StaticFiles


# 품질 측정값에서 화면에 필요한 안내와 측정 가능 여부를 정리합니다.
def display_quality(quality):
    """측정 불가와 경고 없음을 구분해 현재 프레임의 품질 안내를 전달한다."""
    if not isinstance(quality, dict):
        return {'available': False, 'issues': [], 'guidance': [], 'metrics': {},
                'occlusion': 'unknown', 'thresholds_validated': False}
    metrics=quality.get('metrics') or {}
    return {'available': True, 'issues': list(quality.get('issues') or []),
            'guidance': list(quality.get('guidance') or []),
            'metrics': {'width': metrics.get('width'), 'height': metrics.get('height'),
                        'mean_brightness': metrics.get('mean_brightness'),
                        'laplacian_variance': metrics.get('laplacian_variance'),
                        'tilt_degrees': metrics.get('tilt_degrees'),
                        'frame_boundary_clipped': metrics.get('frame_boundary_clipped')},
            'occlusion': 'unknown', 'thresholds_validated': bool(quality.get('thresholds_validated', False))}


# 웹 시험에서는 별도 DB 저장을 수행하지 않는 대체 저장소입니다.
class MemoryStore:
    # 웹 시험 중 저장 요청을 무시합니다.
    def put(self, *args, **kwargs):
        pass


# 판독에 사용한 프레임에 해당 프레임의 번호판 박스만 표시합니다.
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
                # 텍스트는 프레임 경계 안에 두며 OCR 점수와 별도로 표시합니다.
                label = f'YOLO {confidence * 100:.1f}%'
                text_y = y1 - 5 if y1 >= 18 else min(height - 1, y1 + 16)
                cv2.putText(annotated, label, (x1, text_y), cv2.FONT_HERSHEY_SIMPLEX,
                            .5, (0, 220, 60), 2, cv2.LINE_AA)
    return annotated


# 동일 추적의 실제 OCR 관측만 비교합니다. 최종 판정에는 관여하지 않습니다.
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
        # OCR 오류·흐림·가림을 구분할 수 없으므로 결과는 어디까지나 의심 신호입니다.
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


# 단일 카메라의 수신·판독 스레드와 화면에 보여 줄 결과를 관리합니다.
class Trial:
    # 카메라 주소와 모델 설정 및 공유 상태를 준비합니다.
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
        # 카메라별 최근 처리 번호판. 마지막 관측 후 5초가 지나야 새 통과로 처리한다.
        self.recent_plates = {}
        self.reentry_seconds = 5.0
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

    def _db_finished(self, session_id, result):
        with self.lock:
            if result.get('status') not in ('SUCCESS', 'MANUAL_REVIEW'):
                # 저장 실패는 처리 성공이 아니다. 이후 새 추적에서 다시 처리할 수 있다.
                self.recent_plates = {plate: entry for plate, entry in self.recent_plates.items()
                                      if entry['session_id'] != session_id}
            for item in self.results:
                if item.get('session_id') == session_id:
                    item['database'] = result
                    item['status'] = ('matched_candidate' if result.get('status') == 'SUCCESS' else
                                      'manual_review' if result.get('status') == 'MANUAL_REVIEW' else 'db_error')
                    break

    def _observe_recent_plate(self, plate, seen):
        if not plate:
            return
        with self.lock:
            entry = self.recent_plates.get(plate)
            if entry and seen - entry['last_seen'] < self.reentry_seconds:
                entry['last_seen'] = max(entry['last_seen'], seen)

    @staticmethod
    def _corroborated_plate(plate, candidates):
        # 서로 다른 판독을 같은 차량으로 단정하면 수동 검토를 놓칠 수 있다.
        return bool(plate and len(candidates) >= 2 and all(
            c.get('valid') and c.get('plate_number') == plate for c in candidates[:2]))

    def _reserve_plate(self, plate, seen, session_id):
        if not plate or seen is None or self.db_worker is None:
            return True
        with self.lock:
            # 현재 카메라에서 마지막으로 보인 시점 기준이다. 별도 카메라는 Trial이 다르다.
            self.recent_plates = {p: e for p, e in self.recent_plates.items()
                                  if seen - e['last_seen'] < self.reentry_seconds}
            entry = self.recent_plates.get(plate)
            if entry and seen - entry['last_seen'] < self.reentry_seconds:
                entry['last_seen'] = max(entry['last_seen'], seen)
                return False
            self.recent_plates[plate] = {'last_seen': seen, 'session_id': session_id}
            return True

    # 라즈베리파이의 영상 수신 스레드를 시작합니다.
    def open_camera(self):
        sys.path.insert(0, str(self.project))
        from camera_gpu_test import LatestCapture
        self.capture = LatestCapture(self.source, replay_file=Path(self.source).is_file())
        self.capture.start()

    # 카메라 연결과 OCR 작업 상태를 화면에 전달합니다.
    def status(self):
        with self.lock:
            cap = self.capture
            return {'camera_ready': bool(cap and cap.sequence and not cap.finished and not cap.error),
                    'camera_error': (cap.error or ('카메라 연결이 종료됐습니다.' if cap.finished else None)) if cap else '카메라가 시작되지 않았습니다.',
                    'recognition': self.state, 'error': self.error, 'processed_frames': self.frames,
                    'quality_monitor': self.quality_monitor}

    # 현재 판독과 최근 최종 결과의 사본을 반환합니다.
    def snapshot(self):
        with self.lock:
            # 추적 중 OCR과 DB 저장 대기 결과는 프론트의 판독 이력으로 보내지 않는다.
            finished = [item for item in self.results if item['database']['status'] != 'PENDING']
            return {'current': [], 'results': list(reversed(finished))}

    def overlay(self):
        """좌표와 원본 프레임 수신 후 경과 시간을 함께 반환한다."""
        with self.lock:
            age = None if self.overlay_received_at is None else max(0, (time.monotonic() - self.overlay_received_at) * 1000)
            active = self.state == '판독 중' and not self.stop_event.is_set()
            return {'frameSize': self.overlay_size, 'ageMs': age,
                    'plates': [{'trackId': p['track_id'], 'bbox': p['bbox'],
                                'confidence': p['detection_confidence']} for p in self.current]
                    if active and self.overlay_size is not None else []}

    # 현재 탐지 프레임의 번호판만 반환하며 디스크에는 저장하지 않습니다.
    def current_crop(self, track_id):
        with self.lock:
            crop = self.current_crops.get(track_id)
            return None if crop is None else crop.copy()

    def recent_crop(self, session_id):
        with self.lock:
            return self.recent_crops.get(session_id)

    # 중복 시작을 막고 판독 스레드를 시작합니다.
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
            self.frames = 0
            self.annotated_frame = None
            self.annotated_sequence = 0
            self.annotated_received_at = None
            self.state = '모델 준비 중'
            self.worker = threading.Thread(target=self._run, name='ocr-worker', daemon=True)
            self.worker.start()

    # 현재 OCR 작업 종료를 요청합니다. 영상 수신은 유지합니다.
    def stop(self):
        with self.lock:
            if self.worker and self.worker.is_alive():
                self.state = '종료 중'
                self.stop_event.set()
            else:
                self.state = '중지'
            self.annotation_ready.notify_all()

    # 저신뢰 제외 항목은 건너뛰고 일반 판독과 사유를 화면 이력에 추가합니다.
    def _append_final(self, final):
        if not final:
            return
        a = final['analysis']
        plate = a.get('plate_number') or ''
        dedup_plate = plate if final['status'] == 'confirmed' or self._corroborated_plate(
            plate, a.get('candidates') or []) else ''
        if not self._reserve_plate(dedup_plate, final.get('last_seen'), final['session_id']):
            return
        item = {'track_id': final['track_id'], 'plate': a.get('plate_number') or '',
                'confidence': a.get('ocr_confidence'), 'status': 'candidate' if final['status'] == 'confirmed' else 'manual_review',
                'reasons': a.get('reasons', []),
                'original': {'plate': final.get('original_plate_number')},
                'session_id': final['session_id'], 'database': {'status': 'PENDING' if self.db_worker else 'NOT_CONFIGURED'},
                'at': time.strftime('%H:%M:%S')}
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

    # 최신 카메라 프레임을 탐지하고 OCR·품질 측정을 순차 실행합니다.
    def _run(self):
        # 품질 안내는 실시간 OCR을 차단하지 않습니다. 결과는 시험 서버 메모리에 보관합니다.
        tracker = review = None
        try:
            sys.path.insert(0, str(self.project / 'plate_quality_review'))
            from run_quality_review import TrOCRReader, handle_frame
            from plate_quality_review import FrameTracker, QualityConfig
            from rampway_review import RampwayReview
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
            tracker = FrameTracker(max_age=1.0, ocr_interval=.5)
            occlusion = OcclusionMonitor()
            quality_ocr_times = {}
            review = RampwayReview()
            options = SimpleNamespace(imgsz=self.imgsz, conf=self.conf, yolo_device=self.device,
                                      quality_config=QualityConfig(), no_quality_gate=False,
                                      target_threshold=.985, review_threshold=.8, calibration=None)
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
                # 실시간 추적의 1초 유예는 노트북에서 프레임을 받은 단조시계 기준이다.
                with GPU_INFERENCE_LOCK:
                    event = handle_frame(frame, self.source, previous, received_at, self.detector,
                                         self.reader, tracker, MemoryStore(), options, 'web-trial', review)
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
                        # 최대 10장의 후보가 모이면 화면에 계속 있어도 한 번만 최종 판정한다.
                        self._append_final(review.enqueue(tid, track, self.source, received_at, 'buffer_full'))
                    if track is not None:
                        state = review.state(track)
                        candidates = (state.get('final_summary') or {}).get('candidates', []) if state.get('finalized') else state['images']
                        if self._corroborated_plate(a.get('plate_number') or '', candidates):
                            self._observe_recent_plate(a['plate_number'], received_at)
                    # 탐지 박스와 같은 프레임에서 번호판 영역을 복사합니다.
                    x1, y1, x2, y2 = map(int, plate['bbox'])
                    h, w = frame.shape[:2]
                    x1, x2 = max(0, min(w, x1)), max(0, min(w, x2))
                    y1, y2 = max(0, min(h, y1)), max(0, min(h, y2))
                    box = [x1, y1, x2, y2]
                    if x2 > x1 and y2 > y1:
                        current_crops[tid] = frame[y1:y2, x1:x2].copy()
                    attempt = plate['latest_attempt'] if plate['ocr_attempted'] else None
                    # 확정 후 일반 OCR이 중단되므로 품질 확인만을 위해 초당 최대 한 번 판독합니다.
                    # 이 결과는 확정된 번호판이나 최종 결과를 변경하지 않습니다.
                    if (self.quality_monitor and attempt is None and a.get('confirmed') and not quality_ocr_used and
                            received_at - quality_ocr_times.get(tid, float('-inf')) >= 1.0):
                        x1, y1, x2, y2 = plate['bbox']
                        px, py = round((x2-x1)*.03), round((y2-y1)*.03)
                        h, w = frame.shape[:2]
                        crop = frame[max(0,y1-py):min(h,y2+py), max(0,x1-px):min(w,x2+px)]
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
                    active.append({'track_id': plate['track_id'], 'plate': a.get('plate_number') or '',
                                   'bbox': box,
                                   'crop_available': tid in current_crops, 'crop_version': previous,
                                   'detection_confidence': plate.get('detection_confidence'),
                                   'confidence': a.get('ocr_confidence'), 'confirmed': a.get('confirmed', False),
                                   'quality': quality})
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

    # 인식 중에는 새 추론 결과를 즉시 보낸다. 박스는 항상 해당 프레임에 그려져 있다.
    def stream(self):
        capture = self.capture
        previous = 0
        displayed_annotation = 0
        sent = 0
        last_log = time.monotonic()
        while capture is not None and self.capture is capture:
            # 새 카메라 프레임을 기다리는 대신 추론 완료 알림을 기다린다.
            with self.annotation_ready:
                recognizing = self.state == '판독 중'
                if recognizing:
                    self.annotation_ready.wait_for(
                        lambda: self.state != '판독 중' or
                        (self.annotated_frame is not None and self.annotated_sequence != displayed_annotation) or
                        self.capture is not capture or capture.finished,
                        timeout=1.0)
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
                # 이 시간에는 카메라 촬영·무선 전송 및 브라우저 화면 표시가 포함되지 않는다.
                print(f'[STREAM] {sent / (now - last_log):.1f}fps | 크기 {len(payload) / 1024:.1f}KB | '
                      f'AI 수신 후 {age_ms:.0f}ms | 모드 {"인식(박스)" if recognizing else "원본"}', flush=True)
                sent = 0
                last_log = now

    # 서버 종료 시 판독과 카메라 수신 스레드를 정리합니다.
    def close(self):
        self.stop()
        if self.worker:
            self.worker.join(timeout=10)
        if self.capture:
            self.capture.close()


# 카메라·판독 API와 Vue 화면을 제공하는 FastAPI 앱을 구성합니다.
def make_app(trial):
    # 웹 서버 시작과 종료 시 카메라 자원을 준비하고 정리합니다.
    @asynccontextmanager
    async def lifespan(app):
        trial.open_camera()
        try:
            yield
        finally:
            trial.close()

    app = FastAPI(lifespan=lifespan)
    app.mount('/static', StaticFiles(directory=ROOT / 'static'), name='static')

    # 시험용 Vue 화면을 반환합니다.
    @app.get('/')
    def index():
        return FileResponse(ROOT / 'static' / 'index.html')

    # 카메라 연결과 판독 상태를 반환합니다.
    @app.get('/api/cameras/1/status')
    def status():
        return trial.status()

    # 번호판 인식 시작을 요청합니다.
    @app.post('/api/cameras/1/recognition/start')
    def start():
        trial.start()
        return trial.status()

    # 번호판 인식 중지를 요청합니다.
    @app.post('/api/cameras/1/recognition/stop')
    def stop():
        trial.stop()
        return trial.status()

    # 웹 화면에 실시간 영상 스트림을 제공합니다.
    @app.get('/api/cameras/1/stream')
    def stream():
        return StreamingResponse(trial.stream(), media_type='multipart/x-mixed-replace; boundary=frame',
                                 headers={'Cache-Control':'no-store, no-cache', 'X-Accel-Buffering':'no'})

    # 현재 판독과 추적 종료 결과를 반환합니다.
    @app.get('/api/results')
    def results():
        return trial.snapshot()

    return app


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', default='http://192.168.10.6:8000/video')
    parser.add_argument('--project', type=Path, default=ROOT)
    parser.add_argument('--yolo', type=Path, default=ROOT / 'models' / 'test2.pt')
    parser.add_argument('--ocr', type=Path, default=ROOT / 'models' / 'bestV2.pt')
    parser.add_argument('--device', default='cuda:0')
    parser.add_argument('--imgsz', type=int, default=960)
    parser.add_argument('--conf', type=float, default=.25)
    parser.add_argument('--port', type=int, default=8001)
    parser.add_argument('--quality-monitor', action='store_true', help='시험용 가림 의심 안내와 추가 OCR을 켭니다.')
    args = parser.parse_args()
    import uvicorn
    trial = Trial(args.source, args.project, args.yolo, args.ocr, args.device, args.imgsz, args.conf, args.quality_monitor)
    uvicorn.run(make_app(trial), host='127.0.0.1', port=args.port, log_level='warning')

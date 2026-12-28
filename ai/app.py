"""RampWay 카메라·번호판 인식 연동 시험 API. 단일 카메라, 로컬 실행용."""
import argparse
import hmac
import json
import importlib.util
import os
import sys
import threading
from contextlib import asynccontextmanager
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parent


def load_database_env():
    """프로세스 설정을 우선하고 로컬 카메라·DB·크롭 인증 설정을 읽는다."""
    env_file = ROOT / '.env'
    if not env_file.is_file():
        return
    for line in env_file.read_text(encoding='utf-8-sig').splitlines():
        key, separator, value = line.partition('=')
        if separator and key.strip() in ('RAMPWAY_DATABASE_URL', 'AI_INTERNAL_KEY', 'RAMPWAY_CAMERA_SOURCE'):
            os.environ.setdefault(key.strip(), value.strip().strip('"\''))


load_database_env()
sys.path.insert(0, str(ROOT))
LOCAL_DEPS = ROOT / '_runtime_deps'
if LOCAL_DEPS.is_dir():
    sys.path.insert(0, str(LOCAL_DEPS))

from fastapi import Body, FastAPI, HTTPException, Request, Header
from starlette.concurrency import run_in_threadpool
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import Response, StreamingResponse

TRIAL_FILE = ROOT / 'camera_runtime.py'
spec = importlib.util.spec_from_file_location('rampway_camera_trial', TRIAL_FILE)
trial_module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(trial_module)


class CameraService:
    """카메라 수신과 기존 판독 작업을 제어한다. 장비 전원은 제어하지 않는다."""
    def __init__(self, trial, camera_id='1'):
        self.trial = trial
        self.camera_id = str(camera_id)
        self.control_lock = threading.Lock()

    def check_id(self, camera_id):
        if camera_id != self.camera_id:
            raise HTTPException(404, '등록되지 않은 카메라입니다.')

    def status(self):
        status = self.trial.status()
        source = getattr(self.trial, 'source', '')
        parsed = urlsplit(source) if isinstance(source, str) else None
        # 로컬 파일 경로나 인증 정보가 포함된 주소는 브라우저에 노출하지 않는다.
        direct_url = source if parsed and parsed.scheme in ('http', 'https') and parsed.hostname and not (
            parsed.username or parsed.password or parsed.query or parsed.fragment) else None
        worker = getattr(self.trial, 'db_worker', None)
        voyage_context = None
        if worker is not None and hasattr(worker.database, 'get_context'):
            ctx = worker.database.get_context()
            voyage_context = {k: ctx.get(k) for k in ('port_id', 'voyage_id', 'voyage_stop_id')}
        return {'cameraId': self.camera_id, 'camera': status, 'cameraSourceUrl': direct_url,
                'voyageContext': voyage_context,
                'models': {
                    'detectorLoaded': self.trial.detector is not None,
                    'ocrLoaded': self.trial.reader is not None,
                }}

    def set_voyage_context(self, payload):
        worker = getattr(self.trial, 'db_worker', None)
        if worker is None:
            raise HTTPException(503, 'DB가 설정되지 않았습니다.')
        def pick(snake, camel):
            return payload.get(snake) if snake in payload else payload.get(camel)
        try:
            worker.database.set_context(
                pick('port_id', 'portId'),
                pick('voyage_id', 'voyageId'),
                pick('voyage_stop_id', 'voyageStopId'),
            )
        except ValueError as exc:
            raise HTTPException(400, str(exc)) from exc

    def on(self):
        with self.control_lock:
            capture = self.trial.capture
            if capture and not capture.finished:
                return self.status()
            if capture and capture.thread.is_alive():
                raise HTTPException(409, '이전 카메라 연결이 종료 중입니다.')
            self.trial.open_camera()
            return self.status()

    def off(self):
        with self.control_lock:
            self.trial.stop()
            worker = self.trial.worker
            if worker and worker.is_alive():
                worker.join(timeout=10)
                if worker.is_alive():
                    raise HTTPException(409, '판독 작업이 종료 중입니다. 잠시 뒤 다시 시도하세요.')
            capture = self.trial.capture
            if capture:
                capture.close()
                if capture.thread.is_alive():
                    raise HTTPException(409, '카메라 연결이 종료 중입니다. 잠시 뒤 다시 시도하세요.')
                self.trial.capture = None
            return self.status()

    def recognize_image(self, image):
        """단건 추론과 영상 추론이 같은 GPU 모델에 동시에 접근하지 않게 한다."""
        with self.control_lock, trial_module.GPU_INFERENCE_LOCK:
            if self.trial.worker and self.trial.worker.is_alive():
                raise HTTPException(409, '영상 판독이 실행 중입니다. 단건 시험 전에 인식을 중지하세요.')
            import torch
            TrOCRReader = trial_module.TrOCRReader
            detections_for = trial_module.detections_for
            analyze_candidates = trial_module.analyze_candidates
            if self.trial.device.startswith('cuda') and not torch.cuda.is_available():
                raise HTTPException(503, 'CUDA를 사용할 수 없습니다.')
            try:
                if self.trial.detector is None:
                    from ultralytics import YOLO
                    self.trial.detector = YOLO(str(self.trial.yolo))
                if self.trial.reader is None:
                    self.trial.reader = TrOCRReader(self.trial.ocr, self.trial.device)
                detections = detections_for(self.trial.detector, image, self.trial.imgsz,
                                             self.trial.conf, self.trial.device)
                height, width = image.shape[:2]
                items = []
                for det in detections:
                    x1, y1, x2, y2 = det['bbox']
                    px, py = round((x2-x1)*.03), round((y2-y1)*.03)
                    crop = image[max(0,y1-py):min(height,y2+py), max(0,x1-px):min(width,x2+px)]
                    result = analyze_candidates([self.trial.reader.recognize(crop)])
                    items.append({'plate': result['plate_number'], 'valid': result['valid'],
                                  'ocrConfidence': result['ocr_confidence'],
                                  'detectionConfidence': det['detection_confidence'], 'bbox': det['bbox']})
                return {'plates': items}
            except HTTPException:
                raise
            except Exception as exc:
                raise HTTPException(503, f'모델 로딩 또는 추론 실패: {type(exc).__name__}: {exc}') from exc


def create_app(service, allowed_origins, *, exclusive_camera=False):
    services = service if isinstance(service, dict) else {service.camera_id: service}
    def get_service(camera_id):
        selected = services.get(str(camera_id))
        if selected is None:
            raise HTTPException(404, '등록되지 않은 카메라입니다.')
        return selected
    default_service = next(iter(services.values()))
    active_service = default_service
    switch_lock = threading.RLock()

    def activate(selected):
        """카메라 하나를 여러 업무 ID로 사용하며, 한 번에 한 ID만 수신한다."""
        nonlocal active_service
        if exclusive_camera and active_service is not selected:
            # 이전 OCR의 마지막 DB 작업까지 기존 Trial/DB Worker에 넘긴 뒤 전환한다.
            active_service.off()
            # GPU 모델은 다시 로딩하지 않고 기존 인스턴스를 재사용한다.
            if active_service.trial.detector is not None:
                selected.trial.detector = active_service.trial.detector
            if active_service.trial.reader is not None:
                selected.trial.reader = active_service.trial.reader
            active_service = selected
        return selected.on()

    def recognize_selected(image):
        with switch_lock:
            return (active_service if exclusive_camera else default_service).recognize_image(image)
    @asynccontextmanager
    async def lifespan(app):
        try:
            yield
        finally:
            for selected in services.values():
                selected.off()

    app = FastAPI(title='RampWay AI 연동 시험', version='0.1.0', lifespan=lifespan)
    from tts_service import router as tts_router
    app.include_router(tts_router)
    app.add_middleware(CORSMiddleware, allow_origins=allowed_origins,
                       allow_methods=['GET', 'POST'], allow_headers=['Content-Type'])

    def require_crop_access(authorization):
        key = os.environ.get('AI_INTERNAL_KEY', '')
        if not key:
            raise HTTPException(503, 'Crop access is not configured')
        expected = 'Bearer ' + key
        if not authorization or not hmac.compare_digest(authorization.encode(), expected.encode()):
            raise HTTPException(401, 'Authentication required', headers={'WWW-Authenticate': 'Bearer'})

    @app.get('/api/ai/health')
    def health():
        return {'status': 'ok', 'scope': 'integration-test'}

    @app.get('/api/ai/models/status')
    def model_status():
        return (active_service if exclusive_camera else default_service).status()['models']

    async def read_image(request: Request):
        if request.headers.get('content-type', '').split(';')[0].strip().lower() not in ('image/jpeg', 'image/png'):
            raise HTTPException(415, '이미지 본문은 image/jpeg 또는 image/png 형식이어야 합니다.')
        payload = bytearray()
        async for part in request.stream():
            payload.extend(part)
            if len(payload) > 10 * 1024 * 1024:
                raise HTTPException(413, '이미지는 최대 10MB까지 지원합니다.')
        import cv2
        import numpy as np
        image = cv2.imdecode(np.frombuffer(payload, dtype=np.uint8), cv2.IMREAD_COLOR)
        if image is None:
            raise HTTPException(400, '이미지를 읽을 수 없습니다.')
        if image.shape[0] * image.shape[1] > 20_000_000:
            raise HTTPException(413, '이미지 크기가 너무 큽니다.')
        return image

    @app.post('/api/ai/plates/recognize')
    async def recognize(request: Request):
        image = await read_image(request)
        return await run_in_threadpool(recognize_selected, image)

    @app.post('/api/cameras/{camera_id}/on')
    def camera_on(camera_id: str):
        service = get_service(camera_id)
        service.check_id(camera_id)
        with switch_lock:
            return activate(service)

    @app.post('/api/cameras/{camera_id}/off')
    def camera_off(camera_id: str):
        service = get_service(camera_id)
        service.check_id(camera_id)
        with switch_lock:
            return service.off()

    @app.post('/api/cameras/{camera_id}/context')
    def update_camera_context(camera_id: str, payload: dict = Body(...)):
        service = get_service(camera_id)
        service.check_id(camera_id)
        with switch_lock, service.control_lock:
            service.set_voyage_context(payload)
            return service.status()

    @app.post('/api/cameras/{camera_id}/recognition/start')
    def recognition_start(camera_id: str, payload: dict | None = Body(default=None)):
        service = get_service(camera_id)
        service.check_id(camera_id)
        with switch_lock:
            if payload:
                with service.control_lock:
                    service.set_voyage_context(payload)
            worker = getattr(service.trial, 'db_worker', None)
            if worker is not None and hasattr(worker.database, 'has_context') and not worker.database.has_context():
                raise HTTPException(400, '운항 정보가 설정되지 않았습니다. port_id, voyage_id, voyage_stop_id를 전달하세요.')
            if exclusive_camera:
                activate(service)
            with service.control_lock:
                service.trial.start()
                return service.status()

    @app.post('/api/cameras/{camera_id}/recognition/stop')
    def recognition_stop(camera_id: str):
        service = get_service(camera_id)
        service.check_id(camera_id)
        with switch_lock, service.control_lock:
            service.trial.stop()
            return service.status()

    @app.get('/api/cameras/{camera_id}/status')
    def camera_status(camera_id: str):
        service = get_service(camera_id)
        service.check_id(camera_id)
        return service.status()

    @app.get('/api/cameras/{camera_id}/results')
    def camera_results(camera_id: str):
        service = get_service(camera_id)
        service.check_id(camera_id)
        return {**service.trial.snapshot(), 'cameraId': service.camera_id}

    @app.get('/api/cameras/{camera_id}/overlay')
    def camera_overlay(camera_id: str):
        service = get_service(camera_id)
        service.check_id(camera_id)
        return {'cameraId': camera_id, **service.trial.overlay()}

    @app.get('/api/cameras/{camera_id}/tracks/{track_id}/crop')
    def camera_plate_crop(camera_id: str, track_id: int, authorization: str | None = Header(default=None)):
        require_crop_access(authorization)
        service = get_service(camera_id)
        # 현재 탐지 영역만 JPEG로 전송하고 서버에 파일로 저장하지 않습니다.
        service.check_id(camera_id)
        crop = service.trial.current_crop(track_id)
        if crop is None:
            raise HTTPException(404, '현재 표시할 번호판 이미지가 없습니다.')
        import cv2
        ok, encoded = cv2.imencode('.jpg', crop, [cv2.IMWRITE_JPEG_QUALITY, 85])
        if not ok:
            raise HTTPException(500, '번호판 이미지를 만들지 못했습니다.')
        return Response(encoded.tobytes(), media_type='image/jpeg', headers={'Cache-Control': 'no-store'})

    @app.get('/api/cameras/{camera_id}/stream')
    def camera_stream(camera_id: str):
        service = get_service(camera_id)
        service.check_id(camera_id)
        capture = service.trial.capture
        if not capture or capture.finished:
            raise HTTPException(503, '카메라가 준비되지 않았습니다.')
        return StreamingResponse(service.trial.stream(),
                                 media_type='multipart/x-mixed-replace; boundary=frame',
                                 headers={'Cache-Control': 'no-store', 'X-Accel-Buffering': 'no'})

    @app.get('/api/cameras/{camera_id}/results/{session_id}/crop')
    def saved_plate_crop(camera_id: str, session_id: str, authorization: str | None = Header(default=None)):
        require_crop_access(authorization)
        service = get_service(camera_id)
        recent = service.trial.recent_crop(session_id)
        if recent is not None:
            return Response(recent, media_type='image/jpeg', headers={'Cache-Control':'no-store'})
        worker = service.trial.db_worker
        if worker is None:
            raise HTTPException(503, 'DB가 설정되지 않았습니다.')
        try:
            crop = worker.database.read_crop(session_id)
        except Exception as exc:
            raise HTTPException(503, 'DB 이미지를 불러오지 못했습니다.') from exc
        if crop is None:
            raise HTTPException(404, '저장된 번호판 이미지가 없습니다.')
        return Response(crop[0], media_type=crop[1] or 'image/jpeg', headers={'Cache-Control':'no-store'})

    return app


def camera_entries(config, source, default_id):
    """세 논리 카메라의 업무 유형을 고정하고 단일 설정도 호환한다."""
    from rampway_db import CAMERA_TYPES
    if default_id not in CAMERA_TYPES:
        raise ValueError('카메라 ID는 0, 1, 2만 지원합니다.')
    if config is None:
        entries = [{'camera_id': camera_id, 'recognition_type': kind, 'source': source}
                   for camera_id, kind in CAMERA_TYPES.items()]
    else:
        entries = config['cameras']
        ids = [str(entry['camera_id']) for entry in entries]
        if len(set(ids)) != len(ids) or not set(ids) <= set(CAMERA_TYPES):
            raise ValueError('카메라 ID는 0, 1, 2 중 중복 없이 설정하세요.')
        for entry, camera_id in zip(entries, ids):
            if entry.get('recognition_type') != CAMERA_TYPES[camera_id]:
                raise ValueError(f'카메라 {camera_id}의 인식 유형이 잘못되었습니다.')
        if len(entries) == 1:
            # 기존 단일 카메라 설정의 영상과 운항 정보를 세 업무에서 공유한다.
            entries = [dict(entries[0], camera_id=camera_id, recognition_type=kind)
                       for camera_id, kind in CAMERA_TYPES.items()]
        elif set(ids) != set(CAMERA_TYPES):
            raise ValueError('카메라 설정은 한 대의 공통 설정 또는 0, 1, 2 전체 설정이어야 합니다.')
    return sorted(entries, key=lambda entry: str(entry['camera_id']) != default_id)


def resolve_device(requested):
    """auto일 때 CUDA가 가능하면 GPU(cuda:0)를 우선 사용하고, 없으면 CPU로 자동 전환한다."""
    if requested != 'auto':
        return requested
    try:
        import torch
        return 'cuda:0' if torch.cuda.is_available() else 'cpu'
    except Exception:
        return 'cpu'


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--source', default=os.environ.get('RAMPWAY_CAMERA_SOURCE', 'http://192.168.10.251:8000/video'))
    p.add_argument('--project', type=Path, default=ROOT)
    # 번호판 탐지 모델
    p.add_argument('--yolo', type=Path, default=ROOT / 'models' / 'Rwdetect.pt')
    # 일반 OCR 모델
    p.add_argument('--ocr', type=Path, default=ROOT / 'models' / 'RwOCR.pt')
    p.add_argument('--device', default='auto', help='추론 디바이스 (auto, cuda:0, cpu)')
    p.add_argument('--imgsz', type=int, default=960)
    p.add_argument('--conf', type=float, default=.5)
    p.add_argument('--camera-id', default='1')
    p.add_argument('--camera-config', type=Path, help='카메라별 입력 주소 및 DB 운항 정보 JSON')
    p.add_argument('--host', default='127.0.0.1')
    p.add_argument('--port', type=int, default=8001)
    p.add_argument('--frontend-origin', action='append', default=None,
                   help='허용할 프론트 출처. 여러 번 지정 가능')
    args = p.parse_args()
    if not 0 <= args.conf <= 1 or args.imgsz < 1:
        p.error('탐지 신뢰도는 0~1, 이미지 크기는 양수여야 합니다.')
    for label, path in [('탐지', args.yolo), ('OCR', args.ocr)]:
        if not path.exists():
            p.error(f'{label} 모델을 찾을 수 없습니다: {path}')
    origins = args.frontend_origin or ['http://127.0.0.1:5174', 'http://localhost:5174']
    args.device = resolve_device(args.device)
    print(f'[AI] 추론 디바이스: {args.device}', flush=True)
    from rampway_db import PlateDatabase
    try:
        config = json.loads(args.camera_config.read_text(encoding='utf-8-sig')) if args.camera_config else None
        entries = camera_entries(config, args.source, args.camera_id)
        services = {}
        for entry in entries:
            camera_id = str(entry['camera_id'])
            entry_source = entry.get('source') or args.source
            if not isinstance(entry_source, str) or not entry_source.strip():
                p.error(f'카메라 {camera_id}의 source가 필요합니다.')
            db_entry = {**entry, 'source': entry_source}
            # 카메라 설정 파일을 생략해도 환경에 설정된 DB를 사용한다.
            dsn = os.environ.get('RAMPWAY_DATABASE_URL', '')
            database = PlateDatabase(dsn, db_entry) if dsn else None
            trial = trial_module.Trial(entry_source, args.project, args.yolo, args.ocr,
                                       args.device, args.imgsz, args.conf, database=database)
            services[camera_id] = CameraService(trial, camera_id)
    except (OSError, ValueError, KeyError, TypeError) as exc:
        p.error(str(exc))
    import uvicorn
    # 실시간 영상 연결이 열려 있어도 종료 시 무한정 기다리지 않습니다.
    uvicorn.run(create_app(services, origins, exclusive_camera=True),
                host=args.host, port=args.port, log_level='info', timeout_graceful_shutdown=3)


if __name__ == '__main__':
    main()

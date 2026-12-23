"""라즈베리파이 USB 웹캠용 저지연 MJPEG 서버 (/video, /health 유지).

웹캠이 MJPG를 지원하면 디코딩/재인코딩 없이 원본 JPEG를 패스스루해
화질 저하와 CPU 부하, 지연을 최소화한다.
"""
import asyncio
import os
import threading
import time
from contextlib import asynccontextmanager

import cv2
from fastapi import FastAPI, HTTPException, Request
from fastapi.responses import HTMLResponse, StreamingResponse
from gpiozero import LED

LED_GREEN_PIN = int(os.environ.get('LED_GREEN_PIN', '27'))  # 물리 13번 — 초록
LED_DURATION_SEC = float(os.environ.get('LED_DURATION_SEC', '5'))


class EntryLedController:
    """초록 LED(GPIO 27)를 5초간 켜고, 중간에 다시 호출되면 5초를 리셋한다."""

    def __init__(self, pin=LED_GREEN_PIN, duration=LED_DURATION_SEC):
        self.duration = duration
        self.lock = threading.Lock()
        self.timer = None
        self.led = LED(pin)
        self.led.off()

    def trigger(self):
        with self.lock:
            # 기존 5초 타이머가 있으면 취소하고 새로 5초 시작
            if self.timer is not None:
                self.timer.cancel()
            self.led.on()
            self.timer = threading.Timer(self.duration, self._turn_off)
            self.timer.daemon = True
            self.timer.start()

    def _turn_off(self):
        with self.lock:
            self.led.off()
            self.timer = None

    def close(self):
        with self.lock:
            if self.timer is not None:
                self.timer.cancel()
                self.timer = None
            self.led.off()
            self.led.close()


DEVICE = os.environ.get('WEBCAM_DEVICE', '/dev/video0')
WIDTH = int(os.environ.get('CAMERA_WIDTH', '1280'))
HEIGHT = int(os.environ.get('CAMERA_HEIGHT', '720'))
FPS = float(os.environ.get('CAMERA_FPS', '30'))
# 패스스루가 불가능할 때(YUYV 폴백)만 사용하는 JPEG 품질 (번호판 가독성을 위해 88 권장)
JPEG_QUALITY = int(os.environ.get('CAMERA_JPEG_QUALITY', '80'))
# 환경변수 CAMERA_PASSTHROUGH=0 으로 강제 비활성화 가능
ENABLE_PASSTHROUGH = os.environ.get('CAMERA_PASSTHROUGH', '1') != '0'

if not DEVICE or WIDTH <= 0 or HEIGHT <= 0 or not 0 < FPS <= 60 or not 1 <= JPEG_QUALITY <= 100:
    raise ValueError('웹캠 장치, 해상도, FPS 또는 JPEG 품질 설정을 확인하세요.')


def _fourcc_to_str(value: float) -> str:
    v = int(value)
    return ''.join(chr((v >> (8 * i)) & 0xFF) for i in range(4)).strip('\x00')


def _extract_raw_jpeg(frame):
    """CONVERT_RGB=0 환경에서 원본 MJPEG 바이트 배열이면 bytes로 반환, 아니면 None."""
    if frame is None:
        return None
    if frame.ndim == 1 or (frame.ndim == 2 and (frame.shape[0] == 1 or frame.shape[1] == 1)):
        data = frame.tobytes()
        if len(data) > 4 and data[0] == 0xFF and data[1] == 0xD8:
            return data
    return None


class LatestWebcam:
    """웹캠을 한 번만 열어 여러 접속자에게 최신 JPEG 한 장을 공유한다."""

    def __init__(self, device=DEVICE, width=WIDTH, height=HEIGHT, fps=FPS, quality=JPEG_QUALITY):
        self.device, self.width, self.height = device, width, height
        self.fps, self.quality = fps, quality
        self.condition = threading.Condition()
        self.stop_event = threading.Event()
        self.capture = None
        self.thread = None

        self.jpeg = None
        self.sequence = 0
        self.encoded_ms = 0
        self.last_frame_monotonic = 0.0

        self.actual_width = self.actual_height = None
        self.reported_camera_fps = None
        self.actual_fourcc = None
        self.passthrough = False
        self.measured_fps = 0.0
        self.error = None

    def _open(self):
        device = int(self.device) if self.device.isdigit() else self.device
        cap = cv2.VideoCapture(device, cv2.CAP_V4L2)
        if not cap.isOpened():
            cap.release()
            raise RuntimeError(f'웹캠 {self.device}을 열 수 없습니다. 장치 번호와 권한을 확인하세요.')

        # V4L2는 FOURCC -> 해상도 -> FPS -> 버퍼 순서가 가장 안정적으로 먹힌다.
        cap.set(cv2.CAP_PROP_FOURCC, cv2.VideoWriter_fourcc(*'MJPG'))
        cap.set(cv2.CAP_PROP_FRAME_WIDTH, self.width)
        cap.set(cv2.CAP_PROP_FRAME_HEIGHT, self.height)
        cap.set(cv2.CAP_PROP_FPS, self.fps)
        cap.set(cv2.CAP_PROP_BUFFERSIZE, 1)

        fourcc = _fourcc_to_str(cap.get(cv2.CAP_PROP_FOURCC))
        actual_w = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH)) or None
        actual_h = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT)) or None
        reported_fps = cap.get(cv2.CAP_PROP_FPS)

        use_passthrough = ENABLE_PASSTHROUGH and fourcc.upper() == 'MJPG'
        if use_passthrough:
            cap.set(cv2.CAP_PROP_CONVERT_RGB, 0)

        with self.condition:
            self.actual_fourcc = fourcc or None
            self.actual_width = actual_w
            self.actual_height = actual_h
            self.reported_camera_fps = round(reported_fps, 2) if reported_fps > 0 else None
            self.passthrough = use_passthrough
            self.error = None

        print(
            f'웹캠 열림: {self.device} | {actual_w}x{actual_h} | '
            f'FOURCC={fourcc} | 보고 FPS={reported_fps:.1f} | '
            f'패스스루={use_passthrough}',
            flush=True,
        )
        return cap

    def start(self):
        self.capture = self._open()
        self.thread = threading.Thread(target=self._run, name='webcam-capture', daemon=True)
        self.thread.start()

    def _run(self):
        cap = self.capture
        failures = 0
        fps_window_start = time.monotonic()
        fps_window_count = 0
        encode_params = [int(cv2.IMWRITE_JPEG_QUALITY), self.quality]

        try:
            while not self.stop_event.is_set():
                if cap is None:
                    try:
                        cap = self._open()
                        self.capture = cap
                        failures = 0
                    except Exception as exc:
                        with self.condition:
                            self.error = str(exc)
                            self.condition.notify_all()
                        self.stop_event.wait(1.0)
                        continue

                try:
                    ok, frame = cap.read()
                except cv2.error:
                    ok, frame = False, None

                if not ok or frame is None:
                    failures += 1
                    with self.condition:
                        self.error = '웹캠 프레임 수신 실패. 연결을 확인하고 다시 시도 중입니다.'
                        self.condition.notify_all()
                    if failures >= 5:
                        cap.release()
                        cap = None
                        self.capture = None
                        self.stop_event.wait(1.0)
                    else:
                        self.stop_event.wait(0.05)
                    continue

                failures = 0
                now = time.monotonic()

                # 1) MJPG 패스스루 시도 (화질 손실 0, CPU 거의 0)
                jpeg_bytes = _extract_raw_jpeg(frame) if self.passthrough else None
                used_passthrough = jpeg_bytes is not None

                # 2) 패스스루가 아니거나 원본 JPEG 추출에 실패하면 OpenCV 인코딩으로 폴백
                if jpeg_bytes is None:
                    if frame.ndim != 3:
                        # CONVERT_RGB=0인데 예기치 않은 포맷이 온 경우 다음부터 RGB 변환 활성화
                        cap.set(cv2.CAP_PROP_CONVERT_RGB, 1)
                        with self.condition:
                            self.passthrough = False
                        continue
                    ok, encoded = cv2.imencode('.jpg', frame, encode_params)
                    if not ok:
                        with self.condition:
                            self.error = '웹캠 JPEG 인코딩에 실패했습니다.'
                        continue
                    jpeg_bytes = encoded.tobytes()
                    actual_h, actual_w = frame.shape[:2]
                else:
                    actual_w, actual_h = self.actual_width, self.actual_height

                fps_window_count += 1
                elapsed = now - fps_window_start
                if elapsed >= 1.0:
                    measured = round(fps_window_count / elapsed, 1)
                    fps_window_start = now
                    fps_window_count = 0
                else:
                    measured = None

                with self.condition:
                    self.jpeg = jpeg_bytes
                    self.actual_width = actual_w
                    self.actual_height = actual_h
                    self.passthrough = used_passthrough
                    self.sequence += 1
                    self.encoded_ms = int(time.time() * 1000)
                    self.last_frame_monotonic = now
                    if measured is not None:
                        self.measured_fps = measured
                    self.error = None
                    self.condition.notify_all()
        except Exception as exc:
            with self.condition:
                self.error = f'웹캠 처리 오류: {type(exc).__name__}: {exc}'
                self.condition.notify_all()
        finally:
            if cap is not None:
                cap.release()
            self.capture = None
            with self.condition:
                self.condition.notify_all()

    async def aframes(self, request: Request):
        previous = 0
        while not self.stop_event.is_set():
            if await request.is_disconnected():
                return

            with self.condition:
                if self.jpeg is not None and self.sequence != previous:
                    previous = self.sequence
                    jpeg = self.jpeg
                    timestamp = self.encoded_ms
                else:
                    jpeg = None

            if jpeg is None:
                await asyncio.sleep(0.005)
                continue

            header = (
                f'--frame\r\nContent-Type: image/jpeg\r\nContent-Length: {len(jpeg)}\r\n'
                f'X-Encoded-Unix-Ms: {timestamp}\r\nX-Frame-Sequence: {previous}\r\n\r\n'
            ).encode('ascii')
            yield header + jpeg + b'\r\n'

    def health(self):
        with self.condition:
            age = time.monotonic() - self.last_frame_monotonic if self.last_frame_monotonic else None
            return {
                'ready': bool(
                    self.jpeg is not None
                    and not self.stop_event.is_set()
                    and self.error is None
                    and age is not None
                    and age < 3
                ),
                'device': self.device,
                'frame_sequence': self.sequence,
                'capture_unix_ms': self.encoded_ms,
                'timestamp_note': 'capture_unix_ms는 촬영 시각이 아닌 프레임 수신/인코딩 완료 시각입니다.',
                'width': self.actual_width,
                'height': self.actual_height,
                'requested_width': self.width,
                'requested_height': self.height,
                'fourcc': self.actual_fourcc,
                'passthrough': self.passthrough,
                'target_fps': self.fps,
                'reported_camera_fps': self.reported_camera_fps,
                'measured_fps': self.measured_fps,
                'encoder': 'MJPG Passthrough' if self.passthrough else 'OpenCV JPEG',
                'jpeg_quality': None if self.passthrough else self.quality,
                'error': self.error,
            }

    def close(self):
        self.stop_event.set()
        with self.condition:
            self.condition.notify_all()
        if self.thread:
            self.thread.join(timeout=2)
            if self.thread.is_alive():
                print('웹캠 읽기 종료 대기 중: 프로세스 종료 시 장치가 해제됩니다.', flush=True)


@asynccontextmanager
async def lifespan(app):
    camera = LatestWebcam()
    camera.start()
    app.state.camera = camera
    led = EntryLedController()
    app.state.led = led
    try:
        yield
    finally:
        led.close()
        camera.close()

app = FastAPI(lifespan=lifespan)


@app.get('/', response_class=HTMLResponse)
def home():
    return '<html><body><h2>USB Webcam</h2><img src="/video" width="640"></body></html>'


@app.get('/health')
def health():
    camera = getattr(app.state, 'camera', None)
    if camera is None:
        raise HTTPException(status_code=503, detail='웹캠이 시작되지 않았습니다.')
    return camera.health()


@app.get('/video')
def video(request: Request):
    camera = getattr(app.state, 'camera', None)
    if camera is None:
        raise HTTPException(status_code=503, detail='웹캠이 시작되지 않았습니다.')
    return StreamingResponse(
        camera.aframes(request),
        media_type='multipart/x-mixed-replace; boundary=frame',
        headers={
            'Cache-Control': 'no-store, no-cache, must-revalidate',
            'Pragma': 'no-cache',
            'X-Accel-Buffering': 'no',
        },
    )

@app.post('/led')
def trigger_led():
    led = getattr(app.state, 'led', None)
    if led is None:
        raise HTTPException(status_code=503, detail='LED가 초기화되지 않았습니다.')
    led.trigger()
    return {'ok': True, 'duration_sec': LED_DURATION_SEC}

# ctrl+c가 안 먹혀서 추가한 종료 문구
if __name__ == '__main__':
    import uvicorn
    uvicorn.run(app, host='0.0.0.0', port=8000, timeout_graceful_shutdown=1)
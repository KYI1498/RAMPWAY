"""Picamera2 최신 프레임 공유 실험용 서버. 기존 /video 주소를 유지합니다."""
import asyncio
import os
import threading
import time
from contextlib import asynccontextmanager

import cv2
from fastapi import FastAPI, HTTPException
from fastapi.responses import HTMLResponse, StreamingResponse
from picamera2 import Picamera2

WIDTH = int(os.environ.get('CAMERA_WIDTH', '1280'))
HEIGHT = int(os.environ.get('CAMERA_HEIGHT', '720'))
FPS = float(os.environ.get('CAMERA_FPS', '10'))
JPEG_QUALITY = int(os.environ.get('CAMERA_JPEG_QUALITY', '80'))
if WIDTH <= 0 or HEIGHT <= 0 or not 0 < FPS <= 60 or not 1 <= JPEG_QUALITY <= 100:
    raise ValueError('카메라 해상도, FPS 또는 JPEG 품질 설정을 확인하세요.')


# 카메라를 한 번만 읽고 여러 접속자에게 최신 JPEG 프레임을 공유합니다.
class LatestCamera:
    # 카메라·스레드·최신 이미지와 오류 상태를 초기화합니다.
    def __init__(self):
        self.camera = None
        self.condition = threading.Condition()
        self.stop_event = threading.Event()
        self.jpeg = None
        self.sequence = 0
        self.capture_time_ms = 0
        self.error = None
        self.thread = None

    # Picamera2 영상 설정을 적용하고 수신 스레드를 시작합니다.
    def start(self):
        self.camera = Picamera2()
        try:
            self.camera.configure(self.camera.create_video_configuration(
                main={'size': (WIDTH, HEIGHT), 'format': 'RGB888'}))
            self.camera.start()
            self.thread = threading.Thread(target=self._capture, name='camera-capture', daemon=True)
            self.thread.start()
        except Exception:
            self.camera.close()
            raise

    # 영상을 촬영해 OpenCV가 읽는 BGR 순서로 JPEG를 만들고 최신 프레임을 갱신합니다.
    def _capture(self):
        try:
            while not self.stop_event.is_set():
                started = time.monotonic()
                frame = self.camera.capture_array()
                captured_ms = int(time.time() * 1000)
                # Picamera2 RGB888 배열은 OpenCV의 BGR 채널 순서이므로 바로 JPEG로 인코딩한다.
                ok, encoded = cv2.imencode('.jpg', frame, [cv2.IMWRITE_JPEG_QUALITY, JPEG_QUALITY])
                if ok:
                    with self.condition:
                        self.jpeg = encoded.tobytes()
                        self.capture_time_ms = captured_ms
                        self.sequence += 1
                        self.condition.notify_all()
                self.stop_event.wait(max(0, 1 / FPS - (time.monotonic() - started)))
        except Exception as exc:
            with self.condition:
                self.error = str(exc)
                self.condition.notify_all()

    # 각 접속자에게 새 프레임만 MJPEG 형식으로 전송합니다.
    def frames(self):
        previous = 0
        while not self.stop_event.is_set():
            with self.condition:
                self.condition.wait_for(lambda: self.sequence != previous or self.error or self.stop_event.is_set(), timeout=2)
                if self.error or self.stop_event.is_set():
                    return
                if self.jpeg is None or self.sequence == previous:
                    continue
                previous, data, captured_ms = self.sequence, self.jpeg, self.capture_time_ms
            header = (f'--frame\r\nContent-Type: image/jpeg\r\nContent-Length: {len(data)}\r\n'
                      f'X-Capture-Unix-Ms: {captured_ms}\r\nX-Frame-Sequence: {previous}\r\n\r\n').encode('ascii')
            yield header + data + b'\r\n'

    # 카메라 수신을 중단하고 카메라 자원을 해제합니다.
    def close(self):
        self.stop_event.set()
        with self.condition:
            self.condition.notify_all()
        # capture_array가 정상적으로 빠져나간 뒤 카메라를 닫는다.
        if self.thread:
            self.thread.join(timeout=5)
        if self.camera and (not self.thread or not self.thread.is_alive()):
            self.camera.stop()
            self.camera.close()


camera = LatestCamera()


# Uvicorn 서버의 시작과 종료에 맞춰 카메라를 열고 닫습니다.
@asynccontextmanager
async def lifespan(app):
    camera.start()
    try:
        yield
    finally:
        camera.close()


app = FastAPI(lifespan=lifespan)


# 브라우저에서 영상 연결을 확인하는 간단한 화면을 반환합니다.
@app.get('/', response_class=HTMLResponse)
def home():
    return '<html><body><h2>Camera</h2><img src="/video" width="640"></body></html>'


# 카메라 준비 상태·프레임 번호·해상도를 확인합니다.
@app.get('/health')
def health():
    if camera.error:
        raise HTTPException(status_code=503, detail=camera.error)
    return {'ready': camera.jpeg is not None, 'frame_sequence': camera.sequence,
            'capture_unix_ms': camera.capture_time_ms, 'width': WIDTH, 'height': HEIGHT}


# 카메라 영상을 MJPEG 스트림으로 전송합니다.
@app.get('/video')
def video():
    return StreamingResponse(camera.frames(), media_type='multipart/x-mixed-replace; boundary=frame',
                             headers={'Cache-Control': 'no-store, no-cache, must-revalidate',
                                      'Pragma': 'no-cache', 'X-Accel-Buffering': 'no'})

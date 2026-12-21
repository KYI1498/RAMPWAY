"""라즈베리파이 4용 MJPEG 인코더 비교 시험 서버.

기존 서버와 같은 /video, /health 경로를 제공한다. 기존 파일은 변경하지 않는다.
번호판 탐지와 OCR은 기존처럼 노트북의 AI 서버에서 실행한다.
"""
import io
import os
import threading
import time
from contextlib import asynccontextmanager

from fastapi import FastAPI, HTTPException
from fastapi.responses import HTMLResponse, StreamingResponse
from libcamera import ColorSpace
from picamera2 import Picamera2
from picamera2.encoders import MJPEGEncoder
from picamera2.outputs import FileOutput

# 기존 카메라 서버의 기본 해상도와 목표 프레임 수를 유지한다.
WIDTH = int(os.environ.get('CAMERA_WIDTH', '640'))
HEIGHT = int(os.environ.get('CAMERA_HEIGHT', '480'))
FPS = float(os.environ.get('CAMERA_FPS', '45'))
# 인코더 목표 비트레이트이며, 기존 JPEG_QUALITY=80과 같은 수치가 아니다.
BITRATE = int(os.environ.get('CAMERA_BITRATE', '6000000'))
if WIDTH <= 0 or HEIGHT <= 0 or WIDTH % 2 or HEIGHT % 2:
    raise ValueError('카메라 해상도는 양수인 짝수여야 합니다.')
if not 0 < FPS <= 60 or BITRATE <= 0:
    raise ValueError('카메라 FPS 또는 비트레이트 설정을 확인하세요.')


class LatestFrame(io.BufferedIOBase):
    """인코더가 만든 JPEG 중 가장 최근 한 장만 공유한다."""

    def __init__(self):
        super().__init__()
        self.condition = threading.Condition()
        self.jpeg = None
        self.sequence = 0
        self.encoded_time_ms = 0
        self.stopped = False

    def writable(self):
        return True

    def write(self, jpeg):
        # 시간은 촬영 시각이 아니라 JPEG가 인코더에서 나온 시각이다.
        data = bytes(jpeg)
        if not data:
            return 0
        with self.condition:
            if self.stopped:
                return len(data)
            self.jpeg = data
            self.sequence += 1
            self.encoded_time_ms = int(time.time() * 1000)
            self.condition.notify_all()
        return len(data)

    def frames(self):
        previous = 0
        while True:
            with self.condition:
                self.condition.wait_for(
                    lambda: self.sequence != previous or self.stopped, timeout=2
                )
                if self.stopped:
                    return
                if self.jpeg is None or self.sequence == previous:
                    continue
                previous, jpeg, timestamp = self.sequence, self.jpeg, self.encoded_time_ms
            header = (
                f'--frame\r\nContent-Type: image/jpeg\r\nContent-Length: {len(jpeg)}\r\n'
                f'X-Encoded-Unix-Ms: {timestamp}\r\nX-Frame-Sequence: {previous}\r\n\r\n'
            ).encode('ascii')
            yield header + jpeg + b'\r\n'

    def stop(self):
        with self.condition:
            self.stopped = True
            self.condition.notify_all()

    def health(self):
        with self.condition:
            return {
                'ready': self.jpeg is not None and not self.stopped,
                'frame_sequence': self.sequence,
                # 기존 API 필드와의 호환을 위해 유지한다. 값은 인코딩 완료 시각이다.
                'capture_unix_ms': self.encoded_time_ms,
                'timestamp_note': 'capture_unix_ms는 촬영 시각이 아닌 인코딩 완료 시각입니다.',
                'width': WIDTH, 'height': HEIGHT, 'target_fps': FPS,
                'encoder': 'Picamera2 MJPEGEncoder', 'target_bitrate': BITRATE,
            }


@asynccontextmanager
async def lifespan(app):
    camera = Picamera2()
    output = LatestFrame()
    recording = False
    try:
        # 기존 서버는 전송 루프를 10fps로 제한한다. 시험 서버는 카메라에도
        # 목표 프레임 간격을 요청하므로 노출이나 색감이 달라질 수 있다.
        period_us = round(1_000_000 / FPS)
        camera.configure(camera.create_video_configuration(
            main={'size': (WIDTH, HEIGHT), 'format': 'YUV420'},
            colour_space=ColorSpace.Sycc(),
            controls={'FrameDurationLimits': (period_us, period_us), 'AwbEnable': True},
        ))
        app.state.frames = output
        camera.start_recording(MJPEGEncoder(bitrate=BITRATE), FileOutput(output))
        recording = True
        print(f'카메라 시작: {WIDTH}x{HEIGHT}, 목표 {FPS:g}fps, 비트레이트 {BITRATE}', flush=True)
        yield
    finally:
        output.stop()
        try:
            if recording:
                camera.stop_recording()
        finally:
            camera.close()
            output.close()


app = FastAPI(lifespan=lifespan)


@app.get('/', response_class=HTMLResponse)
def home():
    return '<html><body><h2>카메라 비교 시험</h2><img src="/video" width="640"></body></html>'


@app.get('/health')
def health():
    output = getattr(app.state, 'frames', None)
    if output is None:
        raise HTTPException(status_code=503, detail='카메라가 시작되지 않았습니다.')
    return output.health()


@app.get('/video')
def video():
    output = getattr(app.state, 'frames', None)
    if output is None:
        raise HTTPException(status_code=503, detail='카메라가 시작되지 않았습니다.')
    return StreamingResponse(
        output.frames(), media_type='multipart/x-mixed-replace; boundary=frame',
        headers={'Cache-Control': 'no-store, no-cache, must-revalidate',
                 'Pragma': 'no-cache', 'X-Accel-Buffering': 'no'},
    )

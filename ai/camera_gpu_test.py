"""카메라 영상에서 YOLO와 TrOCR을 노트북 GPU로 실행하는 독립 시험 도구."""
import argparse
import json
import sys
import threading
import time
import urllib.request
from pathlib import Path

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont


# HTTP 응답 스트림에서 정확한 바이트 수만큼 읽어 옵니다.
def _read_exact(stream, size):
    chunks = []
    remaining = size
    while remaining > 0:
        chunk = stream.read(remaining)
        if not chunk:
            return None
        chunks.append(chunk)
        remaining -= len(chunk)
    return b''.join(chunks)


# 카메라 수신은 별도 스레드에서 계속하고 최신 프레임 하나만 보관합니다.
class LatestCapture:
    """수신은 계속하고 아직 처리하지 않은 프레임은 최신 프레임으로 교체한다."""
    # 영상 주소, 프레임 동기화 객체와 수신 상태를 준비합니다.
    def __init__(self, source, replay_file=False):
        self.source = source
        self.replay_file = replay_file
        self.is_http = (
            not replay_file
            and isinstance(source, str)
            and source.lower().startswith(('http://', 'https://'))
        )
        self.condition = threading.Condition()
        self.frame = None
        self.jpeg = None
        self.sequence = 0
        self.received_at = 0.0
        self.finished = False
        self.error = None
        self.stop_event = threading.Event()
        self.thread = threading.Thread(target=self._run, daemon=True)

    # 영상 수신 스레드를 시작합니다.
    def start(self):
        self.thread.start()

    # 수신 소스에 따라 HTTP MJPEG 직접 수신 또는 OpenCV 수신을 선택합니다.
    def _run(self):
        if self.is_http:
            self._run_http_mjpeg()
        else:
            self._run_opencv()

    # HTTP MJPEG 스트림에서 디코딩 없이 최신 원본 JPEG 1장만 보관합니다.
    def _run_http_mjpeg(self):
        # 무선이 잠깐 끊겨도 판독 작업을 종료하지 않고 새 스트림에 재접속한다.
        delay = 0.25
        try:
            while not self.stop_event.is_set():
                previous_sequence = self.sequence
                try:
                    self._receive_http_mjpeg()
                    if not self.stop_event.is_set():
                        raise EOFError('영상 스트림이 종료되었습니다')
                except Exception as exc:
                    if self.stop_event.is_set():
                        break
                    if self.sequence != previous_sequence:
                        delay = 0.25
                    with self.condition:
                        self.error = f'영상 스트림 재연결 중: {exc}'
                        self.condition.notify_all()
                    if self.stop_event.wait(delay):
                        break
                    delay = min(delay * 2, 2.0)
        finally:
            with self.condition:
                self.finished = True
                self.condition.notify_all()

    def _receive_http_mjpeg(self):
        resp = None
        recv_count = 0
        recv_bytes = 0
        last_log = time.monotonic()
        try:
            req = urllib.request.Request(self.source, headers={'Connection': 'keep-alive'})
            resp = urllib.request.urlopen(req, timeout=5)
            content_length = None
            while not self.stop_event.is_set():
                line = resp.readline()
                if not line:
                    break
                stripped = line.strip()
                if stripped.lower().startswith(b'content-length:'):
                    try:
                        content_length = int(stripped.split(b':', 1)[1].strip())
                    except ValueError:
                        content_length = None
                    continue
                if stripped != b'':
                    continue
                if content_length and content_length > 0:
                    data = _read_exact(resp, content_length)
                    content_length = None
                    if not data:
                        break
                    if data.startswith(b'\xff\xd8'):
                        now = time.monotonic()
                        with self.condition:
                            self.jpeg = data
                            self.frame = None
                            self.received_at = now
                            self.sequence += 1
                            self.error = None
                            self.condition.notify_all()
                        recv_count += 1
                        recv_bytes += len(data)
                        if now - last_log >= 2.0:
                            elapsed = now - last_log
                            print(
                                f'[RECV] {recv_count / elapsed:.1f}fps | '
                                f'평균 {recv_bytes / max(1, recv_count) / 1024:.1f}KB',
                                flush=True,
                            )
                            recv_count = 0
                            recv_bytes = 0
                            last_log = now
        finally:
            if resp is not None:
                try:
                    resp.close()
                except Exception:
                    pass

    # 로컬 동영상 파일이나 비-HTTP 카메라를 OpenCV로 읽습니다.
    def _run_opencv(self):
        cap = cv2.VideoCapture(self.source)
        cap.set(cv2.CAP_PROP_BUFFERSIZE, 1)
        try:
            if not cap.isOpened():
                self.error = '영상 주소를 열 수 없습니다. 서버와 경로를 확인하세요.'
                return
            fps = cap.get(cv2.CAP_PROP_FPS) if self.replay_file else 0
            interval = 1 / fps if fps and fps > 0 else 0
            while not self.stop_event.is_set():
                started = time.monotonic()
                ok, frame = cap.read()
                if not ok:
                    break
                with self.condition:
                    self.frame = frame
                    self.jpeg = None
                    self.received_at = time.monotonic()
                    self.sequence += 1
                    self.condition.notify_all()
                if interval:
                    self.stop_event.wait(max(0, interval - (time.monotonic() - started)))
        except Exception as exc:
            self.error = str(exc)
        finally:
            cap.release()
            with self.condition:
                self.finished = True
                self.condition.notify_all()

    # 이전 번호 이후의 최신 원본 JPEG 바이트를 디코딩 없이 전달합니다.
    def next_jpeg(self, previous):
        with self.condition:
            self.condition.wait_for(lambda: self.sequence != previous or self.finished, timeout=3)
            if self.sequence == previous:
                return None
            seq, received_at, jpeg, frame = self.sequence, self.received_at, self.jpeg, self.frame
        if jpeg is not None:
            return seq, received_at, jpeg
        if frame is not None:
            ok, encoded = cv2.imencode('.jpg', frame, [cv2.IMWRITE_JPEG_QUALITY, 85])
            if ok:
                return seq, received_at, encoded.tobytes()
        return None

    # 이전 번호 이후의 최신 프레임을 필요할 때만 디코딩해 복사본으로 전달합니다.
    def next(self, previous):
        with self.condition:
            self.condition.wait_for(lambda: self.sequence != previous or self.finished, timeout=3)
            if self.sequence == previous:
                return None
            seq, received_at, jpeg, frame = self.sequence, self.received_at, self.jpeg, self.frame
        if frame is not None:
            return seq, received_at, frame.copy()
        if jpeg is not None:
            decoded = cv2.imdecode(np.frombuffer(jpeg, dtype=np.uint8), cv2.IMREAD_COLOR)
            if decoded is not None:
                return seq, received_at, decoded
        return None

    # 수신 중지를 요청하고 스레드 종료를 기다립니다.
    def close(self):
        self.stop_event.set()
        self.thread.join(timeout=2)


# 탐지된 박스 옆에 한글 번호판과 OCR 신뢰도를 그립니다.
def draw_plate_labels(frame, results, font_path=Path(r'C:\Windows\Fonts\malgun.ttf')):
    """미리보기의 박스 근처에 한글 판독값을 출력한다."""
    if not results:
        return frame
    font=ImageFont.truetype(str(font_path), 20) if font_path.is_file() else ImageFont.load_default()
    pil=Image.fromarray(cv2.cvtColor(frame, cv2.COLOR_BGR2RGB))
    draw=ImageDraw.Draw(pil)
    for result in results:
        x1,y1,x2,y2=result['bbox']
        text=f"{result['text'] or '판독 없음'}  OCR {result['ocr_confidence']:.1%}"
        left,top,right,bottom=draw.textbbox((0,0),text,font=font)
        text_w,right_h=right-left,bottom-top
        x=max(0,min(x1,frame.shape[1]-text_w-8))
        y=max(0,y1-right_h-10)
        draw.rectangle((x,y,min(frame.shape[1]-1,x+text_w+8),min(frame.shape[0]-1,y+right_h+8)),fill=(0,0,0))
        draw.text((x+4,y+3-top),text,font=font,fill=(255,255,255))
    return cv2.cvtColor(np.asarray(pil),cv2.COLOR_RGB2BGR)


# 실행 옵션을 읽고 GPU 모델과 카메라를 연결해 탐지·OCR 결과를 표시합니다.
def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', required=True, help='MJPEG 영상 주소 또는 시험용 동영상 파일')
    parser.add_argument('--project', type=Path, default=Path(__file__).resolve().parent)
    parser.add_argument('--yolo', type=Path, default=Path(__file__).resolve().parent / 'models' / 'Rwdetect.pt')
    parser.add_argument('--ocr', type=Path, default=Path(__file__).resolve().parent / 'models' / 'RwOCR.pt')
    parser.add_argument('--device', default='cuda:0')
    parser.add_argument('--conf', type=float, default=.25)
    parser.add_argument('--imgsz', type=int, default=640)
    parser.add_argument('--no-display', action='store_true', help='영상 창을 열지 않음')
    parser.add_argument('--max-frames', type=int, default=0, help='시험할 처리 프레임 수, 0은 제한 없음')
    args = parser.parse_args()
    if args.max_frames < 0 or args.imgsz <= 0 or not 0 <= args.conf <= 1:
        parser.error('프레임 수, 이미지 크기 또는 신뢰도 설정을 확인하세요.')
    import torch
    from ultralytics import YOLO
    if args.device.startswith('cuda') and not torch.cuda.is_available():
        parser.error('CUDA를 사용할 수 없습니다. GPU 환경을 확인하거나 --device cpu를 지정하세요.')
    sys.path.insert(0, str(args.project / 'plate_quality_review'))
    from run_quality_review import TrOCRReader, detections_for
    reader = TrOCRReader(args.ocr, args.device)
    detector = YOLO(str(args.yolo))
    capture = LatestCapture(args.source, replay_file=Path(args.source).is_file())
    capture.start()
    print(f'영상: {args.source}\n탐지: {args.yolo}\nOCR: {args.ocr}\n장치: {args.device}', flush=True)
    print('표시 시간은 노트북 수신 이후 처리 시간이며 카메라부터 화면까지의 전체 지연이 아닙니다.', flush=True)
    last = processed = total_detections = 0
    try:
        while not args.max_frames or processed < args.max_frames:
            item = capture.next(last)
            if item is None:
                if capture.finished:
                    break
                continue
            last, received_at, frame = item
            started = time.monotonic()
            detections = detections_for(detector, frame, args.imgsz, args.conf, args.device)
            results = []
            for detection in detections:
                x1, y1, x2, y2 = detection['bbox']
                px, py = round((x2-x1)*.03), round((y2-y1)*.03)
                h, w = frame.shape[:2]
                crop = frame[max(0,y1-py):min(h,y2+py), max(0,x1-px):min(w,x2+px)]
                result = reader.recognize(crop)
                results.append({'text': result['raw_text'], 'ocr_confidence': result['ocr_confidence'],
                                'detection_confidence': detection['detection_confidence'], 'bbox': detection['bbox']})
                cv2.rectangle(frame, (x1, y1), (x2, y2), (0, 255, 0), 2)
            processed += 1
            total_detections += len(results)
            now = time.monotonic()
            if results or processed % 30 == 0:
                print(json.dumps({'frame': last, 'received_age_ms': round((now-received_at)*1000, 1),
                                  'inference_ms': round((now-started)*1000, 1), 'plates': results},
                                 ensure_ascii=False), flush=True)
            if not args.no_display:
                frame=draw_plate_labels(frame, results)
                cv2.imshow('Camera test - press Q to exit', frame)
                if cv2.waitKey(1) & 0xff == ord('q'):
                    break
    except KeyboardInterrupt:
        pass
    finally:
        capture.close()
        if not args.no_display:
            cv2.destroyAllWindows()
    if capture.error:
        raise RuntimeError(capture.error)
    print(f'처리 완료: {processed}프레임, 번호판 탐지 {total_detections}건', flush=True)


if __name__ == '__main__':
    main()

"""카메라 영상에서 YOLO와 TrOCR을 노트북 GPU로 실행하는 독립 시험 도구."""
import argparse
import json
import sys
import threading
import time
from pathlib import Path

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont
import torch
from ultralytics import YOLO


# 카메라 수신은 별도 스레드에서 계속하고 최신 프레임 하나만 보관합니다.
class LatestCapture:
    """수신은 계속하고 아직 처리하지 않은 프레임은 최신 프레임으로 교체한다."""
    # 영상 주소, 프레임 동기화 객체와 수신 상태를 준비합니다.
    def __init__(self, source, replay_file=False):
        self.source = source
        self.replay_file = replay_file
        self.condition = threading.Condition()
        self.frame = None
        self.sequence = 0
        self.received_at = 0.0
        self.finished = False
        self.error = None
        self.stop_event = threading.Event()
        self.thread = threading.Thread(target=self._run, daemon=True)

    # 영상 수신 스레드를 시작합니다.
    def start(self):
        self.thread.start()

    # 카메라 영상을 읽어 최신 프레임으로 교체하고 종료 시 자원을 반환합니다.
    def _run(self):
        cap = cv2.VideoCapture(self.source)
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

    # 이전 번호 이후의 최신 프레임을 기다렸다가 복사해 전달합니다.
    def next(self, previous):
        with self.condition:
            self.condition.wait_for(lambda: self.sequence != previous or self.finished, timeout=3)
            if self.sequence == previous:
                return None
            return self.sequence, self.received_at, self.frame.copy()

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
    parser.add_argument('--yolo', type=Path, default=Path(__file__).resolve().parent / 'models' / 'test2.pt')
    parser.add_argument('--ocr', type=Path, default=Path(__file__).resolve().parent / 'models' / 'rampwayOCR' / 'best')
    parser.add_argument('--device', default='cuda:0')
    parser.add_argument('--conf', type=float, default=.25)
    parser.add_argument('--imgsz', type=int, default=640)
    parser.add_argument('--no-display', action='store_true', help='영상 창을 열지 않음')
    parser.add_argument('--max-frames', type=int, default=0, help='시험할 처리 프레임 수, 0은 제한 없음')
    args = parser.parse_args()
    if args.max_frames < 0 or args.imgsz <= 0 or not 0 <= args.conf <= 1:
        parser.error('프레임 수, 이미지 크기 또는 신뢰도 설정을 확인하세요.')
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

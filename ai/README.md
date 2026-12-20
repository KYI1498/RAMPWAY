# RampWay AI 연동 시험 서버

> 새 다중 카메라·DB 예비 연동 사용법은 `FASTAPI_사용방법.md`, DB 변경과 백엔드 계약은 `BACKEND_HANDOFF.md`를 우선 확인하세요. 아래 원본 README의 기본 모델 경로와 단일 카메라 설명은 이전 버전 기준일 수 있습니다.

라즈베리파이 카메라 영상을 수신해 번호판 탐지, OCR, 재판독과 DB 예비 매칭을 시험하는 FastAPI 서버입니다. 다중 카메라 및 DB 저장은 연동 초안이며 실제 카메라·백엔드·운영 DB를 연결한 통합 검증은 아직 필요합니다. 사용자 인증과 운영 환경 보안은 구현하지 않았습니다. 프론트 관리 화면은 별도 `frontend` 폴더에 있습니다.

## 구성

- `app.py`: FastAPI 엔드포인트 및 실행 옵션
- `camera_runtime.py`, `camera_gpu_test.py`, `plate_quality_review/`: 영상 수신·탐지·OCR·재판독 로직
- `models/test2.pt`: 기본 YOLO 번호판 탐지 모델
- `models/rampwayOCR/best/`: 기본 TrOCR 모델과 토크나이저·전처리 설정
- `models/trocr_pseudo_test2/best/`: 재판독 OCR 모델과 설정. 실제 배포 모델과 경로는 실행 환경에서 확인해야 합니다.
- `raspberry_pi/camera_server.py`: 라즈베리파이용 카메라 영상 서버 예시
- `tests/`: 로컬 자동 검증 코드

기본 일반 OCR은 확정 전 추적별 0.5초 간격, 재판독은 추적당 최대 1회입니다. 번호판 박스·YOLO 신뢰도를 영상에 표시합니다. 영상과 박스의 위치를 맞추기 위해 인식 중 화면 갱신 속도는 AI 처리 속도의 영향을 받습니다.

## Windows 설치 및 실행

시험한 Python은 3.12입니다. 아래 명령은 CMD에서 이 `ai` 폴더를 기준으로 실행합니다.

```cmd
cd /d C:\rampway\ai
python -m venv .venv
.venv\Scripts\python.exe -m pip install -r requirements.txt
```

GPU 사용 시 NVIDIA 드라이버와 CUDA를 지원하는 PyTorch가 필요합니다. `torch.cuda.is_available()`이 `False`라면 사용하는 GPU·환경에 맞는 PyTorch CUDA 버전을 설치해야 합니다. CPU 시험은 아래 `--device cpu`를 지정합니다. 최초 패키지 설치와 Git LFS 모델 다운로드에는 네트워크가 필요합니다.

```cmd
.venv\Scripts\python.exe app.py
```

또는 `실행.cmd`를 더블클릭합니다. 기본 주소는 `http://127.0.0.1:8001`, 카메라 영상 주소는 `http://192.168.10.6:8000/video`입니다. 카메라 IP가 다른 팀원은 서버 실행 시 `--source`로 변경해야 합니다. 기존 시험 AI 서버가 8001을 사용 중이라면 먼저 종료하세요.

```cmd
.venv\Scripts\python.exe app.py --source http://192.168.10.6:8000/video --yolo models\test2.pt --ocr models\rampwayOCR\best --retry-ocr models\trocr_pseudo_test2\best
```

재판독 효과는 설정한 일반 OCR과 재판독 모델의 실제 가중치가 서로 다른지 및 별도 평가 결과를 확인해야 합니다.

모델 경로를 바꾸고 서버를 재시작하면 모델을 변경할 수 있습니다. YOLO 탐지 모델은 Ultralytics와 호환돼야 합니다. OCR은 TrOCR 모델 폴더, `ko-trocr-v1` 단일 PT, 또는 번호판 경량 Transformer(`state_dict`, `chars`, `dim`, `layers`가 저장된 PT)를 지원합니다. 모델 종류는 파일 내용으로 구분합니다.

경량 Transformer를 일반 OCR로 쓰려면 `app.py`의 `--ocr` 기본값을 `ROOT / 'models' / 'best.pt'`로 바꾸고 저장한 뒤 AI 서버를 재시작하세요. `best.pt`는 별도 번호판 경량 모델이어야 합니다. `--retry-ocr`도 같은 형식을 지원하지만 기본 재판독 모델은 변경하지 않았습니다. 경량 모델의 CTC 신뢰도는 TrOCR 신뢰도와 계산 방식이 달라 98.5% 기준에서 동일한 실제 정확도를 보장하지 않습니다. 임계값 적용 결과는 별도 데이터로 검증해야 합니다.

## 라즈베리파이 카메라

`raspberry_pi/camera_server.py`는 학원에서 시험한 카메라 서버의 정리본입니다. 실제 라즈베리파이의 기존 파일을 덮어쓰지 않고 별도로 복사해 시험하세요. 라즈베리파이에 호환되는 Picamera2·OpenCV·FastAPI·Uvicorn 환경이 필요합니다. 기본값은 1280×720, 10FPS, JPEG 품질 80입니다.

```bash
python -m uvicorn camera_server:app --host 0.0.0.0 --port 8000
```

설정은 `CAMERA_WIDTH`, `CAMERA_HEIGHT`, `CAMERA_FPS`, `CAMERA_JPEG_QUALITY` 환경변수로 바꿀 수 있습니다. 서버는 파일이 있는 폴더에서 실행해야 합니다.

## API

`GET /api/ai/health`, `GET /api/ai/models/status`, `POST /api/cameras/{camera_code}/on`, `/off`, `/recognition/start`, `/recognition/stop`, `GET /api/cameras/{camera_code}/status`, `/stream`, `/results`를 제공합니다. 단일 카메라 기본 코드는 `1`이며 다중 카메라는 별도 설정 파일을 사용합니다. on/off는 노트북의 영상 수신 연결만 제어하고 라즈베리파이 전원은 끄지 않습니다. results는 메모리의 현재 결과이며 DB 저장은 설정과 별도 작업에 따라 진행됩니다.

`POST /api/ai/plates/recognize`는 임시 계약으로 차량 전체 JPEG·PNG 바이트를, `POST /api/ai/plates/retry`는 잘린 번호판 이미지 바이트를 받습니다. `Content-Type`에 맞는 `image/jpeg` 또는 `image/png`가 필요합니다. 수동 재판독은 기존 결과와 비교하지 않으므로 단독으로 확정하지 않습니다. 영상 판독 중 단일 이미지 요청은 409로 거부합니다. 구체적인 입출력과 백엔드 통신 방식은 팀과 확정해야 합니다.

웹 프론트 기본 허용 출처는 `http://127.0.0.1:5174`와 `http://localhost:5174`입니다. 다른 출처는 `--frontend-origin`으로 지정합니다. 로컬 바인딩과 CORS는 인증·인가를 대신하지 않습니다.

## GitHub와 모델 파일

두 `model.safetensors`는 각각 약 855MB이므로 `.gitattributes`에서 Git LFS로 관리합니다. 이 폴더를 Git에 추가하기 **전에** 해당 저장소의 Git LFS가 설치·활성화됐는지 확인하세요. 일반 Git으로 추가하면 GitHub 크기 제한에 걸립니다. LFS 용량·전송량은 저장소 소유자의 사용량과 요금제에 따릅니다. 개인 정보가 담긴 실차 영상, 데이터셋, 로그, `.env`, 가상환경은 포함하지 않습니다.

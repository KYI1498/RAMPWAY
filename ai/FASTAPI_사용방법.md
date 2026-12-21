# FastAPI 실행 안내

1. `ai` 폴더의 가상환경과 의존성, 실제 사용할 YOLO·OCR 모델을 준비합니다.
2. 라즈베리파이의 `/video` 서버를 켭니다. IP가 바뀌면 AI 폴더의 `.env`에 있는 `RAMPWAY_CAMERA_SOURCE`와 프론트의 원본 영상 주소를 각각 갱신한 뒤 AI 서버를 다시 시작합니다. `--source`로 실행한 경우 해당 옵션이 우선하며, `--camera-config`를 쓰는 경우 각 카메라의 `source`를 수정합니다.
3. `실행.cmd`를 실행합니다. 단일 카메라 기본 주소는 `app.py`의 `--source`, 기본 ID는 `--camera-id`입니다. 기본 일반 OCR 모델은 `models/bestV2.pt`이며 모델은 `--yolo`, `--ocr`로 변경할 수 있습니다.
4. DB를 사용하는 경우 `camera_config.example.json`을 복사해 각 `camera_id`, `recognition_type`, `source`, 운항·기항지 ID를 채우고 `--camera-config`로 실행합니다. `RAMPWAY_DATABASE_URL`은 실행 환경에 설정하고 비밀번호를 문서에 남기지 않습니다.
5. 프론트의 원본 영상 주소는 프론트 `.env`의 `VITE_CAMERA_0_URL`, `VITE_CAMERA_1_URL`, `VITE_CAMERA_2_URL` 또는 화면 연결 설정에서 입력합니다. `.env` 변경 후 프론트 개발 서버를 다시 시작합니다.

OCR 판독 후보가 부족하거나 상위 두 판독이 일치하지 않거나 두 판독 중 하나라도 신뢰도가 98.5% 미만이면 자동으로 추가 OCR을 실행하지 않고 수동 검토로 넘깁니다. 기존 DB 스키마 호환을 위해 새 기록의 retry_count는 0, retry_details는 NULL이며 기존 이력은 유지합니다.

현재 로컬 DB 시험은 `DB연동_시험_실행.cmd`를 사용합니다. 이 실행 파일은 `camera_config.json`의 카메라 1번·운항 1번·항구 1번·기항지 1번 설정을 사용하며, 카메라 주소나 운항 정보가 달라지면 해당 파일을 수정해야 합니다. `camera_config.json`은 로컬 설정으로 Git에서 제외됩니다. 운영 전에 실제 카메라와 운항 정보를 확인하세요.

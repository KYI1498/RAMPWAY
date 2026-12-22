# RampWay AI 서버

라즈베리파이 카메라 영상에서 번호판을 탐지하고 일반 OCR을 기본 0.5초 간격으로 실행합니다. 후보가 10장 모이거나 추적이 종료되면 신뢰도가 높은 두 장을 비교합니다. 두 판독이 유효하고 일치하며 각각 98.5% 이상이면 DB 대조를 진행하고, 그렇지 않으면 수동 검토로 넘깁니다. 대표 이미지는 최고 신뢰도 사진 한 장이며 동률이면 먼저 촬영한 사진을 사용합니다. 최종 처리 후 같은 추적의 OCR을 중지하고, 같은 번호판이 마지막으로 관측된 뒤 5초 미만이면 중복 저장을 억제합니다. 중복 억제는 카메라별 서버 메모리에 보관되어 서버를 재시작하면 초기화되며, 판독이 서로 불일치해 같은 번호판인지 확인할 수 없을 때는 수동 검토를 억제하지 않습니다. OCR 신뢰도는 정답 확률이 아닙니다.

Vue는 인식 전에는 카메라 원본 영상을 직접 받고, 인식 중에는 박스가 같은 프레임에 그려진 AI 영상을 표시합니다. 최종 판독 및 수동 검토 목록은 DB 저장 결과를 사용합니다.

Windows에서 `ai` 디렉터리의 가상환경과 `requirements.txt`를 준비한 뒤 `실행.cmd`를 실행합니다. 기본 탐지 모델은 `models/Rwdetect.pt`, 일반 OCR 모델은 `models/bestV2.pt`이며 `app.py --yolo ... --ocr ...` 옵션으로 변경할 수 있습니다. 카메라 및 DB 연동은 `camera_config.example.json`과 `FASTAPI_사용방법.md`를 참고하세요. 기존 모델 파일과 DB 이력은 삭제하지 않습니다.

API: `/api/cameras/{camera_id}/on`, `/off`, `/recognition/start`, `/recognition/stop`, `/status`, `/results`, `/overlay`, `/stream`; 단건 OCR은 `POST /api/ai/plates/recognize`입니다. OCR 재판독 API는 제공하지 않습니다.

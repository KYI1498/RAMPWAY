# RampWay AI 연동 전달 사항

## 역할과 처리 순서

- 카메라별 YOLO 탐지 → 0.5초 간격 일반 OCR → 추적별 OCR 신뢰도 상위 crop 최대 10개 → 상위 2개 번호 비교.
- 서로 다르면 다른 OCR 모델로 상위 crop 한 장을 최대 1회 재판독하고, 기존 두 번호 중 하나와 일치할 때만 판독 후보로 사용한다. 후보 2개 미만, 번호 형식 오류, 재판독 불일치/실패는 MANUAL_REVIEW.
- 현재 구현은 추적이 1초 이상 사라지거나 스트림이 끝날 때 판정하므로 차량이 오래 머물면 결과도 늦어진다. 10장을 채울 때까지 기다리는 것은 아니다.
- AI가 운항 범위에서 번호를 예비 조회한다. 한 건이면 SUCCESS, 0건 또는 2건 이상이면 MANUAL_REVIEW. DB 예비 매칭을 최종 입장/승선/하선 확정으로 사용하지 말고 백엔드가 운항 상태와 업무 규칙을 다시 검증해야 한다.
- 숫자·한글 형식 및 OCR 신뢰도는 현장 검증 전이며 2회 일치나 DB 매칭은 정확성을 보장하지 않는다. 임계값을 임의로 정하지 않았다.

## plate_logs SQL 변경

`plate_logs_migration.sql`은 Git에 포함하지 않으며 별도 전달한다. PostgreSQL 18의 기존 `public.plate_logs`만 변경한다. DROP/초기화는 하지 않는다. 아래 컬럼이 없으면 추가한다:

| 컬럼 | 타입 | 용도 |
|---|---|---|
| camera_code | varchar(50) NULL | 카메라 식별 코드. 기존 DB에 있으면 그대로 사용 |
| plate_crop | bytea NULL | 번호판 crop JPEG만 저장 |
| plate_crop_content_type | varchar(40) NULL | 일반적으로 image/jpeg |

카메라 식별은 DB·설정·API에서 `camera_code` 하나만 사용한다. 이전 AI 버전이 생성한 `camera_id`가 DB에 있어도 삭제하지 않으며, 기존 행에서 `camera_code`가 NULL이고 `camera_id`만 있을 때에만 그 값을 복사한다. 두 값이 모두 있는데 다르면 덮어쓰지 않는다. 신규 AI 기록에는 `camera_id`를 쓰지 않는다. `image_path`는 비어 있을 수 있으며 번호판 이미지는 plate_crop으로 전달한다. 원본 차량 이미지나 전체 영상은 저장하지 않는다. JPEG가 없는 경우에는 NULL이며 관리자는 이미지 없음으로 표시해야 한다.

카메라 설정 JSON 키는 `camera_code`다. 이전 `camera_id` 키는 새 코드에서 인식하지 않으므로 설정 파일을 변경해야 한다. API 경로 형식(`/api/cameras/0/...`)은 그대로지만 OpenAPI 경로 매개변수 이름은 `camera_code`, `/status` 및 `/results` 응답의 식별 키는 `cameraCode`다. 이전의 `cameraId`와 단일 카메라 실행 인자 `--camera-id`를 사용한다면 각각 `cameraCode`, `--camera-code`로 변경한다.

### 백엔드에서 함께 수정해야 하는 부분

팀원이 보내준 `PlateLog` 엔티티에는 현재 `camera_id`와 `camera_code`가 모두 매핑되어 있다. 백엔드의 `ddl-auto: validate`가 켜져 있으므로 이 버전은 DB에 두 컬럼이 모두 있어야 시작할 수 있다. AI는 신규 행에 `camera_code`만 기록하므로 컬럼 추가만으로 서비스까지 정상 동작한다고 단정할 수 없다.

확인한 backend 브랜치 `4d6e5f6` 기준으로 백엔드 담당자가 다음을 함께 수정하고 검증한다. 팀원이 로컬에서 변경했을 수 있으므로 실제 최신 코드와 대조한다.

1. `plates/entity/PlateLog.java`: `camera_id` 필드 매핑을 제거하고 `camera_code` 필드를 유지한다.
2. `plates/admin/service/PlateLogService.java`: 세션 비교와 crop 저장에서 `getCameraId`/`setCameraId` 대신 cameraCode를 사용한다. 기존 코드의 세션 검사는 camera_id만 비교한다.
3. `boarding/BoardingCallService.java`: `coalesce(camera_id,camera_code)` 조회와 결과 키를 camera_code 기준으로 바꾸고 소비 부분을 함께 수정한다.
4. `plates/admin/service/AiPlateImportService.java`: FastAPI `/results`의 `cameraCode`를 읽도록 수정하고 카메라 식별자 설정도 확인한다.
5. `plates/admin/service/PlateRecognitionService.java` 및 이를 소비하는 프론트: 기존 `cameraId` 응답을 `cameraCode`로 바꾸는 변경을 함께 반영한다. 관련 테스트의 이중 필드와 JSON도 수정한다.

반영 순서: DB 백업 후 이 SQL로 camera_code와 crop 컬럼을 준비하고 기존 데이터 충돌을 확인한다. 이후 백엔드와 AI를 조율해 함께 배포·검증한다. 구버전 백엔드가 사용하는 camera_id는 SQL에서 삭제하지 않는다. 백엔드 엔티티에서 매핑을 제거한 뒤 불필요한 기존 컬럼의 삭제 여부는 팀에서 별도 결정한다. 예전 backend가 여전히 두 필드를 매핑하는데 DB에 camera_id가 없다면 이 SQL만으로 validate 오류가 해결되지는 않는다.

기존 컬럼인 recognition_session_id(고유), recognition_type, port_id, voyage_id, voyage_stop_id, original_plate_number, plate_number, detection_confidence, ocr_confidence, status, recognized_at, retry_count, retry_details, error_types, processing_time_ms를 사용한다. retry_details는 재판독 시에만 기록한다. processing_time_ms는 첫 프레임 수신부터 AI 판독 종료까지(트랙 유예/재판독 포함, DB 매칭 제외). 대표 crop과 일반 OCR 신뢰도는 판정된 번호에 해당하는 같은 후보 프레임이다. 재판독 신뢰도는 retry_details에 따로 기록한다.

SUCCESS는 AI 판독 및 예비 DB 매칭 성공을 뜻하며 실제 업무 완료가 아니다. 예약 매칭 예비 결과로 reservation_vehicle_id와 matched_at을 채운다. 백엔드가 이를 재검증하고 입장/승선/하선 처리를 수행한다. MANUAL_REVIEW는 후보 부족, OCR 충돌, 매칭 없음/복수 등이며 error_types에 사유를 남긴다. OCR이 전혀 없거나 사진 인코딩이 실패하면 사진/번호가 없을 수 있다.

## DB 조회 방식과 팀 확인 필요

현재 예비 조회는 `reservation_vehicles`와 `reservations`, `voyage_stops`를 연결한다. 번호와 운항편, 항구·기항지의 조합을 확인하며, 차량 상태는 ENTRY=RESERVED, LOADING=CHECKED_IN, UNLOADING=LOADED로 제한한다. ENTRY/LOADING은 예약의 `boarding_stop_id`, UNLOADING은 `alighting_stop_id`와 현재 기항지를 비교한다. 차량별 `boarding_order`, `alighting_order`는 비교하지 않는다. 예약 상태는 현재 CONFIRMED만 허용한다. PARTIALLY_CANCELLED 처리 기준은 팀 확인 전까지 확정되지 않았으며 현재 제외된다. 대상 0건 또는 복수 건은 수동 검토이다.

AI가 DB에 INSERT하면 백엔드가 어떻게 발견하는지(폴링, 트리거, 이벤트 등), 중복 처리 및 재시도, 행 잠금·최종 검증 규칙은 백엔드 소스 부재로 구현/검증되지 않았다. 백엔드는 기존 초기 데이터도 있으므로 신규 세션만 안전하게 처리하고, SUCCESS와 MANUAL_REVIEW를 구분해야 한다. 기존 데이터에는 예전 테스트 기록이 들어 있다. recognition_session_id는 DB 고유 제약이 있으나 같은 차량의 분리 추적은 별도 사건이 될 수 있다.

백엔드에 요청할 것:
1. 카메라 코드 0=대기장 입구, 1=승선, 2=하선. 각각의 실제 영상 주소를 설정한다.
2. 각 카메라가 현재 사용해야 할 `port_id`, `voyage_id`, `voyage_stop_id`의 실제 유효 조합 및 운항 변경 시 이를 AI에 전달·갱신하는 방법. 이 세 값은 예시를 그대로 쓰지 않는다.
3. PARTIALLY_CANCELLED 예약의 유효 차량 처리 기준, 중복 인식의 처리 규칙.
4. `plate_logs` INSERT를 감지하는 정확한 방법과 SUCCESS/MANUAL_REVIEW의 소비·갱신 및 업무 확정 결과 전달 규약.
5. 번호판 crop 접근 권한·보관 기간·삭제 정책과 DB bytea 보관 동의. HTTP crop API는 현재 인증이 없으므로 외부에 그대로 노출 금지.

## 현재 제한

- 하나의 Python 프로세스에서 카메라별 모델 인스턴스를 로드한다. GPU 추론은 직렬화되며 3~4대 동시 성능·VRAM은 미측정.
- DB 작업은 메모리 큐에서 처리한다. DB 장애/큐 포화 시 화면에 DB_ERROR로 표시하지만 재시도·영구 대기열은 아직 없다. 장애 중 기록이나 프로세스 종료 시 대기 중 기록이 유실될 수 있으므로 운영용으로 사용하지 말 것.
- Raspberry Pi, 실제 재판독 모델, 실제 프로젝트 DB, 백엔드 연동 및 대시보드의 최종 업무 표시는 아직 실측하지 않았다. 안전한 실험 환경에서 먼저 확인할 것.


# RampWay AI 연동 전달 사항

## 역할과 처리 순서

- 카메라별 YOLO 탐지 → 0.5초 간격 일반 OCR → 추적별 OCR 신뢰도 상위 crop 최대 10개 → 상위 2개 번호 비교.
- 후보 2개 미만, 번호 형식 오류, 상위 두 번호 불일치, 두 판독 중 하나라도 OCR 신뢰도 98.5% 미만이면 추가 OCR 없이 MANUAL_REVIEW로 처리한다. 상위 두 판독이 유효하고 일치하며 각각 98.5% 이상일 때만 DB 대조를 진행한다.
- 현재 구현은 추적이 1초 이상 사라지거나 스트림이 끝날 때 판정하므로 차량이 오래 머물면 결과도 늦어진다. 10장을 채울 때까지 기다리는 것은 아니다.
- AI가 운항 범위에서 번호를 예비 조회한다. 한 건이면 SUCCESS, 0건 또는 2건 이상이면 MANUAL_REVIEW. DB 예비 매칭을 최종 입장/승선/하선 확정으로 사용하지 말고 백엔드가 운항 상태와 업무 규칙을 다시 검증해야 한다.
- 숫자·한글 형식 및 OCR 신뢰도는 현장 검증 전이며 2회 일치나 DB 매칭은 정확성을 보장하지 않는다. 임계값을 임의로 정하지 않았다.

## plate_logs SQL 변경

`plate_logs_migration.sql`은 Git에 포함하지 않으며 별도 전달한다. PostgreSQL 18의 기존 `public.plate_logs`만 변경한다. DROP/초기화는 하지 않는다. 새 컬럼:

| 컬럼 | 타입 | 용도 |
|---|---|---|
| camera_id | varchar(50) NULL | 카메라 식별자 |
| plate_crop | bytea NULL | 번호판 crop JPEG만 저장 |
| plate_crop_content_type | varchar(40) NULL | 일반적으로 image/jpeg |

기존 `camera_code`, `image_path`는 삭제하지 않는다. 새 AI 기록에는 camera_id만 쓴다. 기존 camera_code 데이터 이관이 필요한지는 대상 DB를 확인한 뒤 결정한다. `image_path`는 비어 있을 수 있으며 번호판 이미지는 plate_crop으로 전달한다. 원본 차량 이미지나 전체 영상은 저장하지 않는다. JPEG가 없는 경우에는 NULL이며 관리자는 이미지 없음으로 표시해야 한다.

기존 컬럼인 recognition_session_id(고유), recognition_type, port_id, voyage_id, voyage_stop_id, original_plate_number, plate_number, detection_confidence, ocr_confidence, status, recognized_at, retry_count, retry_details, error_types, processing_time_ms를 사용한다. 기존 DB 호환을 위해 신규 retry_count는 0, retry_details는 NULL이다. 과거 기록은 보존한다. processing_time_ms는 첫 프레임 수신부터 AI 판독 종료까지(트랙 유예 포함, DB 매칭 제외). 대표 crop과 일반 OCR 신뢰도는 판정된 번호에 해당하는 같은 후보 프레임이다.

SUCCESS는 AI 판독 및 예비 DB 매칭 성공을 뜻하며 실제 업무 완료가 아니다. 예약 매칭 예비 결과로 reservation_vehicle_id와 matched_at을 채운다. 백엔드가 이를 재검증하고 입장/승선/하선 처리를 수행한다. MANUAL_REVIEW는 후보 부족, OCR 충돌, 매칭 없음/복수 등이며 error_types에 사유를 남긴다. OCR이 전혀 없거나 사진 인코딩이 실패하면 사진/번호가 없을 수 있다.

## DB 조회 방식과 팀 확인 필요

현재 예비 조회는 `reservation_vehicles`와 `reservations`, `voyage_stops`를 연결한다. 번호와 운항편, 항구·기항지의 조합을 확인하며, 차량 상태는 ENTRY=RESERVED, LOADING=CHECKED_IN, UNLOADING=LOADED로 제한한다. ENTRY/LOADING은 예약의 `boarding_stop_id`, UNLOADING은 `alighting_stop_id`와 현재 기항지를 비교한다. 차량별 `boarding_order`, `alighting_order`는 비교하지 않는다. 예약 상태는 현재 CONFIRMED만 허용한다. PARTIALLY_CANCELLED 처리 기준은 팀 확인 전까지 확정되지 않았으며 현재 제외된다. 대상 0건 또는 복수 건은 수동 검토이다.

AI가 DB에 INSERT하면 백엔드가 어떻게 발견하는지(폴링, 트리거, 이벤트 등), 중복 처리 및 재시도, 행 잠금·최종 검증 규칙은 백엔드 소스 부재로 구현/검증되지 않았다. 백엔드는 기존 초기 데이터도 있으므로 신규 세션만 안전하게 처리하고, SUCCESS와 MANUAL_REVIEW를 구분해야 한다. 기존 데이터에는 예전 테스트 기록이 들어 있다. recognition_session_id는 DB 고유 제약이 있으나 같은 차량의 분리 추적은 별도 사건이 될 수 있다.

백엔드에 요청할 것:
1. 카메라 ID 0=ENTRY(대기장 입구), 1=LOADING(승선), 2=UNLOADING(하선). ID와 인식 유형이 다르면 AI 설정을 거부한다. 각각의 실제 영상 주소를 설정한다.
2. 각 카메라가 현재 사용해야 할 `port_id`, `voyage_id`, `voyage_stop_id`의 실제 유효 조합 및 운항 변경 시 이를 AI에 전달·갱신하는 방법. 이 세 값은 예시를 그대로 쓰지 않는다.
3. PARTIALLY_CANCELLED 예약의 유효 차량 처리 기준, 중복 인식의 처리 규칙.
4. `plate_logs` INSERT를 감지하는 정확한 방법과 SUCCESS/MANUAL_REVIEW의 소비·갱신 및 업무 확정 결과 전달 규약.
5. 번호판 crop 접근 권한·보관 기간·삭제 정책과 DB bytea 보관 동의. HTTP crop API는 현재 인증이 없으므로 외부에 그대로 노출 금지.

## 현재 제한

- 하나의 Python 프로세스에서 카메라별 모델 인스턴스를 로드한다. GPU 추론은 직렬화되며 3~4대 동시 성능·VRAM은 미측정.
- DB 작업은 메모리 큐에서 처리한다. DB 장애/큐 포화 시 화면에 DB_ERROR로 표시하지만 재시도·영구 대기열은 아직 없다. 장애 중 기록이나 프로세스 종료 시 대기 중 기록이 유실될 수 있으므로 운영용으로 사용하지 말 것.
- Raspberry Pi, 실제 프로젝트 DB, 백엔드 연동 및 대시보드의 최종 업무 표시는 아직 실측하지 않았다. 안전한 실험 환경에서 먼저 확인할 것.


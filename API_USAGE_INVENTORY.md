# RAMPWAY API 사용 현황

조사 기준은 현재 로컬 소스와 확인 가능한 로컬 호출 기록이다. 운영 배포 주소는 확인되지 않았다. 이 문서는 API 계약의 요약이며 모든 쓰기 요청을 재실행한 결과가 아니다.

## 주소와 상태 표기

- Spring 주소는 `/api`부터 시작하는 경로다. 로컬 개발 기본 서버는 `http://127.0.0.1:8091`, Vue 개발 서버는 `http://127.0.0.1:5174`다. `frontend/src/services/http.js`의 기본 baseURL은 `/api`이고 Vite는 `/api`를 Spring으로 프록시한다. `VITE_API_BASE_URL`과 `RAMPWAY_API_PROXY_TARGET`으로 달라질 수 있다.
- FastAPI 기본 프론트 설정은 `http://localhost:8001` (`VITE_AI_API_BASE_URL`)이다. 원본 영상은 라즈베리파이에서 제공하는 별도 주소이며 실제 장비 IP는 환경 설정에 따른다.
- **호출 확인**은 실제 관찰한 응답이나 화면만 뜻한다. **코드만**은 라우트와 호출부를 확인했으나 해당 요청의 성공을 직접 검증하지 못한 경우다. **실패**는 실제 관찰한 실패이며 인증 거부처럼 의도된 결과는 별도로 표시한다. 표의 기본 상태는 코드만이다.
- 배포 호스트·공개 도메인은 확인하지 못했다. 아래 상대 경로를 배포 URL로 단정하지 않는다. 인증값과 개인정보는 기록하지 않았다.

표에서 쉼표 뒤에 적힌 `/suffix`는 같은 행의 전체 경로에서 마지막 세그먼트를 대체하거나 지정된 식별자 아래에 붙이는 경로다. 각 행의 메서드도 동일하다.

## 실제 확인 기록

| 대상 | 결과 | 해석 |
|---|---|---|
| `GET http://127.0.0.1:8091/api/voyage-stops/6210/whitelist-space` | 이번 무토큰 호출 401 | 인증 거부 정상. 인증된 호출의 200을 이 요청으로 확인한 것은 아니다. |
| `GET http://127.0.0.1:5174/` | 이번 200 | Vue 개발 서버 응답 확인. 개별 API 성공을 의미하지 않는다. |
| `GET http://127.0.0.1:8001/api/ai/health` 및 `/api/ai/models/status` | 이번 연결 실패 | 해당 주소에서 응답을 받지 못했다. FastAPI 라우트 자체의 실패로 단정할 수 없다. |
| 화이트리스트 현황 카드 | 이전 로그인 화면 확인에서 항차 1244, stop 6210~6213의 값 갱신 관찰 | 총 477.24㎡, 우대 47.72㎡, 사용 0㎡, 보호 47.72㎡. 이전 화면 관찰이며 이번에 인증 토큰으로 재호출하지 않았다. |
| `POST /api/reservations/availability` | 이전 시험에서 503 `CAPACITY_POLICY_UNAVAILABLE` | 항차 1244의 차량·여객 입력 등에서 실패했다. 서버의 승객 중량·선박 최대 중량·기타 적재량 설정 요구를 소스에서 확인했으나 실제 런타임 설정은 미확인이다. 최종 예약 생성 성공은 확인하지 않았다. |

## Spring Boot — 차량 배치

권한은 `RampwayApiSecurity`와 `SecurityConfig`의 경로 규칙 기준이다. `VESSEL_MANAGER`도 담당 선박·기항지 범위 검사를 받는다. 관리자 토큰은 Bearer 방식이다.

| 메서드·주소 | 기능 | 주요 요청 → 응답 | 권한 | Vue 호출부 | 상태 |
|---|---|---|---|---|---|
| POST `/api/voyage-stops/{id}/placement-jobs` | 배치 추천 생성 | query `mode=FINAL 또는 VIRTUAL`, `async` → 동기 201 배치 결과, 비동기 202 작업 | VESSEL_MANAGER | `adminVesselScene.js`, `VesselAdminView.vue` | 코드만 |
| GET `/api/placement-jobs/{id}` | 작업 상태 | id → status, errorCode, 요청·완료 시각, 실행 모드 | VESSEL_MANAGER | `adminVesselScene.js` | 코드만 |
| GET `/api/placement-jobs/{id}/result` | 작업 결과 | id → 후보·배치 결과 JSON | VESSEL_MANAGER | `adminVesselScene.js` | 코드만 |
| GET `/api/voyage-stops/{id}/placement-plans` | 버전 목록 | page, size → 페이지 목록 | VESSEL_MANAGER | `adminVesselScene.js` | 코드만 |
| GET `/api/voyage-stops/{id}/placement-scene` | 3D/2.5D 표시 자료 | 선택적 planId → 계획 좌표와 실제 기록 좌표를 구분한 장면 | VESSEL_MANAGER | `adminVesselScene.js`, `VesselDeckPreview.vue` | 코드만 |
| GET `/api/voyage-stops/{id}/placement-input` | 배치 입력 확인 | id → 선박·갑판·예약 차량 입력 JSON | VESSEL_MANAGER | `adminVesselScene.js` | 코드만 |
| GET `/api/placement-plans/{id}` | 배치안 상세 | id → 버전·상태·좌표 등 | VESSEL_MANAGER | `adminVesselScene.js` | 코드만 |
| GET `/api/placement-plans/{id}/unplaced-vehicles` | 미배치 사유 | id → 미배치 차량·사유 | VESSEL_MANAGER | 직접 호출부 미확인 | 코드만 |
| POST `/api/placement-plans` | 수동 초안 생성 | voyageStopId, executionMode, placements → 초안 | VESSEL_MANAGER | `adminVesselScene.js` | 코드만 |
| PATCH `/api/placement-plans/{id}/placements` | 초안 좌표 수정 | revision, placements → 갱신 결과 | VESSEL_MANAGER | `adminVesselScene.js` | 코드만 |
| POST `/api/placement-plans/{id}/validated-revisions` | 검증 후 새 버전 생성 | revision, placements → 새 초안 | VESSEL_MANAGER | `adminVesselScene.js` | 코드만 |
| POST `/api/placement-plans/{id}/revisions` | 버전 생성 | revision, placements → 새 버전 | VESSEL_MANAGER | 직접 호출부 미확인 | 코드만 |
| POST `/api/placement-plans/{id}/validate` | 제약 검증 | revision → 검증 결과 | VESSEL_MANAGER | `adminVesselScene.js` | 코드만 |
| POST `/api/placement-plans/{id}/approve` | 검증된 배치 승인 | revision, 선택적 reason → 승인 상태 | VESSEL_MANAGER | `adminVesselScene.js` | 코드만 |
| POST `/api/placement-plans/{id}/reject` | 배치 반려 | revision, reason → 상태 | VESSEL_MANAGER | 직접 호출부 미확인 | 코드만 |
| POST `/api/placement-jobs/{id}/cancel` | 대기·실행 작업 취소 | id → 작업 상태 | VESSEL_MANAGER | 직접 호출부 미확인 | 코드만 |

placements 항목은 reservationVehicleId, deckId, xMm, yMm, rotationDeg, isFixed, loadingOrder, unloadingOrder를 사용한다. 좌표는 십진수다. Spring의 배치 엔진 설정 기본값은 `v74`이며 이 모드에서는 내부 Java 어댑터를 호출한다. `external` 모드의 `RAMPWAY_PLACEMENT_ENGINE_URL`은 별도 설정이며 배포 주소는 확인하지 못했다.

## Spring Boot — 운항·승하선·현장

| 메서드·주소 | 기능 | 주요 요청 → 응답 | 권한 | Vue 호출부 | 상태 |
|---|---|---|---|---|---|
| GET `/api/admin/voyages/{id}/operations` | 운항 진행 조회 | id → 현재·다음 기항지, 적재 현황 | VESSEL_MANAGER | `adminVesselScene.js` | 코드만 |
| PATCH `/api/admin/voyages/{id}/operations` | 운항 상태 전환 | voyageStopId, action → 운항 상태 | VESSEL_MANAGER | `adminVesselScene.js` | 코드만 |
| PATCH `/api/reservation-vehicles/{id}/load` 및 `/unload` | 차량 선적·하선 완료 | voyageStopId, 필수 Idempotency-Key → 완료 이벤트 | VESSEL_MANAGER | `adminVesselScene.js` | 코드만 |
| PATCH `/api/passengers/{id}/boarding` 및 `/alighting` | 여객 승선·하선 | 기항지 관련 요청 → 처리 결과 | FIELD_MANAGER 또는 VESSEL_MANAGER | 직접 호출부 미확인 | 코드만 |
| GET `/api/passengers/{id}/events` 및 `/api/reservation-vehicles/{id}/events` | 승하선·차량 이력 | id → 이벤트 목록 | FIELD_MANAGER 또는 VESSEL_MANAGER | 직접 호출부 미확인 | 코드만 |
| GET `/api/admin/voyages/{id}/reservations` | 차량 진행·예약 목록 | voyageStopId, queue, page 또는 view=BOOKINGS → 페이지·집계 | FIELD_MANAGER, VESSEL_MANAGER, SUPER_ADMIN | 차량 관리 화면, 관리자 서비스 | 코드만 |
| GET `/api/admin/voyages/{id}/passengers` | 운항 여객 조회 | id·필터 → 여객 목록 | FIELD_MANAGER 또는 VESSEL_MANAGER | 직접 호출부 미확인 | 코드만 |
| PATCH `/api/reservation-vehicles/{id}/check-in` 및 `/weight` | 접수·계근 | 기항지·측정값, Idempotency-Key → 이벤트 | FIELD_MANAGER | 직접 호출부 미확인 | 코드만 |
| POST `/api/reservation-vehicles/{id}/yard-entry`, `/yard-exit`, `/reentry`, `/scale-assignment`, `/scale-release` | 대기장·계근 장비 상태 | 차량 요청, Idempotency-Key → 이벤트 | FIELD_MANAGER | 직접 호출부 미확인 | 코드만 |
| GET `/api/voyage-stops/{id}/yard` 및 `/scales` | 대기장·계근 현황 | id → 현황 | FIELD_MANAGER 또는 SUPER_ADMIN | 직접 호출부 미확인 | 코드만 |
| GET `/api/admin/boarding-stops`, `/api/admin/voyage-stops/{stop}/boarding-calls`, `/api/admin/boarding-notifications` | 승선 호출 조회 | 기항지 → 호출·알림 | FIELD_MANAGER 또는 VESSEL_MANAGER | `boardingCalls.js` | 코드만 |
| POST `/api/admin/voyage-stops/{stop}/boarding-calls` 및 `/{id}/recall`, `/{id}/skip` | 호출 시작·재호출·건너뛰기 | 기항지·호출 ID → 목록 | VESSEL_MANAGER | `boardingCalls.js` | 코드만 |
| POST `/api/admin/voyage-stops/{stop}/boarding-calls/{id}/board` 및 `/no-show` | 현장 승선·미승선 확인 | 기항지·호출 ID → 목록 | FIELD_MANAGER | `boardingCalls.js` | 코드만 |

## Spring Boot — 화이트리스트·예약

| 메서드·주소 | 기능 | 주요 요청 → 응답 | 권한 | Vue 호출부 | 상태 |
|---|---|---|---|---|---|
| GET `/api/voyage-stops/{id}/whitelist-space` | 출항 구간별 논리적 우대 현황 | stop → totalUsableAreaMm2, allocatedAreaMm2, usedAreaMm2, protectedRemainingAreaMm2, releasedUnusedAreaMm2, 비율, released, releasedAt | VESSEL_MANAGER | `adminVesselScene.js`, `VesselAdminView.vue` | 호출 확인, 위 기록 참조 |
| POST `/api/reservations/availability` | 예약 수용량 미리보기 | voyageId, boardingStopId, alightingStopId, passengers, vehicles, vehicleModelId, plateNumber, savedVehicleId → available, segments, failureReason, previewContext | 경로 permitAll. 자격 반영에는 회원/비회원 Bearer 전달 | `booking.js` | 실패 503, 위 기록 참조 |
| POST `/api/reservations/quote` | 운임 견적 | trips, passengerTypes, vehicles → total, legs | 공개 | `booking.js` | 코드만 |
| POST `/api/reservations` | 최종 예약 생성 | leg, booker, passengers, vehicles, previewId → id, reservationNumber, reservationStatus, totalAmount, expiresAt | 고객 범위 검사, 회원 또는 예약 생성용 비회원 세션 | `booking.js` | 코드만, 성공 미확인 |
| POST `/api/reservations/round-trip` | 왕복 예약 | outbound, inbound → roundTripRootId, 각 예약 | 고객 범위 검사 | `booking.js` | 코드만 |
| POST `/api/booking/vehicle-lookup` | 등록 차량 조회 | plateNumber → matched, 모델·운임 분류 | 경로 공개, 프론트는 고객 Bearer 전달 | `booking.js` | 코드만 |
| POST `/api/auth/guest/challenges`, `/resend`, `/verify` | 비회원 이메일 인증 | email, purpose 또는 challengeId, code → 인증 결과·세션 | 공개 | `booking.js`, `reservations.js` | 코드만 |
| GET `/api/reservations` 및 `/api/reservations/{id}`, `/{id}/passengers`, `/{id}/vehicles` | 본인 예약·여객·차량 조회 | id·페이지 → 예약 상세 | 목록 USER, 상세는 고객 범위 검사 | `reservations.js` | 코드만 |
| POST `/api/admin/onsite-reservations/availability` | 현장 예약 사전 판단 | Booking → Quote | FIELD_MANAGER | 호출부 미확인 | 코드만 |
| POST `/api/admin/onsite-reservations` | 현장 예약 생성 | Booking, Idempotency-Key → 예약 | FIELD_MANAGER | 호출부 미확인 | 코드만 |

고객 차량 예약 화면은 availability 응답의 previewContext를 전달해 배치 미리보기를 요청하고 previewId를 최종 예약에 포함한다. 이 미리보기 경로의 확인 사항은 아래와 같다. 우대 면적은 논리적 할당량이며 고정 갑판 구역이 아니다.

## AI FastAPI 및 영상

| 메서드·주소 | 기능 | 주요 요청 → 응답 | 인증 | 호출부 | 상태 |
|---|---|---|---|---|---|
| GET `/api/ai/health` | AI 상태 | 없음 → status, scope | 코드상 없음 | 직접 Vue 호출 미확인 | 실패, 8001 연결 실패 |
| GET `/api/ai/models/status` | 모델 상태 | 없음 → models 상태 | 코드상 없음 | 직접 Vue 호출 미확인 | 실패, 8001 연결 실패 |
| POST `/api/ai/plates/recognize` | 이미지 번호판 인식 | JPEG/PNG 본문, 최대 10MB → 인식 결과 | 코드상 없음 | 직접 호출 미확인 | 코드만 |
| POST `/api/cameras/{camera_id}/on`, `/off` | 카메라 시작·중지 | camera_id → 상태 | FastAPI 코드상 인증 없음 | `adminPlateLogs.js`, `LivePlatePanel.vue` | 코드만 |
| POST `/api/cameras/{camera_id}/recognition/start`, `/stop` | 인식 시작·중지 | camera_id → 상태 | FastAPI 코드상 인증 없음 | `adminPlateLogs.js`, `LivePlatePanel.vue` | 코드만 |
| GET `/api/cameras/{camera_id}/status`, `/results`, `/overlay` | 카메라 상태·결과·오버레이 | camera_id → 상태·인식 스냅샷·표시 정보 | 코드상 없음 | `adminPlateLogs.js`의 status·results, overlay 호출부 미확인 | 코드만 |
| GET `/api/cameras/{camera_id}/stream` | MJPEG 영상 | camera_id → multipart 영상, 준비되지 않으면 503 | 코드상 없음 | `adminPlateLogs.js`, `LivePlatePanel.vue` | 코드만 |
| GET `/api/cameras/{camera_id}/tracks/{track_id}/crop` 및 `/results/{session_id}/crop` | 번호판 이미지 | 식별자 → JPEG | AI_INTERNAL_KEY Bearer, 미설정 시 503 | Spring `AiPlateImportService.java` 경유 | 코드만 |
| POST `/api/ai/plates/retry` | 이미지 재판독 | JPEG → 판독 결과 기대 | 미확인 | `adminPlateLogs.js` | 프론트 호출 코드만, `ai/app.py`에서 라우트 미확인 |
| POST `/api/ai/placement/recommend` | 예약 배치 미리보기 | mode=PREVIEW, voyageId, 승하선 stop ID, vehicles, previewContext → available, previewId 기대 | 프론트 직접 호출에는 인증 헤더 없음 | `booking.js` | 프론트 호출 코드만, `ai/app.py`에서 라우트 미확인 |
| POST `/api/ai/placement/{operation}` | 외부 배치 엔진 연동 | recommend, validate, validate-manual → JSON | 설정된 경우 서버 Bearer | Spring `PlacementEngineClient.java` 경유 | 외부 연동 코드만, 실제 대상 미확인 |

Spring의 카메라 경로 권한 규칙은 FastAPI에 직접 보낸 요청에 적용되지 않는다. Vue 카메라 서비스는 FastAPI의 절대 URL을 사용한다. 프론트 예약 미리보기 역시 같은 AI origin에 요청하지만 현재 `ai/app.py`에서 배치 추천 라우트를 찾지 못했다. 외부 서버가 따로 있는지는 확인하지 못했다.

### 라즈베리파이 원본 영상

| 메서드·주소 | 기능 | 요청 → 응답 | 인증 | 호출부 | 상태 |
|---|---|---|---|---|---|
| GET `http://{라즈베리파이 주소}:{포트}/video` | 원본 MJPEG | 없음 → multipart 영상 | `camera_server.py`에 인증 검사 없음 | FastAPI 카메라 source, 프론트 원본 영상 설정 | 코드만 |
| GET 같은 서버 `/health` | 장비 상태 | 없음 → 카메라 상태 | 코드상 없음 | 직접 Vue 호출 미확인 | 코드만 |
| GET 같은 서버 `/` | 비교 시험 HTML | 없음 → 영상 페이지 | 코드상 없음 | 직접 Vue 호출 미확인 | 코드만 |

소스의 기본 예시 source는 `http://192.168.10.251:8000/video`다. 이는 실제 장비 연결을 확인한 주소가 아니다. `RAMPWAY_CAMERA_SOURCE`, 카메라 설정 파일 또는 실행 옵션이 우선하며 프론트 원본 주소는 `VITE_CAMERA_0_URL` 등이나 화면 설정을 사용한다.

## Spring Boot — 번호판 관리

| 메서드·주소 | 기능 | 주요 요청 → 응답 | 권한 | Vue 호출부 | 상태 |
|---|---|---|---|---|---|
| GET `/api/admin/plate-logs` | 인식 이력 | voyageStopId, recognitionType, page, size → 페이지 | FIELD_MANAGER, VESSEL_MANAGER, SUPER_ADMIN | `adminPlateLogs.js`, `LivePlatePanel.vue` | 코드만 |
| POST `/api/admin/plate-logs/ai-import` | AI 인식 결과 반영 | 인식 입력 → 저장 결과 | FIELD_MANAGER, VESSEL_MANAGER, SUPER_ADMIN | `adminPlateLogs.js` | 코드만 |
| GET `/api/admin/plate-logs/{id}/crop` | 저장 이미지 | id → 이미지 | FIELD_MANAGER, VESSEL_MANAGER, SUPER_ADMIN | `adminPlateLogs.js` | 코드만 |
| GET `/api/admin/plate-logs/live-crop/{track}` 및 `/session-crop/{session}` | 실시간·세션 이미지 | voyageStopId, cameraId → JPEG | FIELD_MANAGER, VESSEL_MANAGER, SUPER_ADMIN | `adminPlateLogs.js` | 코드만 |
| PATCH `/api/admin/plate-logs/{id}/correction` 및 `/match` | 번호판 정정·예약 매칭 | 정정 사유 또는 reservationVehicleId → 결과 | FIELD_MANAGER, VESSEL_MANAGER, SUPER_ADMIN | 직접 호출부 미확인 | 코드만 |

번호판 관리자 경로는 두 보안 체인 중 앞선 RampwayApiSecurity의 공통 matcher가 먼저 적용된다. 서비스의 담당 범위 검사도 적용될 수 있다. 뒤쪽 SecurityConfig의 개별 규칙만으로 권한을 판단하면 달라질 수 있다.

## 기타 주요 프론트 호출

| 메서드·주소 | 기능 | 주요 요청 → 응답 | 권한 | Vue 서비스 | 상태 |
|---|---|---|---|---|---|
| GET `/api/voyages`, `/api/voyages/{id}/stops`, `/segments`, `/availability` | 운항·기항지·구간 조회 | 검색·페이지·승하선 ID → 목록·수용량 | 공개 | `booking.js`, `catalogs.js`, `voyageDetails.js` | 코드만 |
| GET `/api/ports`, `/api/vessels`, `/api/vehicle-models`, `/api/fares` | 기준 데이터 | page → 목록 | 공개 | `catalogs.js` | 코드만 |
| POST `/api/auth/login`, `/api/auth/signup` | 로그인·가입 | 계정 입력 → 세션 또는 가입 결과 | 공개 | 인증 화면·`auth.js` | 코드만 |
| GET `/api/admin/dashboard/summary`, `/api/admin/dashboard/voyages` | 관리자 대시보드 | 날짜·페이지 → 집계 | FIELD_MANAGER, VESSEL_MANAGER, SUPER_ADMIN | `adminDashboard.js` | 코드만 |
| POST `/api/reservations/{id}/payments`, `/api/payments/{id}/confirm` | 결제 준비·확인 | 결제 방식·확인 데이터 → 결제 상태 | 고객 범위 검사 | `bookingPayment.js` | 코드만 |

## 소스 근거와 한계

- 라우트는 `backend-fin/src/main/java/com/project/rampway`의 Controller, 권한은 `security/RampwayApiSecurity.java`와 `security/SecurityConfig.java`, 요청은 각 DTO와 서비스 record를 대조했다.
- FastAPI는 `ai/app.py`, 원본 카메라는 `ai/raspberry_pi/camera_server.py`를 확인했다. 프론트 서비스 경로는 `frontend/src/services` 기준이다.
- 표는 주요 운영 흐름 중심이다. 호출부가 확인되지 않은 항목은 코드만으로 표시했다. 직접 호출하지 않은 승인·예약·승하선 등 쓰기 API의 성공 여부는 확인할 수 없다. AI 직접 호출 경로의 배포 구성도 미확인이다.
- 이번 조사에서 DB 변경, 코드 수정, Git 작업, 쓰기 API 호출은 수행하지 않았다.

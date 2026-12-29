# V7.4 화면·검증 값 조사

2026-12-29 rampway DB를 읽기 전용으로 조회했다. DB 설정은 실측 인증을 뜻하지 않는다. 아래 값은 배치 화면과 안전 검증에 관련된 값이다. 개별 메시의 장식·재질 치수는 물리 제원이 아니다.

| 항목 | 현재 값 | 파일·변수 | 출처 | 사용 목적 | DB 연동 |
|---|---|---|---|---|---|
| 선체 | 56,470 × 13,500 × 3,000 mm | vessels, sceneDimensions | DB ID 1, 3–6 | 외형, 깊이 | 예 |
| 갑판 | 50,200 × 12,800 mm, 높이 4,500 mm | vessel_decks, sceneDimensions | DB | 형상·표시 | 예 |
| 구형 미리보기 갑판 | 38,670 × 12,175 mm, 선수/선미 각 19,335 mm | vesselDeckModels FERRY_CONFIG | 하드코딩 기본값 | DB 없는 구형 미리보기 | 아니오 |
| 갑판 경계·장애물 | X -6,400~6,400, Z 0~50,200 mm, 케이싱 X ±800, Z 42,900~49,900 mm | layout_data.boundary, obstacles | DB | 형상·표시 | 예 |
| 주차 경계 | X ±5,800, Z 6,600~49,600 mm | layout_data.parking_boundary, V74PlacementAdapter | DB 및 엔진 인증 계약 | 검증 | DB와 계약 대조 |
| 높이 제한 | Z 30,120~50,200 mm 3,000 mm, 선수 4,500 mm | layout_data.height_zones, HeightZoneProfile, revalidateBoardingProof | DB 및 인증 계약 | 표시·검증 | 부분, 검증 상수도 존재 |
| 램프 위치 | X 0, Z 0 mm | layout_data.ramps BOW_RAMP, deckRampGeometry | DB | gate 위치·표시 | 예 |
| 램프 폭·길이·경사 | ID 1·3 폭 5,800 mm, 길이 4,600 mm, 경사 미등록 | layout_data.ramps, deckRampGeometry | DB | 표시·gate 교차 검증 | 예. 미등록 시 램프 표시·연결 거부 |
| 물리 허용하중 | DB 미등록 | RampGeometryValidation max_load_kg | 미확인 | 물리 검증 | 등록 필요 |
| 가상 gate | 중심 기준 X -5,800~5,800 mm, Z 0; API X 600~12,200 | FreeSpaceAccess.Gate.defaultGate, StowageEngineService | 엔진 가상 계약 | 경로 검증 | DB 실측 폭과 별개 |
| 경로 | API 차량별 waypoints, X 횡방향·Y 선수부터 종방향 mm | revalidateBoardingProof, placementRevisionCoordinates | 저장 proof | 이동·재검증 | 계획 JSON |
| 차량 제원·중량 | lengthMm/widthMm/heightMm, actualWeightKg kg | sceneVehicles, vehicleModelDefinitions, PlacementInputService | 예약·계근 API | 검증·표시 | 예 |
| 차량 외형 | 바닥 중앙, X 전방, 모델 0.8배 표시, 점유 1배 | VEHICLE_MODEL_CONFIG, VEHICLE_DISPLAY_SCALE | 화면 상수 | 표시 | 아니오 |
| 차량·벽 간격 | 600 mm, 수치 허용오차 1e-6 | vesselPlacement, boardingOccupancy, FreeSpaceVerifier | 안전 계약 상수 | 화면 검증·엔진 검증 | DB clearance와 별도 계약 |
| 케이싱 안전구역 | X ±1,400, Z 41,900~50,200 mm | layout_data.obstacles.exclusion_zone, revalidateBoardingProof | DB 및 프론트 재검증 상수 | 검증·표시 | 부분, 인증 형상과 일치 확인 필요 |
| 이동 시간 | 거리 m × 350 ms, 2,400~9,000 ms, 기록 미리보기 1/4 | VesselDeckPreview.animateVehicleAlongRoute | 화면 상수 | 표시 | 아니오 |
| 보간 | 구간 거리 기반 cubic ease-in/out | VesselDeckPreview.animateVehicleAlongRoute | 화면 상수 | 표시 | 아니오 |
| 램프 개폐 시간 | 2,400 ms, 폐쇄 0.46π rad | VesselDeckPreview.animateRamp, vesselDeckModels | 화면 상수 | 표시 | 아니오 |
| 차량 중량 색상 | actualWeightKg 기반 | vesselDeckModels.updateVehicleWeight | API 중량과 화면 색상표 | 표시 | 중량만 연동 |
| 구형 배치 슬롯 | 6열 × 5행, 기본 갑판 치수 | vesselPlacement DECK_SLOT_COLS/ROWS, FERRY_CONFIG | 구형 화면 상수 | 미리보기 배치 보조 | 실제 API 계획 좌표 대체 금지 |

ID 1·3의 폭·길이는 이번 SQL로 등록했다. 경사·허용하중·물리 인증은 미등록이다. 물리 도면과 실측·검사 자료가 필요하다. DB 폭 등록 시 화면과 경로의 gate 교차 검사를 우선 적용한다. 물리 검증 여부는 별도이며 기본값을 인증값으로 저장하지 않는다.

계획 28은 기항지 621, revision 1, BOARD 24건과 UNLOAD 24건이다. 계획 29는 기항지 622, revision 1, BOARD 1885·1886 각 1건과 기항지 623 UNLOAD 18건이다. 두 계획 모두 이벤트 verified=true를 DB에서 확인했다. 사용자가 본 실패 요청의 계획·차량 ID와 실제 브라우저 응답은 별도 확인이 필요하다.

## DB 값과 별도인 검증 상수

프론트 재검증은 DB layout_data의 주차 경계·높이 구역·케이싱 제외 영역을 읽고 STERN_40 인증 계약과 대조한다. 값이 누락되거나 인증 계약과 다르면 재생을 거부한다. 600 mm는 DB clearance와 대조하며 점유 검증에도 동일 기준을 적용한다. vesselPlacement.js의 FERRY_CONFIG.minimumVehicleGapMm도 600 mm를 사용한다. DB clearance 값으로 직접 대체하지 않는다. 향후 범용 선박 지원에는 서버가 제공하는 버전별 검증 계약을 단일 원본으로 연결할 필요가 있다.

placementRevisionCoordinates.js의 6,400 mm는 API 횡축 원점 변환 계약이다. verifiedTransitRoute.js의 구형 변환은 중앙 원점을 전제한다. 운영 승선은 저장 proof를 재검증한 뒤 sceneDimensions의 좌표 변환을 사용한다. 단위 변환은 1,000 mm/m와 1,000,000 mm²/m²이다. 차량 모델의 바퀴 면 분할 8, 원통 12와 외형 비율은 vehicleModelDefinitions.js의 표시 설정이다.

현재 Chrome의 열린 화면은 항차 125 / 기항지 623이며 저장 계획이 없는 종료 화면이었다. 오류 발생 당시 HTTP 응답이나 차량 ID는 확보하지 못했다. 위 계획 28·29는 DB의 최근 승인 기록을 기준으로 확인한 예시다.

## 램프 제원 적용 후 확인 사항

- DB의 BOW_RAMP 폭·길이·위치를 API layoutData.ramps에서 읽는다. 프론트는 등록되지 않은 폭·길이로 램프를 만들지 않는다. 경사가 없으면 평면 도식으로 표시하며 물리 인증으로 취급하지 않는다.
- 엔진의 기본 가상 gate는 중심 기준 -5,800~5,800 mm로 폭 11,600 mm이다. 등록 램프 폭 5,800 mm와 별개다. 경계 교차 시 차량 외곽이 등록 폭 밖이면 승인·램프 연결 검증에서 거부한다. 엔진 내부 탐색 gate 자체는 변경하지 않았다.
- 실제 운항에는 physical_verified, slope_deg, max_load_kg 등 별도 물리 검증이 필요하다. 폭·길이 저장만으로 실제 램프가 인증되지는 않는다.
- FERRY_CONFIG의 구형 미리보기 치수, 차량 표시 배율·색상, 카메라 및 애니메이션 시간은 화면 설정이다. revalidateBoardingProof의 600 mm, 높이 및 케이싱 수치는 STERN_40 인증 계약과 대조하는 안전 상수이며 범용 선박 실측값으로 대체할 수 없다.

탑뷰는 cameraViewPreset.js에서 선수 +X가 화면 오른쪽이 되도록 고정한다. DB·배치·경로 좌표는 변경하지 않는다. 구역 표시는 갑판 평면 텍스처이며 차량번호는 선택 정보 패널에 표시한다.

// RAMPWAY 차량 3D 모델 정의
// 차량 29종의 외형 구성, DB 모델 매핑 및 차량 제원 변환을 관리한다.
// 실제 Three.js 객체 생성은 vehicleFactory.js에서 담당한다.

// 1. 차량 모델 공통 설정
export const VEHICLE_MODEL_CONFIG = Object.freeze({
  millimetersPerMeter: 1000, // DB의 mm 단위를 Three.js의 m 단위로 변환
  origin: 'BOTTOM_CENTER', // 차량 바닥면 중앙을 모델의 기준점으로 사용
  forwardAxis: 'POSITIVE_X', // 차량 전방은 X축의 양수 방향
  lengthAxis: 'X', // 차량 전장
  heightAxis: 'Y', // 차량 전고
  widthAxis: 'Z', // 차량 전폭
  wheelSegments: 8, // 타이어의 원통형 면 분할 수
  cylinderSegments: 12, // 일반 원통형 부품의 면 분할 수
  fallbackModelKey: 'generic_equipment', // 차량 외형 미확인 시 대체 모델
});

// 2. 차량 공통 부품 색상
// 차량 몸체는 기본적으로 흰색이며, 운영 화면에서는 실측 중량에 따라 변경한다.
// 타이어, 유리창, 램프 등은 중량과 관계없이 고유 색상을 유지한다.
export const VEHICLE_PART_COLORS = Object.freeze({
  body: 0xffffff, // 차량 몸체
  window: 0x334155, // 차량 유리창
  tire: 0x1f2937, // 타이어
  wheelHub: 0x94a3b8, // 휠 중심부
  chassis: 0x374151, // 차량 하부 프레임
  bumper: 0x475569, // 범퍼
  headlight: 0xfff4cc, // 전조등
  tailLight: 0xb91c1c, // 후미등
  seat: 0x1f2937, // 좌석
  handle: 0x334155, // 손잡이 및 핸들
  track: 0x1f2937, // 굴삭기 무한궤도
  hydraulicRod: 0xcbd5e1, // 유압 실린더
});

// 3. 차량 외형 생성 유형
// 유사한 외형의 차량은 동일한 Geometry 생성 함수를 재사용한다.
// 차량별 세부 구성 비율은 VEHICLE_MODEL_DEFINITIONS에서 관리한다.
export const VEHICLE_GEOMETRY_TYPES = Object.freeze({
  BICYCLE: 'BICYCLE',
  SCOOTER: 'SCOOTER',
  MOTORCYCLE: 'MOTORCYCLE',
  ATV: 'ATV',
  WALKING_TRACTOR: 'WALKING_TRACTOR',
  WALKING_TRACTOR_TRAILER: 'WALKING_TRACTOR_TRAILER',
  TRACTOR: 'TRACTOR',
  CAR: 'CAR',
  VAN: 'VAN',
  PICKUP: 'PICKUP',
  BUS: 'BUS',
  TRUCK: 'TRUCK',
  CAMPER: 'CAMPER',
  EXCAVATOR: 'EXCAVATOR',
  EQUIPMENT_BOX: 'EQUIPMENT_BOX',
  MIXER_TRUCK: 'MIXER_TRUCK',
  CONCRETE_PUMP_TRUCK: 'CONCRETE_PUMP_TRUCK',
  DUMP_TRUCK: 'DUMP_TRUCK',
  SEMI_TRAILER: 'SEMI_TRAILER',
  TANKER_TRUCK: 'TANKER_TRUCK',
  SERVICE: 'SERVICE',
});

// 4. 차량 모델 정의 생성
// 모든 차량 모델이 동일한 데이터 구조를 사용하도록 한다.
// Object.freeze()를 사용하여 공통 모델 정의가 실행 중 변경되는 것을 방지한다.
//
// key: 차량 3D 모델의 고유 식별자
// label: 관리자 화면에 표시할 차량명
// geometryType: 차량 외형을 생성하는 방식
// shape: 차량 부품의 상대적인 구성 비율
function defineVehicleModel({
  key,
  label,
  geometryType,
  shape = {},
}) {
  return Object.freeze({
    key,
    label,
    geometryType,
    shape: Object.freeze({
      ...shape,

      // 차축 위치 배열도 별도로 보호하여 원본 데이터 변경을 방지한다.
      ...(Array.isArray(shape.axlePositions)
        ? {
            axlePositions: Object.freeze([
              ...shape.axlePositions,
            ]),
          }
        : {}),
    }),
  });
}

// 5. 차량 모델 29종 정의
//
// 공통 구성 비율 설명
// axlePositions: 차량 전장 대비 차축의 상대 위치
//   -0.5는 차량 후방 끝, 0은 중앙, 0.5는 차량 전방 끝이다.
// wheelDiameterRatio: 차량 전고 대비 타이어 지름 비율
// wheelWidthRatio: 차량 전폭 대비 타이어 너비 비율
// bodyHeightRatio: 차량 전고 대비 기본 몸체 높이 비율
// cabinLengthRatio: 차량 전장 대비 운전석 길이 비율
// cabinHeightRatio: 차량 전고 대비 운전석 구성 높이 비율
// cargoLengthRatio: 차량 전장 대비 적재함 길이 비율
// cargoHeightRatio: 차량 전고 대비 적재함 높이 비율
// windowCount: 차량 한쪽 측면에 표시할 창문 개수
//
// 아래 비율은 경량 3D 모델 제작을 위한 시각화용 값이다.
// 실제 차량 제원, 축간거리, 축하중 및 선박 안전 검증에는 사용하지 않는다.
export const VEHICLE_MODEL_DEFINITIONS = Object.freeze({
  ambulance: defineVehicleModel({
    key: 'ambulance', label: '응급차', geometryType: VEHICLE_GEOMETRY_TYPES.SERVICE,
    shape: { service: 'ambulance', axlePositions: [-0.33, 0.33], wheelDiameterRatio: 0.28, wheelWidthRatio: 0.13 },
  }),
  police_car: defineVehicleModel({
    key: 'police_car', label: '경찰차', geometryType: VEHICLE_GEOMETRY_TYPES.SERVICE,
    shape: { service: 'police', axlePositions: [-0.32, 0.32], wheelDiameterRatio: 0.38, wheelWidthRatio: 0.12,
      bodyHeightRatio: 0.42, cabinLengthRatio: 0.48, cabinHeightRatio: 0.38, windowCount: 2 },
  }),
  postal_van: defineVehicleModel({
    key: 'postal_van', label: '우체국 차량', geometryType: VEHICLE_GEOMETRY_TYPES.SERVICE,
    shape: { service: 'postal', axlePositions: [-0.33, 0.33], wheelDiameterRatio: 0.28, wheelWidthRatio: 0.13 },
  }),
  parcel_truck: defineVehicleModel({
    key: 'parcel_truck', label: '택배 차량', geometryType: VEHICLE_GEOMETRY_TYPES.SERVICE,
    shape: { service: 'parcel', axlePositions: [-0.33, 0.33], wheelDiameterRatio: 0.30, wheelWidthRatio: 0.13,
      cabinLengthRatio: 0.30, cabinHeightRatio: 0.68, cargoLengthRatio: 0.67, cargoHeightRatio: 0.68 },
  }),
  // 01. 자전거
  // 앞뒤 바퀴, 삼각형 프레임, 안장 및 핸들로 구성한다.
  bicycle: defineVehicleModel({
    key: 'bicycle',
    label: '자전거',
    geometryType: VEHICLE_GEOMETRY_TYPES.BICYCLE,
    shape: {
      axlePositions: [-0.35, 0.35],
      wheelDiameterRatio: 0.58,
      wheelWidthRatio: 0.10,
      frameThicknessRatio: 0.035, // 전고 대비 프레임 두께
      seatHeightRatio: 0.82, // 안장의 상대 높이
      handleHeightRatio: 0.95, // 핸들의 상대 높이
    },
  }),

  // 02. 스쿠터
  // 낮은 몸체, 발판, 좌석 및 전방 핸들을 표현한다.
  scooter: defineVehicleModel({
    key: 'scooter',
    label: '스쿠터',
    geometryType: VEHICLE_GEOMETRY_TYPES.SCOOTER,
    shape: {
      axlePositions: [-0.34, 0.34],
      wheelDiameterRatio: 0.32,
      wheelWidthRatio: 0.24,
      bodyHeightRatio: 0.48,
      seatHeightRatio: 0.68,
      handleHeightRatio: 0.95,
    },
  }),

  // 03. 오토바이
  // 스쿠터보다 큰 타이어와 엔진 몸체를 사용한다.
  motorcycle: defineVehicleModel({
    key: 'motorcycle',
    label: '오토바이',
    geometryType: VEHICLE_GEOMETRY_TYPES.MOTORCYCLE,
    shape: {
      axlePositions: [-0.35, 0.35],
      wheelDiameterRatio: 0.42,
      wheelWidthRatio: 0.24,
      bodyHeightRatio: 0.43,
      seatHeightRatio: 0.70,
      handleHeightRatio: 0.95,
    },
  }),

  // 04. 사륜 오토바이
  // 앞뒤 차축에 각각 두 개의 바퀴를 배치한다.
  atv: defineVehicleModel({
    key: 'atv',
    label: '사륜 오토바이',
    geometryType: VEHICLE_GEOMETRY_TYPES.ATV,
    shape: {
      axlePositions: [-0.31, 0.31],
      wheelDiameterRatio: 0.46,
      wheelWidthRatio: 0.23,
      bodyHeightRatio: 0.35,
      seatHeightRatio: 0.75,
      handleHeightRatio: 0.95,
    },
  }),

  // 05. 경운기 본체
  // 엔진 본체, 좌우 바퀴 및 후방 조작 손잡이로 구성한다.
  walking_tractor: defineVehicleModel({
    key: 'walking_tractor',
    label: '경운기 본체',
    geometryType: VEHICLE_GEOMETRY_TYPES.WALKING_TRACTOR,
    shape: {
      axlePositions: [0.12],
      wheelDiameterRatio: 0.52,
      wheelWidthRatio: 0.24,
      engineLengthRatio: 0.36,
      engineHeightRatio: 0.38,
      handleLengthRatio: 0.65,
    },
  }),

  // 06. 경운기 + 적재함
  // 경운기 본체와 후방 적재함을 연결한 형태로 생성한다.
  walking_tractor_trailer: defineVehicleModel({
    key: 'walking_tractor_trailer',
    label: '경운기 + 적재함',
    geometryType: VEHICLE_GEOMETRY_TYPES.WALKING_TRACTOR_TRAILER,
    shape: {
      axlePositions: [-0.28, 0.30],
      wheelDiameterRatio: 0.40,
      wheelWidthRatio: 0.22,
      engineLengthRatio: 0.22,
      cargoLengthRatio: 0.48,
      cargoHeightRatio: 0.28,
    },
  }),

  // 07. 농업용 트랙터
  // 후방 바퀴를 전방 바퀴보다 크게 생성하여 트랙터 외형을 구분한다.
  tractor: defineVehicleModel({
    key: 'tractor',
    label: '농업용 트랙터',
    geometryType: VEHICLE_GEOMETRY_TYPES.TRACTOR,
    shape: {
      axlePositions: [-0.28, 0.30],
      rearWheelDiameterRatio: 0.57,
      frontWheelDiameterRatio: 0.35,
      wheelWidthRatio: 0.22,
      cabinLengthRatio: 0.36,
      cabinHeightRatio: 0.43,
      engineLengthRatio: 0.42,
      hasCabin: true,
    },
  }),

  // 08. 경차
  // 짧은 차체와 상대적으로 넓은 실내 공간을 표현한다.
  compact_car: defineVehicleModel({
    key: 'compact_car',
    label: '경차',
    geometryType: VEHICLE_GEOMETRY_TYPES.CAR,
    shape: {
      axlePositions: [-0.32, 0.32],
      wheelDiameterRatio: 0.34,
      wheelWidthRatio: 0.12,
      bodyHeightRatio: 0.40,
      cabinLengthRatio: 0.65,
      cabinHeightRatio: 0.43,
      windowCount: 2,
    },
  }),

  // 09. 경형 승합차
  // 짧은 보닛과 박스 형태의 승객 공간을 표현한다.
  micro_van: defineVehicleModel({
    key: 'micro_van',
    label: '경형 승합차',
    geometryType: VEHICLE_GEOMETRY_TYPES.VAN,
    shape: {
      axlePositions: [-0.33, 0.33],
      wheelDiameterRatio: 0.27,
      wheelWidthRatio: 0.12,
      bodyHeightRatio: 0.78,
      windowCount: 2,
      hoodLengthRatio: 0.08,
    },
  }),

  // 10. 경형 화물차
  // 소형 운전석과 개방형 적재함으로 구성한다.
  micro_truck: defineVehicleModel({
    key: 'micro_truck',
    label: '경형 화물차',
    geometryType: VEHICLE_GEOMETRY_TYPES.TRUCK,
    shape: {
      axlePositions: [-0.31, 0.33],
      wheelDiameterRatio: 0.30,
      wheelWidthRatio: 0.13,
      cabinLengthRatio: 0.35,
      cabinHeightRatio: 0.68,
      cargoLengthRatio: 0.58,
      cargoHeightRatio: 0.22,
      openCargoBed: true,
    },
  }),

  // 11. 세단
  // 보닛, 승객 공간, 후방 트렁크가 구분되는 승용차 형태이다.
  sedan: defineVehicleModel({
    key: 'sedan',
    label: '세단',
    geometryType: VEHICLE_GEOMETRY_TYPES.CAR,
    shape: {
      axlePositions: [-0.32, 0.32],
      wheelDiameterRatio: 0.38,
      wheelWidthRatio: 0.12,
      bodyHeightRatio: 0.42,
      cabinLengthRatio: 0.48,
      cabinHeightRatio: 0.38,
      windowCount: 2,
    },
  }),

  // 12. SUV / RV
  // 세단보다 긴 실내 공간과 높은 차체를 표현한다.
  suv: defineVehicleModel({
    key: 'suv',
    label: 'SUV / RV',
    geometryType: VEHICLE_GEOMETRY_TYPES.CAR,
    shape: {
      axlePositions: [-0.32, 0.32],
      wheelDiameterRatio: 0.37,
      wheelWidthRatio: 0.14,
      bodyHeightRatio: 0.43,
      cabinLengthRatio: 0.64,
      cabinHeightRatio: 0.40,
      windowCount: 3,
    },
  }),

  // 13. 픽업트럭
  // 승용차 형태의 운전석과 후방 개방형 적재함을 표현한다.
  pickup: defineVehicleModel({
    key: 'pickup',
    label: '픽업트럭',
    geometryType: VEHICLE_GEOMETRY_TYPES.PICKUP,
    shape: {
      axlePositions: [-0.32, 0.32],
      wheelDiameterRatio: 0.37,
      wheelWidthRatio: 0.14,
      cabinLengthRatio: 0.44,
      cabinHeightRatio: 0.47,
      cargoLengthRatio: 0.38,
      cargoHeightRatio: 0.20,
      openCargoBed: true,
    },
  }),

  // 14. 승합차 12인승 이하
  van_12: defineVehicleModel({
    key: 'van_12',
    label: '승합차 12인승 이하',
    geometryType: VEHICLE_GEOMETRY_TYPES.VAN,
    shape: {
      axlePositions: [-0.34, 0.34],
      wheelDiameterRatio: 0.28,
      wheelWidthRatio: 0.13,
      bodyHeightRatio: 0.79,
      windowCount: 3,
      hoodLengthRatio: 0.12,
    },
  }),

  // 15. 승합차 15인승
  // 12인승 모델과 생성 방식을 공유하고 측면 창문 구성을 다르게 한다.
  van_15: defineVehicleModel({
    key: 'van_15',
    label: '승합차 15인승',
    geometryType: VEHICLE_GEOMETRY_TYPES.VAN,
    shape: {
      axlePositions: [-0.34, 0.34],
      wheelDiameterRatio: 0.27,
      wheelWidthRatio: 0.13,
      bodyHeightRatio: 0.81,
      windowCount: 4,
      hoodLengthRatio: 0.10,
    },
  }),

  // 16. 미니버스 25인승
  minibus_25: defineVehicleModel({
    key: 'minibus_25',
    label: '미니버스 25인승',
    geometryType: VEHICLE_GEOMETRY_TYPES.BUS,
    shape: {
      axlePositions: [-0.34, 0.34],
      wheelDiameterRatio: 0.26,
      wheelWidthRatio: 0.14,
      bodyHeightRatio: 0.84,
      windowCount: 5,
    },
  }),

  // 17. 대형 버스
  // bus_45는 외형 모델 식별자이며 실제 차량의 승차 정원을 의미하지 않는다.
  bus_45: defineVehicleModel({
    key: 'bus_45',
    label: '대형 버스',
    geometryType: VEHICLE_GEOMETRY_TYPES.BUS,
    shape: {
      axlePositions: [-0.35, 0.35],
      wheelDiameterRatio: 0.27,
      wheelWidthRatio: 0.14,
      bodyHeightRatio: 0.85,
      windowCount: 7,
    },
  }),

  // 18. 소형 화물차
  // 포터2 등 소형 카고트럭의 외형을 표현한다.
  truck_small: defineVehicleModel({
    key: 'truck_small',
    label: '소형 화물차',
    geometryType: VEHICLE_GEOMETRY_TYPES.TRUCK,
    shape: {
      axlePositions: [-0.32, 0.34],
      wheelDiameterRatio: 0.31,
      wheelWidthRatio: 0.13,
      cabinLengthRatio: 0.32,
      cabinHeightRatio: 0.70,
      cargoLengthRatio: 0.61,
      cargoHeightRatio: 0.22,
      openCargoBed: true,
    },
  }),

  // 19. 중형 화물차
  // 소형 화물차보다 적재함이 긴 형태로 구성한다.
  truck_medium: defineVehicleModel({
    key: 'truck_medium',
    label: '중형 화물차',
    geometryType: VEHICLE_GEOMETRY_TYPES.TRUCK,
    shape: {
      axlePositions: [-0.33, 0.35],
      wheelDiameterRatio: 0.33,
      wheelWidthRatio: 0.14,
      cabinLengthRatio: 0.25,
      cabinHeightRatio: 0.68,
      cargoLengthRatio: 0.69,
      cargoHeightRatio: 0.24,
      openCargoBed: true,
    },
  }),

  // 20. 대형 화물차
  // 후방 다축 바퀴와 긴 적재함을 표현한다.
  truck_large: defineVehicleModel({
    key: 'truck_large',
    label: '대형 화물차',
    geometryType: VEHICLE_GEOMETRY_TYPES.TRUCK,
    shape: {
      axlePositions: [-0.38, -0.23, 0.35],
      wheelDiameterRatio: 0.32,
      wheelWidthRatio: 0.15,
      cabinLengthRatio: 0.21,
      cabinHeightRatio: 0.70,
      cargoLengthRatio: 0.73,
      cargoHeightRatio: 0.25,
      openCargoBed: true,
    },
  }),

  // 21. 장축·추가축 화물차
  // 일반 대형 화물차보다 많은 차축과 긴 적재함을 표현한다.
  truck_long: defineVehicleModel({
    key: 'truck_long',
    label: '장축·추가축 화물차',
    geometryType: VEHICLE_GEOMETRY_TYPES.TRUCK,
    shape: {
      axlePositions: [-0.39, -0.27, -0.12, 0.36],
      wheelDiameterRatio: 0.30,
      wheelWidthRatio: 0.15,
      cabinLengthRatio: 0.18,
      cabinHeightRatio: 0.70,
      cargoLengthRatio: 0.76,
      cargoHeightRatio: 0.24,
      openCargoBed: true,
    },
  }),

  // 22. 캠핑카
  // 운전석과 후방 주거 공간을 구분하여 생성한다.
  camper: defineVehicleModel({
    key: 'camper',
    label: '캠핑카',
    geometryType: VEHICLE_GEOMETRY_TYPES.CAMPER,
    shape: {
      axlePositions: [-0.33, 0.34],
      wheelDiameterRatio: 0.25,
      wheelWidthRatio: 0.13,
      cabinLengthRatio: 0.30,
      cabinHeightRatio: 0.60,
      livingBodyLengthRatio: 0.65,
      livingBodyHeightRatio: 0.76,
      windowCount: 2,
    },
  }),

  // 23. 굴삭기
  // 무한궤도, 운전석, 붐대, 암 및 버킷으로 구성한다.
  // 실제 선적 상태를 표현할 수 있도록 작업 장치는 접힌 형태로 생성한다.
  excavator: defineVehicleModel({
    key: 'excavator',
    label: '굴삭기',
    geometryType: VEHICLE_GEOMETRY_TYPES.EXCAVATOR,
    shape: {
      trackLengthRatio: 0.46,
      trackWidthRatio: 0.23,
      trackHeightRatio: 0.16,
      cabinLengthRatio: 0.22,
      cabinHeightRatio: 0.40,
      boomLengthRatio: 0.36,
      armLengthRatio: 0.25,
      bucketLengthRatio: 0.13,
    },
  }),

  // 24. 기타 장비 제원 박스
  // 정확한 차량 외형을 확인할 수 없을 때 사용하는 대체 모델이다.
  // 실제 차량의 전장, 전폭, 전고에 맞는 직육면체로 표시한다.
  generic_equipment: defineVehicleModel({
    key: 'generic_equipment',
    label: '기타 장비 제원 박스',
    geometryType: VEHICLE_GEOMETRY_TYPES.EQUIPMENT_BOX,
    shape: {
      bodyHeightRatio: 1,
      bodyLengthRatio: 1,
      bodyWidthRatio: 1,
    },
  }),

  // 25. 믹서트럭
  // 운전석, 회전 드럼 및 후방 콘크리트 배출구를 표현한다.
  mixer_truck: defineVehicleModel({
    key: 'mixer_truck',
    label: '믹서트럭',
    geometryType: VEHICLE_GEOMETRY_TYPES.MIXER_TRUCK,
    shape: {
      axlePositions: [-0.36, -0.20, 0.34],
      wheelDiameterRatio: 0.26,
      wheelWidthRatio: 0.14,
      cabinLengthRatio: 0.24,
      cabinHeightRatio: 0.62,
      drumLengthRatio: 0.54,
      drumDiameterRatio: 0.56,
      drumTiltDegrees: 12, // 드럼의 시각화용 기울기
      chuteLengthRatio: 0.12, // 후방 배출구 길이 비율
    },
  }),

  // 26. 콘크리트 펌프카
  // 선적 상태를 표현하기 위해 붐대와 아웃트리거를 접힌 형태로 생성한다.
  concrete_pump_truck: defineVehicleModel({
    key: 'concrete_pump_truck',
    label: '콘크리트 펌프카',
    geometryType: VEHICLE_GEOMETRY_TYPES.CONCRETE_PUMP_TRUCK,
    shape: {
      axlePositions: [-0.39, -0.25, 0.18, 0.36],
      wheelDiameterRatio: 0.25,
      wheelWidthRatio: 0.14,
      cabinLengthRatio: 0.19,
      cabinHeightRatio: 0.60,
      boomLengthRatio: 0.70,
      boomSectionCount: 4,
      boomFolded: true,
      outriggersFolded: true,
    },
  }),

  // 27. 덤프트럭
  // 일반 카고트럭보다 높은 적재함을 사용한다.
  // 선적 상태에서는 적재함을 들어 올리지 않는다.
  dump_truck: defineVehicleModel({
    key: 'dump_truck',
    label: '덤프트럭',
    geometryType: VEHICLE_GEOMETRY_TYPES.DUMP_TRUCK,
    shape: {
      axlePositions: [-0.36, -0.20, 0.34],
      wheelDiameterRatio: 0.30,
      wheelWidthRatio: 0.15,
      cabinLengthRatio: 0.24,
      cabinHeightRatio: 0.65,
      cargoLengthRatio: 0.68,
      cargoHeightRatio: 0.43,
      cargoBedRaised: false,
      openCargoBed: true,
    },
  }),

  // 28. 트레일러
  // 견인 차량과 40ft 샤시가 연결된 형태를 표현한다.
  // 컨테이너 적재 여부를 임의로 가정하지 않고 빈 샤시를 기본으로 사용한다.
  semi_trailer: defineVehicleModel({
    key: 'semi_trailer',
    label: '트레일러',
    geometryType: VEHICLE_GEOMETRY_TYPES.SEMI_TRAILER,
    shape: {
      axlePositions: [-0.40, -0.31, -0.22, 0.17, 0.36],
      wheelDiameterRatio: 0.29,
      wheelWidthRatio: 0.14,
      tractorLengthRatio: 0.31,
      cabinLengthRatio: 0.17,
      cabinHeightRatio: 0.70,
      trailerLengthRatio: 0.67,
      chassisHeightRatio: 0.12,
      hasContainer: false,
    },
  }),

  // 29. 탱크로리
  // 운전석, 원통형 탱크 및 후방 다축 바퀴로 구성한다.
  tanker_truck: defineVehicleModel({
    key: 'tanker_truck',
    label: '탱크로리',
    geometryType: VEHICLE_GEOMETRY_TYPES.TANKER_TRUCK,
    shape: {
      axlePositions: [-0.37, -0.22, 0.34],
      wheelDiameterRatio: 0.28,
      wheelWidthRatio: 0.14,
      cabinLengthRatio: 0.23,
      cabinHeightRatio: 0.65,
      tankLengthRatio: 0.66,
      tankDiameterRatio: 0.56,
    },
  }),
});

// 6. DB 표준 차량 모델 매핑
// 현재 개발 DB의 vehicle_models.id를 Three.js 모델 식별자와 연결한다.
// 예약 ID나 개별 등록 차량 ID가 아닌 표준 차량 모델 ID를 사용해야 한다.
// 다른 환경에서 DB 모델 ID가 변경되면 해당 매핑도 확인해야 한다.
export const DB_VEHICLE_MODEL_MAP = Object.freeze({
  1: 'sedan', // 현대 에쿠스 리무진
  2: 'truck_medium', // 현대 메가트럭 5톤
  3: 'truck_small', // 현대 포터2 1톤 트럭
  4: 'tractor', // 농업용 트랙터
  5: 'bus_45', // 현대 유니버스 대형 버스
  6: 'truck_large', // 타타대우 뉴 프리마 18톤 트럭
  7: 'truck_large', // 현대 엑시언트 25톤 트럭
  8: 'mixer_truck', // 콘크리트 믹서트럭
  9: 'concrete_pump_truck', // 콘크리트 펌프카
  10: 'dump_truck', // 덤프트럭
  11: 'excavator', // 굴착기
  12: 'semi_trailer', // 40ft 트랙터 + 샤시 결합체
  13: 'tanker_truck', // 대형 탱크로리
});

// 7. 차량 모델 목록 및 전체 개수
// 모델 미리보기 화면이나 차량 모델 선택 목록에서 사용한다.
// Object.values()를 사용하여 별도의 모델 목록을 중복 관리하지 않는다.
export const VEHICLE_MODEL_LIST = Object.freeze(
  Object.values(VEHICLE_MODEL_DEFINITIONS),
);

export const VEHICLE_MODEL_COUNT = VEHICLE_MODEL_LIST.length;

// 8. 차량 모델 존재 여부 확인
// 객체에 직접 등록된 유효한 모델 식별자인지 검사한다.
export function hasVehicleModel(modelKey) {
  return (
    typeof modelKey === 'string'
    && Object.hasOwn(VEHICLE_MODEL_DEFINITIONS, modelKey)
  );
}

// 9. 차량 모델 정의 조회
// 유효하지 않은 모델 식별자가 전달되면 기타 장비 제원 박스를 반환한다.
export function getVehicleModelDefinition(modelKey) {
  if (hasVehicleModel(modelKey)) {
    return VEHICLE_MODEL_DEFINITIONS[modelKey];
  }

  return VEHICLE_MODEL_DEFINITIONS[
    VEHICLE_MODEL_CONFIG.fallbackModelKey
  ];
}

// 10. DB 표준 차량 모델 ID 정규화
// PostgreSQL bigint 값은 API 응답에 따라 숫자 또는 문자열로 전달될 수 있다.
// NULL, 빈 문자열, 음수, 소수 등은 유효한 모델 ID로 처리하지 않는다.
function normalizeVehicleModelId(value) {
  if (typeof value === 'number') {
    if (!Number.isSafeInteger(value) || value <= 0) {
      return null;
    }

    return String(value);
  }

  if (typeof value === 'string') {
    const normalized = value.trim();

    if (!/^[1-9]\d*$/.test(normalized)) {
      return null;
    }

    return normalized;
  }

  return null;
}

// 11. DB 차량 모델 ID로 모델 식별자 조회
// 예시: ID 1 → sedan, ID 8 → mixer_truck
// 등록되지 않은 ID는 특정 차종으로 추정하지 않고 제원 박스로 처리한다.
export function getVehicleModelKeyById(vehicleModelId) {
  const normalizedId = normalizeVehicleModelId(vehicleModelId);

  if (
    normalizedId !== null
    && Object.hasOwn(DB_VEHICLE_MODEL_MAP, normalizedId)
  ) {
    return DB_VEHICLE_MODEL_MAP[normalizedId];
  }

  return VEHICLE_MODEL_CONFIG.fallbackModelKey;
}

// 12. 차량 모델 최종 식별
// 우선순위: 확인된 DB 표준 차량 모델 ID → 명시적 모델 식별자 → 제원 박스
//
// TRUCK 등의 차량 분류 코드만으로는 일반 화물차, 믹서트럭,
// 펌프카, 덤프트럭 등의 세부 외형을 정확하게 구분할 수 없다.
// 따라서 분류 코드만으로 특정 차량 외형을 임의로 결정하지 않는다.
//
// modelKey와 vehicleModelId는 프론트엔드 내부 함수의 인자이며,
// 백엔드 API의 실제 응답 필드명을 확정한 것이 아니다.
// 검증된 우대 자격이 있는 화물차에만 화면용 택배 차체를 선택한다.
export function isWhitelistCargoDisplay(vehicle = {}) {
  const type = String(vehicle.vehicleType ?? vehicle.vehicle_type ?? vehicle.type ?? '').toUpperCase()
  if (vehicle.displayWhitelistEligible !== true || !/^(TRUCK|CARGO|FREIGHT)(_|$)/.test(type)) return false
  const selected = resolveVehicleModel({ modelKey: vehicle.modelKey, vehicleModelId: vehicle.vehicleModelId })
  // A conflicting passenger or bus model must keep its identified geometry.
  return selected.geometryType !== VEHICLE_GEOMETRY_TYPES.CAR && selected.geometryType !== VEHICLE_GEOMETRY_TYPES.BUS
}

export function resolveVehicleModel({
  modelKey = null,
  vehicleModelId = null,
} = {}) {
  if (hasVehicleModel(modelKey)) {
    return getVehicleModelDefinition(modelKey);
  }
  const normalizedId = normalizeVehicleModelId(vehicleModelId);
  if (normalizedId !== null && Object.hasOwn(DB_VEHICLE_MODEL_MAP, normalizedId)) {
    return getVehicleModelDefinition(DB_VEHICLE_MODEL_MAP[normalizedId]);
  }

  if (hasVehicleModel(modelKey)) {
    return getVehicleModelDefinition(modelKey);
  }

  return getVehicleModelDefinition(VEHICLE_MODEL_CONFIG.fallbackModelKey);
}

// 13. 차량 제원 유효성 검사
// DB 차량 제원은 mm 단위의 양의 정수로 관리한다.
// API에서 숫자 문자열로 전달되는 경우도 처리한다.
// 잘못된 제원을 임의의 기본 크기로 대체하지 않는다.
function normalizeDimensionMm(value) {
  let normalized;

  if (typeof value === 'number') {
    normalized = value;
  } else if (typeof value === 'string') {
    const trimmed = value.trim();

    if (!/^\d+$/.test(trimmed)) {
      return null;
    }

    normalized = Number(trimmed);
  } else {
    return null;
  }

  if (!Number.isSafeInteger(normalized) || normalized <= 0) {
    return null;
  }

  return normalized;
}

// 14. 차량 제원 mm → m 변환
// Three.js에서는 1 Unit을 1m로 사용한다.
//
// 전장(length): X축
// 전고(height): Y축
// 전폭(width): Z축
//
// 제원이 하나라도 누락되거나 유효하지 않으면 null을 반환한다.
// 잘못된 크기의 차량을 실제 갑판에 배치하는 것을 방지하기 위함이다.
export function resolveVehicleDimensions({
  lengthMm = null,
  widthMm = null,
  heightMm = null,
} = {}) {
  const length = normalizeDimensionMm(lengthMm);
  const width = normalizeDimensionMm(widthMm);
  const height = normalizeDimensionMm(heightMm);

  if (length === null || width === null || height === null) {
    return null;
  }

  const divisor = VEHICLE_MODEL_CONFIG.millimetersPerMeter;

  return Object.freeze({
    length: length / divisor,
    width: width / divisor,
    height: height / divisor,
  });
}

// API의 camelCase 또는 DB 조회 결과의 snake_case를 허용한다.
// 실제 차량 제원 전체가 주어져야 하며, 표준 제원이나 예시값으로 임의 보정하지 않는다.
export function normalizeVehicleSpec(vehicle = {}) {
  const dimensions = resolveVehicleDimensions({
    lengthMm: vehicle.lengthMm ?? vehicle.length_mm,
    widthMm: vehicle.widthMm ?? vehicle.width_mm,
    heightMm: vehicle.heightMm ?? vehicle.height_mm,
  });
  return {
    ...vehicle,
    vehicleModelId: vehicle.vehicleModelId ?? vehicle.vehicle_model_id ?? null,
    lengthMm: dimensions ? Math.round(dimensions.length * 1000) : null,
    widthMm: dimensions ? Math.round(dimensions.width * 1000) : null,
    heightMm: dimensions ? Math.round(dimensions.height * 1000) : null,
    actualWeightKg: (() => {
      const raw = vehicle.actualWeightKg ?? vehicle.actual_weight_kg;
      const weight = typeof raw === 'number' || (typeof raw === 'string' && /^\d+(\.\d+)?$/.test(raw.trim()))
        ? Number(raw)
        : null;
      return Number.isFinite(weight) && weight > 0 ? weight : null;
    })(),
  };
}

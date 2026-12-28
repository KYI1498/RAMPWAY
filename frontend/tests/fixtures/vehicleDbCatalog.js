// 1. 화면 · vehicleDbCatalog
// 2026-12-16에 제공된 vehicle_models 조회 결과의 개발용 스냅샷.
// 실제 운영 화면은 API의 예약/배치 제원을 사용해야 하며 이 스냅샷으로 대체하지 않는다.
const rows = [
  [1, '에쿠스 리무진 (VI)', 5460, 1900, 1495, 1900, 2200],
  [2, '메가트럭 5톤 초장축 카고', 8660, 2420, 2660, 5430, 10580],
  [3, '포터2 초장축', 5135, 1740, 1970, 1705, 3015],
  [4, '6140R/6150R', 4855, 2310, 2915, 5000, 6520],
  [5, '유니버스 11.4m급', 11395, 2500, 3780, 11000, 16748],
  [6, '뉴 프리마 18톤 장축 카고', 12610, 2490, 2870, 13070, 30735],
  [7, '엑시언트 25톤 카고', 12630, 2495, 2980, 15000, 38990],
  [8, '프리마 6㎥ 콘크리트 믹서트럭', 8315, 2490, 3835, 12000, 26050],
  [9, '대형 콘크리트 펌프카 13.8m급', 13815, 2495, 3950, 18000, 39410],
  [10, '15톤급 덤프트럭', 8990, 2490, 3200, 12000, 37800],
  [11, '08W~10LC급 굴착기', 11110, 3340, 4300, 22000, 38400],
  [12, '40ft 트랙터+샤시 결합체', 16700, 2490, 3455, 15000, 38860],
  [13, '20kl 대형 탱크로리', 9835, 2490, 3195, 11000, 25865],
];

export const DB_VEHICLE_CATALOG_SNAPSHOT = Object.freeze(Object.fromEntries(
  rows.map(([vehicleModelId, modelName, lengthMm, widthMm, heightMm, curbWeightKg, defaultWeightKg]) => [
    vehicleModelId,
    Object.freeze({ vehicleModelId, modelName, lengthMm, widthMm, heightMm, curbWeightKg, defaultWeightKg }),
  ]),
));

// Development-only mapping for the static preview catalog.
export const DEMO_VEHICLE_MODEL_KEYS = Object.freeze({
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

export function getDemoVehicleModelKey(id) {
  return Object.hasOwn(DEMO_VEHICLE_MODEL_KEYS, String(id)) ? DEMO_VEHICLE_MODEL_KEYS[String(id)] : 'generic_equipment'
}

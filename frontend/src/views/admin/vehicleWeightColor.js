export const WEIGHT_STYLES = Object.freeze([
  Object.freeze({
    minKg: 0,
    maxKg: 5000,
    hex: 0xffffff,
    label: '일반 차량 (5t 미만)',
  }),
  Object.freeze({
    minKg: 5000,
    maxKg: 10000,
    hex: 0xfca5a5,
    label: '중량 차량 (5~10t 미만)',
  }),
  Object.freeze({
    minKg: 10000,
    maxKg: 17000,
    hex: 0xef4444,
    label: '고중량 차량 (10~17t 미만)',
  }),
  Object.freeze({
    minKg: 17000,
    maxKg: Infinity,
    hex: 0x991b1b,
    label: '초고중량 차량 (17t 이상)',
  }),
]);

// 실제 계근 중량이 없는 차량
export const UNKNOWN_WEIGHT = Object.freeze({
  hex: 0x94a3b8,
  label: '실측 중량 미확인',
});

// 차량 중량 데이터 출처
export const VEHICLE_WEIGHT_SOURCES = Object.freeze({
  ACTUAL: 'ACTUAL',
  UNKNOWN: 'UNKNOWN',
});

// 유효한 양수 중량인지 확인
export function isValidPositiveKg(value) {
  return (
    typeof value === 'number' &&
    Number.isFinite(value) &&
    value > 0
  );
}

// DB에서 전달되는 숫자 및 문자열 중량 정규화
function normalizeWeightKg(value) {
  let normalized;

  if (typeof value === 'number') {
    normalized = value;
  } else if (typeof value === 'string') {
    const trimmed = value.trim();

    if (!/^\d+(\.\d+)?$/.test(trimmed)) {
      return null;
    }

    normalized = Number(trimmed);
  } else {
    return null;
  }

  return isValidPositiveKg(normalized)
    ? normalized
    : null;
}

// 실제 계근 중량만 사용
export function resolveVehicleWeight({
  actualWeightKg = null,
} = {}) {
  const weightKg = normalizeWeightKg(actualWeightKg);

  if (weightKg === null) {
    return {
      weightKg: null,
      source: VEHICLE_WEIGHT_SOURCES.UNKNOWN,
    };
  }

  return {
    weightKg,
    source: VEHICLE_WEIGHT_SOURCES.ACTUAL,
  };
}

// 실측 중량에 해당하는 색상 기준 조회
export function getVehicleWeightStyle(weightKg) {
  const normalizedWeightKg = normalizeWeightKg(weightKg);

  if (normalizedWeightKg === null) {
    return UNKNOWN_WEIGHT;
  }

  return WEIGHT_STYLES.find(
    ({ minKg, maxKg }) =>
      normalizedWeightKg >= minKg &&
      normalizedWeightKg < maxKg,
  ) ?? UNKNOWN_WEIGHT;
}

// Three.js 차량 몸체 색상 반환
export function getVehicleWeightColor(weightKg) {
  return getVehicleWeightStyle(weightKg).hex;
}

// 차량 데이터 기반 중량 및 색상 정보 반환
export function resolveVehicleWeightStyle(vehicle = {}) {
  const weight = resolveVehicleWeight(vehicle);
  const style = getVehicleWeightStyle(weight.weightKg);

  return {
    weightKg: weight.weightKg,
    source: weight.source,
    hex: style.hex,
    label: style.label,
  };
}

// Three.js HEX 색상을 CSS 색상 문자열로 변환
export function toCssHexColor(hex) {
  if (
    !Number.isInteger(hex) ||
    hex < 0 ||
    hex > 0xffffff
  ) {
    return '#94A3B8';
  }

  return `#${hex
    .toString(16)
    .padStart(6, '0')
    .toUpperCase()}`;
}

// 관리자 화면 중량 색상 범례
export const VEHICLE_WEIGHT_LEGEND = Object.freeze(
  [
    ...WEIGHT_STYLES,
    UNKNOWN_WEIGHT,
  ].map(style =>
    Object.freeze({
      ...style,
      color: toCssHexColor(style.hex),
    }),
  ),
);
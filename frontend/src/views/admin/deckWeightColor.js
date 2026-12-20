import { scaleThreshold } from 'd3-scale';
import { resolveVehicleWeight } from './vehicleWeightColor.js';

// 차량별 실측 중량 색상 기준
export const DECK_WEIGHT_STYLES = Object.freeze([
  Object.freeze({
    minKg: 0,
    maxKg: 5000,
    color: '#BFDBFE',
    label: '5t 미만',
  }),
  Object.freeze({
    minKg: 5000,
    maxKg: 10000,
    color: '#60A5FA',
    label: '5~10t 미만',
  }),
  Object.freeze({
    minKg: 10000,
    maxKg: 17000,
    color: '#2563EB',
    label: '10~17t 미만',
  }),
  Object.freeze({
    minKg: 17000,
    maxKg: Infinity,
    color: '#1D4ED8',
    label: '17t 이상',
  }),
]);

// 실측 중량 미확인
export const UNKNOWN_DECK_WEIGHT = Object.freeze({
  color: '#94A3B8',
  label: '실측 중량 미확인',
});

// D3 실측 중량 색상 스케일
const deckWeightScale = scaleThreshold()
  .domain([5000, 10000, 17000])
  .range(DECK_WEIGHT_STYLES);

// 차량별 실측 중량 색상 조회
export function getDeckWeightStyle(actualWeightKg) {
  const { weightKg } = resolveVehicleWeight({
    actualWeightKg,
  });

  if (weightKg === null) {
    return UNKNOWN_DECK_WEIGHT;
  }

  return deckWeightScale(weightKg);
}

// CSS 색상 반환
export function getDeckWeightColor(actualWeightKg) {
  return getDeckWeightStyle(actualWeightKg).color;
}

// Three.js 색상 반환
export function getDeckWeightHex(actualWeightKg) {
  return Number.parseInt(
    getDeckWeightColor(actualWeightKg).slice(1),
    16,
  );
}

// 차량별 실제 점유 바닥 색상 정보
export function resolveDeckWeightStyle(vehicle = {}) {
  const { weightKg, source } = resolveVehicleWeight(vehicle);
  const style = getDeckWeightStyle(weightKg);

  return {
    actualWeightKg: weightKg,
    source,
    color: style.color,
    hex: Number.parseInt(style.color.slice(1), 16),
    label: style.label,
    isKnown: weightKg !== null,
  };
}

// 신규 차량별 중량 범례
export const DECK_WEIGHT_LEGEND = Object.freeze([
  ...DECK_WEIGHT_STYLES,
  UNKNOWN_DECK_WEIGHT,
]);

// 전체 차량 실측 중량 집계
export function summarizeDeckVehicleWeight(vehicles = null) {
  if (!Array.isArray(vehicles)) {
    return {
      vehicleCount: null,
      measuredVehicleCount: null,
      unknownVehicleCount: null,
      measuredWeightKg: null,
      actualWeightKg: null,
      isComplete: false,
    };
  }

  let measuredWeightKg = 0;
  let measuredVehicleCount = 0;
  let unknownVehicleCount = 0;

  vehicles.forEach(vehicle => {
    const { weightKg } = resolveVehicleWeight(vehicle ?? {});

    if (weightKg === null) {
      unknownVehicleCount += 1;
      return;
    }

    measuredWeightKg += weightKg;
    measuredVehicleCount += 1;
  });

  const isComplete =
    unknownVehicleCount === 0 &&
    Number.isFinite(measuredWeightKg);

  return {
    vehicleCount: vehicles.length,
    measuredVehicleCount,
    unknownVehicleCount,
    measuredWeightKg,
    actualWeightKg: isComplete ? measuredWeightKg : null,
    isComplete,
  };
}

// 기존 하중 계산 호환 코드
// 다른 파일의 참조 변경이 완료되기 전까지 유지한다.

export const DECK_LOAD_STATUS = Object.freeze({
  LOW: 'LOW',
  NORMAL: 'NORMAL',
  CAUTION: 'CAUTION',
  LIMIT_REACHED: 'LIMIT_REACHED',
  OVERLOAD: 'OVERLOAD',
  UNKNOWN: 'UNKNOWN',
});

export const DECK_LOAD_STYLES = Object.freeze([
  Object.freeze({
    minPercent: 0,
    maxPercent: 50,
    color: '#BFDBFE',
    label: '하중 여유 (0~50%)',
    status: DECK_LOAD_STATUS.LOW,
  }),
  Object.freeze({
    minPercent: 50,
    maxPercent: 80,
    color: '#60A5FA',
    label: '하중 증가 (50~80%)',
    status: DECK_LOAD_STATUS.NORMAL,
  }),
  Object.freeze({
    minPercent: 80,
    maxPercent: 100,
    color: '#2563EB',
    label: '허용 한도 접근 (80~100%)',
    status: DECK_LOAD_STATUS.CAUTION,
  }),
  Object.freeze({
    minPercent: 100,
    maxPercent: Infinity,
    color: '#1D4ED8',
    label: '한도 도달·초과 (100% 이상)',
    status: DECK_LOAD_STATUS.LIMIT_REACHED,
  }),
]);

export const UNKNOWN_DECK_LOAD = Object.freeze({
  color: '#94A3B8',
  label: '중량 및 허용 하중 미확인',
  status: DECK_LOAD_STATUS.UNKNOWN,
});

const deckLoadScale = scaleThreshold()
  .domain([50, 80, 100])
  .range(DECK_LOAD_STYLES);

function normalizeNonNegativeNumber(value) {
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

  return Number.isFinite(normalized) && normalized >= 0
    ? normalized
    : null;
}

// 실제 중량 대비 허용 중량 비율
export function calculateDeckLoadPercent({
  actualWeightKg = null,
  maxWeightKg = null,
} = {}) {
  const actual = normalizeNonNegativeNumber(actualWeightKg);
  const maximum = normalizeNonNegativeNumber(maxWeightKg);

  if (
    actual === null ||
    maximum === null ||
    maximum <= 0
  ) {
    return null;
  }

  const percent = (actual / maximum) * 100;

  return Number.isFinite(percent)
    ? percent
    : null;
}

export function getDeckLoadStyle(loadPercent) {
  const percent = normalizeNonNegativeNumber(loadPercent);

  if (percent === null) {
    return UNKNOWN_DECK_LOAD;
  }

  const style = deckLoadScale(percent);

  if (percent >= 100) {
    return {
      ...style,
      status: percent > 100
        ? DECK_LOAD_STATUS.OVERLOAD
        : DECK_LOAD_STATUS.LIMIT_REACHED,
    };
  }

  return style;
}

export function getDeckLoadColor(loadPercent) {
  return getDeckLoadStyle(loadPercent).color;
}

export function getDeckLoadHex(loadPercent) {
  return Number.parseInt(
    getDeckLoadColor(loadPercent).slice(1),
    16,
  );
}

export function resolveDeckLoadStyle({
  actualWeightKg = null,
  maxWeightKg = null,
} = {}) {
  const actual = normalizeNonNegativeNumber(actualWeightKg);
  const maximum = normalizeNonNegativeNumber(maxWeightKg);

  const loadPercent = calculateDeckLoadPercent({
    actualWeightKg: actual,
    maxWeightKg: maximum,
  });

  const style = getDeckLoadStyle(loadPercent);

  const isKnown = loadPercent !== null;
  const isLimitReached = isKnown && loadPercent >= 100;
  const isOverloaded = isKnown && loadPercent > 100;

  return {
    actualWeightKg: actual,
    maxWeightKg: maximum,
    loadPercent,
    remainingWeightKg: isKnown
      ? maximum - actual
      : null,
    color: style.color,
    label: style.label,
    status: style.status,
    isKnown,
    isLimitReached,
    isOverloaded,
    requiresReview: !isKnown || isLimitReached,
    canAddLoad: isKnown && loadPercent < 100,
  };
}

// 기존 구역별 중량 계산 호환 함수
export function resolveDeckZoneLoad({
  zoneId = null,
  vehicles = null,
  maxWeightKg = null,
} = {}) {
  const summary = summarizeDeckVehicleWeight(vehicles);

  const load = resolveDeckLoadStyle({
    actualWeightKg: summary.actualWeightKg,
    maxWeightKg,
  });

  const maximum = normalizeNonNegativeNumber(maxWeightKg);

  const hasKnownLimit =
    maximum !== null && maximum > 0;

  return {
    zoneId,
    ...summary,
    ...load,

    isMeasuredLimitReached:
      hasKnownLimit &&
      summary.measuredWeightKg !== null &&
      summary.measuredWeightKg >= maximum,

    isMeasuredOverloaded:
      hasKnownLimit &&
      summary.measuredWeightKg !== null &&
      summary.measuredWeightKg > maximum,
  };
}

export const DECK_LOAD_LEGEND = Object.freeze([
  ...DECK_LOAD_STYLES,
]);
import { scaleThreshold } from 'd3-scale';
import { resolveVehicleWeight } from './vehicleWeightColor.js';

export const DECK_LOAD_STATUS = Object.freeze({
  LOW: 'LOW',
  NORMAL: 'NORMAL',
  CAUTION: 'CAUTION',
  LIMIT_REACHED: 'LIMIT_REACHED',
  OVERLOAD: 'OVERLOAD',
  UNKNOWN: 'UNKNOWN',
});

// RAMPWAY 차량·갑판 중량 색상 표준표 기준 (0~50% #BFDBFE / 50~80% #60A5FA / 80~100% #2563EB / 100% 이상 #1D4ED8)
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
  .domain(DECK_LOAD_STYLES.slice(1).map(style => style.minPercent))
  .range(DECK_LOAD_STYLES);

function normalizeNonNegativeNumber(value) {
  let normalized;
  if (typeof value === 'number') {
    normalized = value;
  } else if (typeof value === 'string') {
    const trimmed = value.trim();
    if (!/^\d+(\.\d+)?$/.test(trimmed)) return null;
    normalized = Number(trimmed);
  } else {
    return null;
  }
  return Number.isFinite(normalized) && normalized >= 0 ? normalized : null;
}

export function calculateDeckLoadPercent({ actualWeightKg = null, maxWeightKg = null } = {}) {
  const actual = normalizeNonNegativeNumber(actualWeightKg);
  const maximum = normalizeNonNegativeNumber(maxWeightKg);
  if (actual === null || maximum === null || maximum <= 0) return null;
  const percent = (actual / maximum) * 100;
  return Number.isFinite(percent) ? percent : null;
}

export function getDeckLoadStyle(loadPercent) {
  const percent = normalizeNonNegativeNumber(loadPercent);
  if (percent === null) return UNKNOWN_DECK_LOAD;
  const style = deckLoadScale(percent);
  if (percent >= 100) {
    return {
      ...style,
      label: '한도 도달·초과 (100% 이상)',
      status: DECK_LOAD_STATUS.OVERLOAD,
    };
  }
  return style;
}

export function getDeckLoadColor(loadPercent) {
  return getDeckLoadStyle(loadPercent).color;
}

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

  const isComplete = unknownVehicleCount === 0 && Number.isFinite(measuredWeightKg);
  return {
    vehicleCount: vehicles.length,
    measuredVehicleCount,
    unknownVehicleCount,
    measuredWeightKg,
    actualWeightKg: isComplete ? measuredWeightKg : null,
    isComplete,
  };
}

export function resolveDeckLoadStyle({ actualWeightKg = null, maxWeightKg = null } = {}) {
  const actual = normalizeNonNegativeNumber(actualWeightKg);
  const maximum = normalizeNonNegativeNumber(maxWeightKg);
  const loadPercent = calculateDeckLoadPercent({ actualWeightKg: actual, maxWeightKg: maximum });
  const style = getDeckLoadStyle(loadPercent);

  const isKnown = loadPercent !== null;
  const isLimitReached = isKnown && loadPercent >= 100;
  const isOverloaded = isKnown && loadPercent > 100;

  return {
    actualWeightKg: actual,
    maxWeightKg: maximum,
    loadPercent,
    remainingWeightKg: isKnown ? maximum - actual : null,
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

export function resolveDeckZoneLoad({ zoneId = null, vehicles = null, maxWeightKg = null } = {}) {
  const summary = summarizeDeckVehicleWeight(vehicles);
  const load = resolveDeckLoadStyle({ actualWeightKg: summary.actualWeightKg, maxWeightKg });
  const maximum = normalizeNonNegativeNumber(maxWeightKg);
  const hasKnownLimit = maximum !== null && maximum > 0;

  return {
    zoneId,
    ...summary,
    ...load,
    isMeasuredLimitReached: hasKnownLimit && summary.measuredWeightKg !== null && summary.measuredWeightKg >= maximum,
    isMeasuredOverloaded: hasKnownLimit && summary.measuredWeightKg !== null && summary.measuredWeightKg > maximum,
  };
}

export function getDeckLoadHex(loadPercent) {
  return Number.parseInt(getDeckLoadColor(loadPercent).slice(1), 16);
}

export const DECK_LOAD_LEGEND = Object.freeze([...DECK_LOAD_STYLES]);
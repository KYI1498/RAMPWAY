export const WEIGHT_STYLES = Object.freeze([
  Object.freeze({
    minKg: 0,
    maxKg: 5000,
    hex: 0xffffff,
    label: '일반 (<5t)',
  }),
  Object.freeze({
    minKg: 5000,
    maxKg: 10000,
    hex: 0xfca5a5,
    label: '중량 (5~10t)',
  }),
  Object.freeze({
    minKg: 10000,
    maxKg: 17000,
    hex: 0xef4444,
    label: '고중량 (10~17t)',
  }),
  Object.freeze({
    minKg: 17000,
    maxKg: Infinity,
    hex: 0x991b1b,
    label: '초고중량 (≥17t)',
  }),
]);

export const UNKNOWN_WEIGHT = Object.freeze({
  hex: 0xffffff,
  label: '일반 (<5t)',
});

export const VEHICLE_WEIGHT_SOURCES = Object.freeze({
  ACTUAL: 'ACTUAL',
  UNKNOWN: 'UNKNOWN',
});

export function isValidPositiveKg(value) {
  return typeof value === 'number' && Number.isFinite(value) && value > 0;
}

function normalizeWeightKg(value) {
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
  return isValidPositiveKg(normalized) ? normalized : null;
}

export function resolveVehicleWeight({ actualWeightKg = null } = {}) {
  const weightKg = normalizeWeightKg(actualWeightKg);
  if (weightKg === null) {
    return { weightKg: null, source: VEHICLE_WEIGHT_SOURCES.UNKNOWN };
  }
  return { weightKg, source: VEHICLE_WEIGHT_SOURCES.ACTUAL };
}

export function getVehicleWeightStyle(weightKg) {
  const normalizedWeightKg = normalizeWeightKg(weightKg);
  if (normalizedWeightKg === null) return UNKNOWN_WEIGHT;
  return WEIGHT_STYLES.find(({ minKg, maxKg }) => normalizedWeightKg >= minKg && normalizedWeightKg < maxKg) ?? UNKNOWN_WEIGHT;
}

export function getVehicleWeightColor(weightKg) {
  return getVehicleWeightStyle(weightKg).hex;
}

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

export function toCssHexColor(hex) {
  if (!Number.isInteger(hex) || hex < 0 || hex > 0xffffff) return '#FFFFFF';
  return `#${hex.toString(16).padStart(6, '0').toUpperCase()}`;
}

export const VEHICLE_WEIGHT_LEGEND = Object.freeze(
  WEIGHT_STYLES.map(style => Object.freeze({
    ...style,
    color: toCssHexColor(style.hex),
  }))
);

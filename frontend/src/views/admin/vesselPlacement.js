import { resolveDeckZoneLoad } from './deckWeightColor.js';
import { CASING_CONFIG, FERRY_CONFIG, casingExclusionBounds, validateDeckHeightPlacement } from './vesselDeckModels.js';

const EPSILON = 1e-6;

// 최대 30대 적재 기준 가로 6열 x 세로 5행 슬롯 상수
export const DECK_SLOT_COLS = 6;
export const DECK_SLOT_ROWS = 5;
export const LOADING_ZONE_COUNT = 5;

// 1. Three.js의 Y축 회전을 적용한 차량 외곽을 mm 단위로 계산한다.
export function vehicleFootprint({ xMm, zMm, rotationDeg = 0, lengthMm, widthMm }) {
  if (![xMm, zMm, rotationDeg, lengthMm, widthMm].every(Number.isFinite) || lengthMm <= 0 || widthMm <= 0) return null;
  const angle = rotationDeg * Math.PI / 180;
  const cos = Math.cos(angle);
  const sin = Math.sin(angle);
  return [[-1, -1], [1, -1], [1, 1], [-1, 1]].map(([dx, dz]) => {
    const x = dx * lengthMm / 2;
    const z = dz * widthMm / 2;
    return [xMm + x * cos + z * sin, zMm - x * sin + z * cos];
  });
}

function overlaps(first, second) {
  return [first, second].every(polygon => polygon.every((point, index) => {
    const next = polygon[(index + 1) % polygon.length];
    const axisX = point[1] - next[1];
    const axisZ = next[0] - point[0];
    const a = first.map(([x, z]) => x * axisX + z * axisZ);
    const b = second.map(([x, z]) => x * axisX + z * axisZ);
    return Math.min(Math.max(...a), Math.max(...b)) >= Math.max(Math.min(...a), Math.min(...b));
  }));
}

function pointToSegment([x, z], [ax, az], [bx, bz]) {
  const dx = bx - ax;
  const dz = bz - az;
  const fraction = Math.max(0, Math.min(1, ((x - ax) * dx + (z - az) * dz) / (dx * dx + dz * dz)));
  return Math.hypot(x - ax - fraction * dx, z - az - fraction * dz);
}

function polygonDistance(a, b) {
  const nearest = (points, edges) => Math.min(...points.flatMap(point =>
    edges.map((start, index) => pointToSegment(point, start, edges[(index + 1) % edges.length])),
  ));
  return Math.min(nearest(a, b), nearest(b, a));
}

function rectangle({ minX, maxX, minZ, maxZ }, margin = 0) {
  return [[minX - margin, minZ - margin], [maxX + margin, minZ - margin],
    [maxX + margin, maxZ + margin], [minX - margin, maxZ + margin]];
}

function intersectRect(a, b) {
  const result = {
    minX: Math.max(a.minX, b.minX), maxX: Math.min(a.maxX, b.maxX),
    minZ: Math.max(a.minZ, b.minZ), maxZ: Math.min(a.maxZ, b.maxZ),
  };
  return result.maxX > result.minX && result.maxZ > result.minZ ? result : null;
}

function rectArea(r) {
  return r ? (r.maxX - r.minX) * (r.maxZ - r.minZ) : 0;
}

function subtractRect(source, excluded) {
  const cut = intersectRect(source, excluded);
  if (!cut) return [source];
  return [
    { ...source, maxX: cut.minX },
    { ...source, minX: cut.maxX },
    { minX: cut.minX, maxX: cut.maxX, minZ: source.minZ, maxZ: cut.minZ },
    { minX: cut.minX, maxX: cut.maxX, minZ: cut.maxZ, maxZ: source.maxZ },
  ].filter(r => (r.maxX - r.minX) > EPSILON && (r.maxZ - r.minZ) > EPSILON);
}

// 6열 x 5행 = 총 30칸 개별 슬롯 구역 생성 (차량 밑 슬롯 박스 하중 시각화용)
export function createSlotLoadingZones({
  cols = DECK_SLOT_COLS,
  rows = DECK_SLOT_ROWS,
  defaultSlotMaxKg = 14000,
} = {}) {
  const startX = -FERRY_CONFIG.coveredDeckLengthMm;
  const endX = FERRY_CONFIG.openLoadingLengthMm;
  const usableWidth = FERRY_CONFIG.deckWidthMm - 300;
  const startZ = -usableWidth / 2;
  const cellW = (endX - startX) / cols;
  const cellD = usableWidth / rows;

  const sectorNames = ['A구역', 'B구역', 'C구역', 'D구역', 'E구역', 'F구역'];
  const slots = [];
  let order = 1;

  for (let r = 0; r < rows; r++) {
    for (let c = 0; c < cols; c++) {
      const minX = startX + cellW * c;
      const maxX = minX + cellW;
      const minZ = startZ + cellD * r;
      const maxZ = minZ + cellD;
      const rect = { minX, maxX, minZ, maxZ };
      const code = `${String.fromCharCode(65 + c)}-0${r + 1}`;

      slots.push({
        id: `S-${String(order).padStart(2, '0')}`,
        slotCode: code,
        sectorIndex: c,
        sectorLabel: sectorNames[c] ?? `${c + 1}구역`,
        order,
        minX,
        maxX,
        minZ,
        maxZ,
        rectangles: [rect],
        areaMm2: rectArea(rect),
        maxWeightKg: defaultSlotMaxKg,
      });
      order += 1;
    }
  }
  return slots;
}

export function createEqualLoadingZones({ casing = CASING_CONFIG, axis = 'X' } = {}) {
  const base = {
    minX: -FERRY_CONFIG.coveredDeckLengthMm,
    maxX: FERRY_CONFIG.openLoadingLengthMm,
    minZ: -FERRY_CONFIG.deckWidthMm / 2,
    maxZ: FERRY_CONFIG.deckWidthMm / 2,
  };
  const excluded = casingExclusionBounds(casing);
  const area = rectArea(base) - rectArea(intersectRect(base, excluded));
  const min = axis === 'Z' ? 'minZ' : 'minX';
  const max = axis === 'Z' ? 'maxZ' : 'maxX';
  const sliceArea = (from, to) => {
    const slice = { ...base, [min]: from, [max]: to };
    return rectArea(slice) - rectArea(intersectRect(slice, excluded));
  };
  let from = base[min];
  return Array.from({ length: LOADING_ZONE_COUNT }, (_, index) => {
    let to = base[max];
    if (index < LOADING_ZONE_COUNT - 1) {
      let lo = from;
      let hi = base[max];
      for (let i = 0; i < 48; i++) {
        const mid = (lo + hi) / 2;
        if (sliceArea(from, mid) < area / LOADING_ZONE_COUNT) lo = mid;
        else hi = mid;
      }
      to = (lo + hi) / 2;
    }
    const slice = { ...base, [min]: from, [max]: to };
    const rectangles = subtractRect(slice, excluded);
    const zone = {
      id: 'A' + (index + 1),
      ...slice,
      rectangles,
      areaMm2: rectangles.reduce((sum, r) => sum + rectArea(r), 0),
      maxWeightKg: null,
    };
    from = to;
    return zone;
  });
}

function clippedPolygon(points, r) {
  const edges = [
    [0, r.minX, 1], [0, r.maxX, -1],
    [1, r.minZ, 1], [1, r.maxZ, -1],
  ];
  return edges.reduce((polygon, [axis, limit, sign]) => {
    const inside = p => sign * (p[axis] - limit) >= 0;
    const result = [];
    for (let i = 0; i < polygon.length; i++) {
      const a = polygon[i];
      const b = polygon[(i + 1) % polygon.length];
      const aInside = inside(a);
      const bInside = inside(b);
      if (aInside) result.push(a);
      if (aInside !== bInside) {
        const t = (limit - a[axis]) / (b[axis] - a[axis]);
        result.push([a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1])]);
      }
    }
    return result;
  }, points);
}

function polygonArea(points) {
  return Math.abs(points.reduce((sum, p, i) => {
    const q = points[(i + 1) % points.length];
    return sum + p[0] * q[1] - q[0] * p[1];
  }, 0)) / 2;
}

export function vehicleZoneOverlap(vehicle, zone) {
  const polygon = vehicleFootprint(vehicle);
  if (!polygon) return 0;
  const regions = zone.rectangles ?? [zone];
  return regions.reduce((sum, region) => sum + polygonArea(clippedPolygon(polygon, region)), 0);
}

export function validatePreviewPlacement(candidate, others, options = {}) {
  const height = validateDeckHeightPlacement(candidate);
  if (!height.valid) return height.status;
  const footprint = vehicleFootprint(candidate);
  const casing = { ...CASING_CONFIG, ...options.casing };
  if (overlaps(footprint, rectangle(casingExclusionBounds(casing)))) return 'CASING';
  if (options.exclusions?.some(zone => overlaps(footprint, rectangle(zone, zone.clearanceMm ?? 0)))) return 'EXCLUSION';
  if (options.loadingZones?.length) {
    const coveredArea = options.loadingZones.reduce((sum, zone) => sum + vehicleZoneOverlap(candidate, zone), 0);
    if (Math.abs(coveredArea - candidate.lengthMm * candidate.widthMm) > 0.01) return 'OUTSIDE_LOADING_ZONE';
  }
  for (const other of others) {
    if (other.id === candidate.id) continue;
    const otherFootprint = vehicleFootprint(other);
    if (!otherFootprint) return 'UNKNOWN';
    if (overlaps(footprint, otherFootprint)) return 'COLLISION';
    const distance = polygonDistance(footprint, otherFootprint);
    if (distance + EPSILON < FERRY_CONFIG.minimumVehicleGapMm) return 'GAP';
  }
  return null;
}

// 3. 구역/슬롯별 적재 하중 계산: 경계선에 걸친 차량도 면적 점유 비율만큼 하중을 분배하여 누락 없이 계산한다.
export function calculatePreviewLoads(zones, placements) {
  return zones.map(zone => {
    const distributedVehicles = [];
    let partial = false;
    let occupiedAreaMm2 = 0;
    const occupiedVehicleIds = [];

    for (const item of placements) {
      const overlap = vehicleZoneOverlap(item, zone);
      if (overlap <= EPSILON) continue;

      const fullArea = item.lengthMm * item.widthMm;
      const ratio = fullArea > 0 ? Math.min(1, overlap / fullArea) : 0;
      occupiedAreaMm2 += overlap;
      occupiedVehicleIds.push(item.id);

      if (Math.abs(overlap - fullArea) > 0.01) {
        partial = true;
      }

      if (Number.isFinite(item.actualWeightKg)) {
        distributedVehicles.push({
          ...item,
          actualWeightKg: Math.round(item.actualWeightKg * ratio),
        });
      }
    }

    const areaMm2 = zone.areaMm2 ?? rectArea(zone);
    const areaM2 = areaMm2 / 1e6;
    const load = resolveDeckZoneLoad({
      zoneId: zone.id,
      vehicles: distributedVehicles,
      maxWeightKg: zone.maxWeightKg,
    });

    const loadDensityKgM2 = (load.actualWeightKg != null && areaM2 > 0)
      ? Math.round(load.actualWeightKg / areaM2)
      : 0;
    const maxDensityKgM2 = (zone.maxWeightKg != null && areaM2 > 0)
      ? Math.round(zone.maxWeightKg / areaM2)
      : null;

    return {
      ...zone,
      ...load,
      partial,
      areaMm2,
      areaM2,
      occupiedAreaMm2,
      occupiedVehicleIds,
      loadDensityKgM2,
      maxDensityKgM2,
      occupancyRate: areaMm2 > 0 ? (occupiedAreaMm2 / areaMm2) * 100 : null,
    };
  });
}

// 3-1. 30개 슬롯 하중 데이터를 HUD 표시용 6개 구역(A~F구역)으로 집계한다.
export function summarizeSectorLoads(slotLoads) {
  const map = new Map();
  for (const slot of slotLoads) {
    const key = slot.sectorLabel ?? slot.label ?? '기타';
    const prev = map.get(key) ?? {
      id: `SEC-${key}`,
      zoneName: key,
      actualWeightKg: 0,
      maxWeightKg: 0,
      areaM2: 0,
    };
    prev.actualWeightKg += slot.actualWeightKg ?? 0;
    prev.maxWeightKg += slot.maxWeightKg ?? 0;
    prev.areaM2 += slot.areaM2 ?? 0;
    map.set(key, prev);
  }

  return [...map.values()].map(sec => {
    const loadPercent = sec.maxWeightKg > 0 ? (sec.actualWeightKg / sec.maxWeightKg) * 100 : 0;
    const loadDensityKgM2 = sec.areaM2 > 0 ? Math.round(sec.actualWeightKg / sec.areaM2) : 0;
    return {
      ...sec,
      loadPercent,
      loadDensityKgM2,
    };
  });
}

// 4. 선박 전체 좌·우(Port/Starboard) 및 전·후(Bow/Stern) 하중 균형(편심률) 계산
export function calculateVesselBalance(placements) {
  let totalKg = 0;
  let portKg = 0;      // 좌현 (z < 0)
  let starboardKg = 0; // 우현 (z >= 0)
  let sternKg = 0;     // 선미 (x < 0)
  let bowKg = 0;       // 선수 (x >= 0)

  for (const item of placements) {
    const w = Number.isFinite(item.actualWeightKg) ? item.actualWeightKg : 0;
    totalKg += w;
    if ((item.zMm ?? 0) < 0) portKg += w;
    else starboardKg += w;

    if ((item.xMm ?? 0) < 0) sternKg += w;
    else bowKg += w;
  }

  const lateralDiffKg = Math.abs(portKg - starboardKg);
  const lateralImbalancePct = totalKg > 0 ? (lateralDiffKg / totalKg) * 100 : 0;
  const longitudinalDiffKg = Math.abs(bowKg - sternKg);
  const longitudinalImbalancePct = totalKg > 0 ? (longitudinalDiffKg / totalKg) * 100 : 0;

  return {
    totalKg,
    portKg,
    starboardKg,
    sternKg,
    bowKg,
    lateralImbalancePct,
    longitudinalImbalancePct,
    isLateralBalanced: lateralImbalancePct <= 15,
    isLongitudinalBalanced: longitudinalImbalancePct <= 20,
  };
}
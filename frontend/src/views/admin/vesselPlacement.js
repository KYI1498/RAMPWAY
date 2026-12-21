import {
  resolveDeckWeightStyle,
  resolveDeckZoneLoad,
} from './deckWeightColor.js';

import {
  resolveVehicleWeight,
} from './vehicleWeightColor.js';

import {
  CASING_CONFIG,
  FERRY_CONFIG,
  casingExclusionBounds,
  resolveLayoutRectangle,
  validateDeckHeightPlacement,
} from './vesselDeckModels.js';

const EPSILON = 1e-6;

// 차량 외형에만 적용하는 시각화 비율
export const VEHICLE_DISPLAY_SCALE = 0.8;

// 실제 차량 점유 면적 비율
export const VEHICLE_FOOTPRINT_SCALE = 1;

// 기존 컴포넌트 호환용 상수
// Vue 컴포넌트 수정 이후 제거 대상
export const DECK_SLOT_COLS = 6;
export const DECK_SLOT_ROWS = 5;
export const LOADING_ZONE_COUNT = 5;


// ==================================================
// 1. 실제 차량 점유 면적 계산
// ==================================================

export function vehicleFootprint({
  xMm,
  zMm,
  rotationDeg = 0,
  lengthMm,
  widthMm,
} = {}) {
  const values = [
    xMm,
    zMm,
    rotationDeg,
    lengthMm,
    widthMm,
  ];

  if (
    !values.every(Number.isFinite) ||
    lengthMm <= 0 ||
    widthMm <= 0
  ) {
    return null;
  }

  const angle = rotationDeg * Math.PI / 180;
  const cos = Math.cos(angle);
  const sin = Math.sin(angle);

  const corners = [
    [-1, -1],
    [1, -1],
    [1, 1],
    [-1, 1],
  ];

  return corners.map(([dx, dz]) => {
    const x = dx * lengthMm / 2;
    const z = dz * widthMm / 2;

    return [
      xMm + x * cos + z * sin,
      zMm - x * sin + z * cos,
    ];
  });
}


// ==================================================
// 2. 차량별 실제 점유 바닥 생성 정보
// ==================================================

export function createVehicleWeightPad(vehicle = {}) {
  const footprint = vehicleFootprint(vehicle);

  if (!footprint) {
    return null;
  }

  const {
    xMm,
    zMm,
    rotationDeg = 0,
    lengthMm,
    widthMm,
  } = vehicle;

  const weight = resolveDeckWeightStyle({
    actualWeightKg: vehicle.actualWeightKg,
  });

  const areaMm2 = lengthMm * widthMm;
  const areaM2 = areaMm2 / 1e6;

  return {
    id: vehicle.id,

    reservationVehicleId:
      vehicle.reservationVehicleId ?? null,

    plateNumber:
      vehicle.plateNumber ?? null,

    status:
      vehicle.status ?? null,

    // 실제 차량 중심 좌표
    xMm,
    zMm,

    // 실제 차량 회전값
    rotationDeg,

    // 실제 차량 제원
    lengthMm,
    widthMm,

    // Three.js 렌더링 단위: m
    x: xMm / 1000,
    z: zMm / 1000,
    length: lengthMm / 1000,
    width: widthMm / 1000,

    rotationY: rotationDeg * Math.PI / 180,

    // 실제 점유 면적
    footprint,
    areaMm2,
    areaM2,

    // 실제 계근 중량만 사용
    actualWeightKg: weight.actualWeightKg,
    weightSource: weight.source,
    weightKnown: weight.isKnown,

    // D3 및 Three.js 색상
    color: weight.color,
    hex: weight.hex,
    label: weight.label,

    // 차량 외형 80%, 실제 점유 바닥 100%
    displayScale: VEHICLE_DISPLAY_SCALE,
    footprintScale: VEHICLE_FOOTPRINT_SCALE,
  };
}

export function createVehicleWeightPads(placements = []) {
  if (!Array.isArray(placements)) {
    return [];
  }

  return placements
    .filter(vehicle =>
      vehicle &&
      vehicle.status !== 'UNLOADED' &&
      vehicle.status !== 'CANCELLED' &&
      vehicle.status !== 'NO_SHOW'
    )
    .map(vehicle => createVehicleWeightPad(vehicle))
    .filter(Boolean);
}


// ==================================================
// 3. 차량 외형 시각화 제원 계산
// ==================================================

export function resolveVehicleDisplayDimensions(vehicle = {}) {
  const {
    lengthMm,
    widthMm,
    heightMm,
  } = vehicle;

  const dimensions = [
    lengthMm,
    widthMm,
    heightMm,
  ];

  if (
    !dimensions.every(Number.isFinite) ||
    dimensions.some(value => value <= 0)
  ) {
    return null;
  }

  return {
    // 실제 제원: 충돌 및 안전거리 검증용
    actualLengthMm: lengthMm,
    actualWidthMm: widthMm,
    actualHeightMm: heightMm,

    // 축소 제원: 화면 표시 전용
    displayLengthMm:
      lengthMm * VEHICLE_DISPLAY_SCALE,

    displayWidthMm:
      widthMm * VEHICLE_DISPLAY_SCALE,

    displayHeightMm:
      heightMm * VEHICLE_DISPLAY_SCALE,

    displayScale: VEHICLE_DISPLAY_SCALE,
  };
}


// ==================================================
// 4. 차량 충돌 검사
// ==================================================

function overlaps(first, second) {
  if (!first?.length || !second?.length) {
    return false;
  }

  return [first, second].every(polygon =>
    polygon.every((point, index) => {
      const next =
        polygon[(index + 1) % polygon.length];

      const axisX = point[1] - next[1];
      const axisZ = next[0] - point[0];

      const a = first.map(([x, z]) =>
        x * axisX + z * axisZ
      );

      const b = second.map(([x, z]) =>
        x * axisX + z * axisZ
      );

      return (
        Math.min(Math.max(...a), Math.max(...b)) >=
        Math.max(Math.min(...a), Math.min(...b))
      );
    })
  );
}

function pointToSegment(
  [x, z],
  [ax, az],
  [bx, bz],
) {
  const dx = bx - ax;
  const dz = bz - az;

  const segmentLengthSquared =
    dx * dx + dz * dz;

  if (segmentLengthSquared <= EPSILON) {
    return Math.hypot(x - ax, z - az);
  }

  const fraction = Math.max(
    0,
    Math.min(
      1,
      (
        (x - ax) * dx +
        (z - az) * dz
      ) / segmentLengthSquared,
    ),
  );

  return Math.hypot(
    x - ax - fraction * dx,
    z - az - fraction * dz,
  );
}

function polygonDistance(a, b) {
  const nearest = (points, edges) =>
    Math.min(
      ...points.flatMap(point =>
        edges.map((start, index) =>
          pointToSegment(
            point,
            start,
            edges[(index + 1) % edges.length],
          )
        )
      ),
    );

  return Math.min(
    nearest(a, b),
    nearest(b, a),
  );
}


// ==================================================
// 5. 갑판 및 제한 구역 계산
// ==================================================

function rectangle({
  minX,
  maxX,
  minZ,
  maxZ,
}, margin = 0) {
  return [
    [minX - margin, minZ - margin],
    [maxX + margin, minZ - margin],
    [maxX + margin, maxZ + margin],
    [minX - margin, maxZ + margin],
  ];
}

function intersectRect(a, b) {
  const result = {
    minX: Math.max(a.minX, b.minX),
    maxX: Math.min(a.maxX, b.maxX),
    minZ: Math.max(a.minZ, b.minZ),
    maxZ: Math.min(a.maxZ, b.maxZ),
  };

  return (
    result.maxX > result.minX &&
    result.maxZ > result.minZ
  )
    ? result
    : null;
}

function rectArea(rect) {
  if (!rect) {
    return 0;
  }

  return (
    (rect.maxX - rect.minX) *
    (rect.maxZ - rect.minZ)
  );
}

function subtractRect(source, excluded) {
  const cut = intersectRect(source, excluded);

  if (!cut) {
    return [source];
  }

  return [
    {
      ...source,
      maxX: cut.minX,
    },
    {
      ...source,
      minX: cut.maxX,
    },
    {
      minX: cut.minX,
      maxX: cut.maxX,
      minZ: source.minZ,
      maxZ: cut.minZ,
    },
    {
      minX: cut.minX,
      maxX: cut.maxX,
      minZ: cut.maxZ,
      maxZ: source.maxZ,
    },
  ].filter(rect =>
    rect.maxX - rect.minX > EPSILON &&
    rect.maxZ - rect.minZ > EPSILON
  );
}

function clippedPolygon(points, rect) {
  const edges = [
    [0, rect.minX, 1],
    [0, rect.maxX, -1],
    [1, rect.minZ, 1],
    [1, rect.maxZ, -1],
  ];

  return edges.reduce(
    (polygon, [axis, limit, sign]) => {
      const inside = point =>
        sign * (point[axis] - limit) >= 0;

      const result = [];

      for (let i = 0; i < polygon.length; i++) {
        const a = polygon[i];

        const b =
          polygon[(i + 1) % polygon.length];

        const aInside = inside(a);
        const bInside = inside(b);

        if (aInside) {
          result.push(a);
        }

        if (aInside !== bInside) {
          const denominator = b[axis] - a[axis];

          if (denominator === 0) {
            continue;
          }

          const t =
            (limit - a[axis]) / denominator;

          result.push([
            a[0] + t * (b[0] - a[0]),
            a[1] + t * (b[1] - a[1]),
          ]);
        }
      }

      return result;
    },
    points,
  );
}

function polygonArea(points) {
  if (!points || points.length < 3) {
    return 0;
  }

  return Math.abs(
    points.reduce((sum, point, index) => {
      const next =
        points[(index + 1) % points.length];

      return (
        sum +
        point[0] * next[1] -
        next[0] * point[1]
      );
    }, 0),
  ) / 2;
}

export function vehicleZoneOverlap(vehicle, zone) {
  const polygon = vehicleFootprint(vehicle);

  if (!polygon || !zone) {
    return 0;
  }

  const regions = zone.rectangles ?? [zone];

  return regions.reduce(
    (sum, region) =>
      sum + polygonArea(
        clippedPolygon(polygon, region),
      ),
    0,
  );
}


// ==================================================
// 6. 실제 차량 제원 기반 배치 검증
// ==================================================

export function validatePreviewPlacement(
  candidate,
  others = [],
  options = {},
) {
  if (!candidate || !Array.isArray(others)) {
    return 'UNKNOWN';
  }

  const footprint = vehicleFootprint(candidate);

  if (!footprint) {
    return 'UNKNOWN';
  }

  // 기존 갑판 경계 검증 유지
  const dimensions = options.dimensions ?? FERRY_CONFIG;
  const height = validateDeckHeightPlacement(candidate, dimensions);

  if (!height.valid) {
    return height.status;
  }

  // 중앙 케이싱 및 안전 이격 구역
  const databaseObstacles = dimensions.layout?.obstacles ?? [];
  const casingObstacle = databaseObstacles.find(obstacle =>
    /CASING|STAIR|케이싱|계단/i.test(`${obstacle.id ?? ''} ${obstacle.type ?? ''} ${obstacle.name ?? ''}`),
  );
  const databaseCasingBounds = casingObstacle?.exclusion_zone
    ? resolveLayoutRectangle(dimensions, casingObstacle.exclusion_zone)
    : null;
  const casing = {
    ...CASING_CONFIG,
    ...options.casing,
  };

  const casingExclusion = databaseCasingBounds
    ? rectangle(databaseCasingBounds)
    : rectangle(casingExclusionBounds(casing));

  if (overlaps(footprint, casingExclusion)) {
    return 'CASING';
  }

  // DB의 실제 갑판 다각형과 외벽 600mm 이격을 차량 전체 외곽으로 검사한다.
  if (dimensions.boundary?.length >= 3) {
    const deckPolygon = dimensions.boundary.map(([x, z]) => [x * 1000, z * 1000]);
    const inside = ([x, z]) => {
      let result = false;
      for (let i = 0, j = deckPolygon.length - 1; i < deckPolygon.length; j = i++) {
        const [xi, zi] = deckPolygon[i];
        const [xj, zj] = deckPolygon[j];
        const crosses = ((zi > z) !== (zj > z))
          && (x < ((xj - xi) * (z - zi)) / (zj - zi) + xi);
        if (crosses) result = !result;
      }
      return result;
    };
    if (!footprint.every(inside)) return 'OUTSIDE_DECK';
    if (polygonDistance(footprint, deckPolygon) + EPSILON < FERRY_CONFIG.minimumVehicleGapMm) {
      return 'WALL_CLEARANCE';
    }
  }

  // 최종 정차 위치가 DB 주차 금지 구역과 겹치지 않게 한다. 이동 경로 자체는 막지 않는다.
  for (const zone of options.allowTransitZones
    ? []
    : dimensions.layout?.restricted_zones ?? []) {
    const bounds = resolveLayoutRectangle(dimensions, zone);
    if (bounds && overlaps(footprint, rectangle(bounds))) return 'NO_PARKING_ZONE';
  }

  // DB에 별도 계단·시설 안전 구역이 있으면 실제 외곽 기준으로 적용한다.
  for (const obstacle of databaseObstacles) {
    if (obstacle === casingObstacle) continue;
    const safety = obstacle.exclusion_zone
      ? resolveLayoutRectangle(dimensions, obstacle.exclusion_zone)
      : resolveLayoutRectangle(dimensions, obstacle);
    if (safety && overlaps(footprint, rectangle(safety))) return 'OBSTACLE';
  }

  // DB에서 전달되는 추가 제한 구역
  if (
    options.exclusions?.some(zone =>
      overlaps(
        footprint,
        rectangle(
          zone,
          zone.clearanceMm ?? 0,
        ),
      )
    )
  ) {
    return 'EXCLUSION';
  }

  // 실제 적재 가능 공간 검증
  // 시각화용 구역과 안전 검증용 구역은 별개
  if (options.loadingZones?.length) {
    const coveredArea =
      options.loadingZones.reduce(
        (sum, zone) =>
          sum + vehicleZoneOverlap(candidate, zone),
        0,
      );

    const vehicleArea =
      candidate.lengthMm * candidate.widthMm;

    if (Math.abs(coveredArea - vehicleArea) > 0.01) {
      return 'OUTSIDE_LOADING_ZONE';
    }
  }

  // 차량 간 충돌 및 최소 600mm 안전거리
  for (const other of others) {
    if (!other) {
      return 'UNKNOWN';
    }

    if (
      other === candidate ||
      (
        candidate.id != null &&
        other.id === candidate.id
      )
    ) {
      continue;
    }

    if (
      other.status === 'UNLOADED' ||
      other.status === 'CANCELLED' ||
      other.status === 'NO_SHOW'
    ) {
      continue;
    }

    const otherFootprint =
      vehicleFootprint(other);

    if (!otherFootprint) {
      return 'UNKNOWN';
    }

    if (overlaps(footprint, otherFootprint)) {
      return 'COLLISION';
    }

    const distance = polygonDistance(
      footprint,
      otherFootprint,
    );

    if (
      distance + EPSILON <
      FERRY_CONFIG.minimumVehicleGapMm
    ) {
      return 'GAP';
    }
  }

  return null;
}


// ==================================================
// 7. 전체 차량 실측 중량 및 점유 면적 집계
// ==================================================

export function summarizeVehiclePlacements(
  placements = [],
) {
  const pads = createVehicleWeightPads(placements);

  let measuredWeightKg = 0;
  let occupiedAreaM2 = 0;
  let measuredVehicleCount = 0;
  let unknownVehicleCount = 0;

  for (const pad of pads) {
    occupiedAreaM2 += pad.areaM2;

    if (!pad.weightKnown) {
      unknownVehicleCount += 1;
      continue;
    }

    measuredWeightKg += pad.actualWeightKg;
    measuredVehicleCount += 1;
  }

  const isComplete =
    Array.isArray(placements) &&
    unknownVehicleCount === 0 &&
    placements.every(vehicle =>
      vehicle &&
      (
        ['UNLOADED', 'CANCELLED', 'NO_SHOW']
          .includes(vehicle.status) ||
        vehicleFootprint(vehicle) !== null
      )
    );

  return {
    vehicleCount: pads.length,
    measuredVehicleCount,
    unknownVehicleCount,

    measuredWeightKg,

    actualWeightKg: isComplete
      ? measuredWeightKg
      : null,

    occupiedAreaM2,
    isComplete,
  };
}


// ==================================================
// 8. 선박 전체 좌우 및 전후 중량 분포
// ==================================================

export function calculateVesselBalance(
  placements = [],
) {
  if (!Array.isArray(placements)) {
    placements = [];
  }

  let totalKg = 0;
  let portKg = 0;
  let starboardKg = 0;
  let sternKg = 0;
  let bowKg = 0;

  let measuredVehicleCount = 0;
  let unknownVehicleCount = 0;

  for (const item of placements) {
    if (!item) {
      unknownVehicleCount += 1;
      continue;
    }

    if (
      item.status === 'UNLOADED' ||
      item.status === 'CANCELLED' ||
      item.status === 'NO_SHOW'
    ) {
      continue;
    }

    const { weightKg } = resolveVehicleWeight({
      actualWeightKg: item.actualWeightKg,
    });

    if (
      weightKg === null ||
      !Number.isFinite(item.xMm) ||
      !Number.isFinite(item.zMm)
    ) {
      unknownVehicleCount += 1;
      continue;
    }

    totalKg += weightKg;
    measuredVehicleCount += 1;

    // 좌현 및 우현
    if (item.zMm < 0) {
      portKg += weightKg;
    } else if (item.zMm > 0) {
      starboardKg += weightKg;
    } else {
      portKg += weightKg / 2;
      starboardKg += weightKg / 2;
    }

    // 선미 및 선수
    if (item.xMm < 0) {
      sternKg += weightKg;
    } else if (item.xMm > 0) {
      bowKg += weightKg;
    } else {
      sternKg += weightKg / 2;
      bowKg += weightKg / 2;
    }
  }

  const lateralDiffKg =
    Math.abs(portKg - starboardKg);

  const longitudinalDiffKg =
    Math.abs(bowKg - sternKg);

  const isComplete =
    unknownVehicleCount === 0;

  const lateralImbalancePct =
    totalKg > 0
      ? lateralDiffKg / totalKg * 100
      : 0;

  const longitudinalImbalancePct =
    totalKg > 0
      ? longitudinalDiffKg / totalKg * 100
      : 0;

  return {
    totalKg,
    portKg,
    starboardKg,
    sternKg,
    bowKg,

    measuredVehicleCount,
    unknownVehicleCount,
    isComplete,

    lateralImbalancePct,
    longitudinalImbalancePct,

    // 기존 화면 호환용 지표
    // 실제 선박 복원성 또는 안전성 판정 기준이 아님
    isLateralBalanced: isComplete
      ? lateralImbalancePct <= 15
      : null,

    isLongitudinalBalanced: isComplete
      ? longitudinalImbalancePct <= 20
      : null,
  };
}


// ==================================================
// 9. 기존 컴포넌트 호환용 함수
// ==================================================
// 아래 함수는 VesselDeckPreview.vue 수정 이후 제거 대상.
// 신규 차량별 점유 바닥에서는 사용하지 않는다.

export function createSlotLoadingZones({
  cols = DECK_SLOT_COLS,
  rows = DECK_SLOT_ROWS,
  defaultSlotMaxKg = null,
} = {}) {
  const startX =
    -FERRY_CONFIG.coveredDeckLengthMm;

  const endX =
    FERRY_CONFIG.openLoadingLengthMm;

  const usableWidth =
    FERRY_CONFIG.deckWidthMm - 300;

  const startZ = -usableWidth / 2;

  const cellW = (endX - startX) / cols;
  const cellD = usableWidth / rows;

  const sectorNames = [
    'A구역',
    'B구역',
    'C구역',
    'D구역',
    'E구역',
    'F구역',
  ];

  const slots = [];

  let order = 1;

  for (let r = 0; r < rows; r++) {
    for (let c = 0; c < cols; c++) {
      const minX = startX + cellW * c;
      const maxX = minX + cellW;

      const minZ = startZ + cellD * r;
      const maxZ = minZ + cellD;

      const rect = {
        minX,
        maxX,
        minZ,
        maxZ,
      };

      const code =
        `${String.fromCharCode(65 + c)}-0${r + 1}`;

      slots.push({
        id: `S-${String(order).padStart(2, '0')}`,

        slotCode: code,

        sectorIndex: c,

        sectorLabel:
          sectorNames[c] ?? `${c + 1}구역`,

        order,

        minX,
        maxX,
        minZ,
        maxZ,

        rectangles: [rect],

        areaMm2: rectArea(rect),

        // 임의의 슬롯당 14톤 제한 제거
        maxWeightKg: defaultSlotMaxKg,
      });

      order += 1;
    }
  }

  return slots;
}

export function createEqualLoadingZones({
  casing = CASING_CONFIG,
  axis = 'X',
} = {}) {
  const base = {
    minX: -FERRY_CONFIG.coveredDeckLengthMm,
    maxX: FERRY_CONFIG.openLoadingLengthMm,
    minZ: -FERRY_CONFIG.deckWidthMm / 2,
    maxZ: FERRY_CONFIG.deckWidthMm / 2,
  };

  const excluded =
    casingExclusionBounds(casing);

  const area =
    rectArea(base) -
    rectArea(intersectRect(base, excluded));

  const min = axis === 'Z'
    ? 'minZ'
    : 'minX';

  const max = axis === 'Z'
    ? 'maxZ'
    : 'maxX';

  const sliceArea = (from, to) => {
    const slice = {
      ...base,
      [min]: from,
      [max]: to,
    };

    return (
      rectArea(slice) -
      rectArea(intersectRect(slice, excluded))
    );
  };

  let from = base[min];

  return Array.from(
    { length: LOADING_ZONE_COUNT },
    (_, index) => {
      let to = base[max];

      if (index < LOADING_ZONE_COUNT - 1) {
        let lo = from;
        let hi = base[max];

        for (let i = 0; i < 48; i++) {
          const mid = (lo + hi) / 2;

          if (
            sliceArea(from, mid) <
            area / LOADING_ZONE_COUNT
          ) {
            lo = mid;
          } else {
            hi = mid;
          }
        }

        to = (lo + hi) / 2;
      }

      const slice = {
        ...base,
        [min]: from,
        [max]: to,
      };

      const rectangles =
        subtractRect(slice, excluded);

      const zone = {
        id: `A${index + 1}`,

        ...slice,

        rectangles,

        areaMm2: rectangles.reduce(
          (sum, rect) =>
            sum + rectArea(rect),
          0,
        ),

        maxWeightKg: null,
      };

      from = to;

      return zone;
    },
  );
}

export function calculatePreviewLoads(
  zones = [],
  placements = [],
) {
  return zones.map(zone => {
    const distributedVehicles = [];
    const occupiedVehicleIds = [];

    let partial = false;
    let occupiedAreaMm2 = 0;

    for (const item of placements) {
      const overlap =
        vehicleZoneOverlap(item, zone);

      if (overlap <= EPSILON) {
        continue;
      }

      const fullArea =
        item.lengthMm * item.widthMm;

      const ratio = fullArea > 0
        ? Math.min(1, overlap / fullArea)
        : 0;

      occupiedAreaMm2 += overlap;
      occupiedVehicleIds.push(item.id);

      if (Math.abs(overlap - fullArea) > 0.01) {
        partial = true;
      }

      const { weightKg } = resolveVehicleWeight({
        actualWeightKg: item.actualWeightKg,
      });

      distributedVehicles.push({
        ...item,

        actualWeightKg: weightKg === null
          ? null
          : weightKg * ratio,
      });
    }

    const areaMm2 =
      zone.areaMm2 ?? rectArea(zone);

    const areaM2 = areaMm2 / 1e6;

    const load = resolveDeckZoneLoad({
      zoneId: zone.id,
      vehicles: distributedVehicles,
      maxWeightKg: zone.maxWeightKg,
    });

    const loadDensityKgM2 =
      load.actualWeightKg !== null &&
      areaM2 > 0
        ? Math.round(
            load.actualWeightKg / areaM2,
          )
        : null;

    const maxDensityKgM2 =
      zone.maxWeightKg != null &&
      areaM2 > 0
        ? Math.round(
            zone.maxWeightKg / areaM2,
          )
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

      occupancyRate: areaMm2 > 0
        ? occupiedAreaMm2 / areaMm2 * 100
        : null,
    };
  });
}

export function summarizeSectorLoads(
  slotLoads = [],
) {
  const map = new Map();

  for (const slot of slotLoads) {
    const key =
      slot.sectorLabel ??
      slot.label ??
      '기타';

    const previous = map.get(key) ?? {
      id: `SEC-${key}`,
      zoneName: key,

      actualWeightKg: 0,
      maxWeightKg: 0,
      areaM2: 0,

      isWeightKnown: true,
      isLimitKnown: true,
    };

    if (slot.actualWeightKg == null) {
      previous.isWeightKnown = false;
    } else {
      previous.actualWeightKg +=
        slot.actualWeightKg;
    }

    if (slot.maxWeightKg == null) {
      previous.isLimitKnown = false;
    } else {
      previous.maxWeightKg +=
        slot.maxWeightKg;
    }

    previous.areaM2 += slot.areaM2 ?? 0;

    map.set(key, previous);
  }

  return [...map.values()].map(sector => {
    const actualWeightKg =
      sector.isWeightKnown
        ? sector.actualWeightKg
        : null;

    const maxWeightKg =
      sector.isLimitKnown
        ? sector.maxWeightKg
        : null;

    const loadPercent =
      actualWeightKg !== null &&
      maxWeightKg !== null &&
      maxWeightKg > 0
        ? actualWeightKg / maxWeightKg * 100
        : null;

    const loadDensityKgM2 =
      actualWeightKg !== null &&
      sector.areaM2 > 0
        ? Math.round(
            actualWeightKg / sector.areaM2,
          )
        : null;

    return {
      ...sector,

      actualWeightKg,
      maxWeightKg,

      loadPercent,
      loadDensityKgM2,
    };
  });
}

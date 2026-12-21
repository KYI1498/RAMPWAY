import {
  BoxGeometry,
  DoubleSide,
  CanvasTexture,
  EdgesGeometry,
  ExtrudeGeometry,
  Group,
  LineBasicMaterial,
  LineSegments,
  Mesh,
  MeshBasicMaterial,
  MeshStandardMaterial,
  PlaneGeometry,
  Shape,
} from 'three';

import {
  createVehicleModel,
  updateVehicleWeight,
  disposeVehicleModel,
} from './vehicleFactory.js';

import {
  resolveDeckLoadStyle,
  resolveDeckWeightStyle,
} from './deckWeightColor.js';
import { deckCoordinateCenter } from './placementRevisionCoordinates.js';

function createNoParkingMark(length, width, reason) {
  if (typeof document === 'undefined' || length <= 0 || width <= 0) return null;
  const canvas = document.createElement('canvas');
  const scale = 1024 / Math.max(length, width);
  canvas.width = Math.max(128, Math.round(length * scale));
  canvas.height = Math.max(128, Math.round(width * scale));
  const ctx = canvas.getContext('2d');
  if (!ctx) return null;
  const w = canvas.width, h = canvas.height;
  ctx.fillStyle = 'rgba(254, 226, 226, 0.22)';
  ctx.fillRect(0, 0, w, h);
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  ctx.fillStyle = '#b91c1c';
  ctx.strokeStyle = '#dc2626';
  const size = Math.min(w * 0.12, h * 0.12);
  const cy = h * 0.34;
  ctx.lineWidth = size * 0.18;
  ctx.beginPath();
  ctx.arc(w / 2, cy, size, 0, Math.PI * 2);
  ctx.moveTo(w / 2 - size * 0.7, cy - size * 0.7);
  ctx.lineTo(w / 2 + size * 0.7, cy + size * 0.7);
  ctx.stroke();
  const fit = (text, maxWidth, maxHeight, y, bold) => {
    let fontSize = maxHeight;
    do {
      ctx.font = `${bold ? 'bold ' : ''}${fontSize}px sans-serif`;
      fontSize--;
    } while (ctx.measureText(text).width > maxWidth && fontSize > 8);
    ctx.fillText(text, w / 2, y);
  };
  fit('주차 금지', w * 0.90, h * 0.22, h * 0.57, true);
  if (reason) fit(reason, w * 0.90, h * 0.10, h * 0.76, false);
  const mark = new Mesh(
    new PlaneGeometry(length, width),
    new MeshBasicMaterial({ map: new CanvasTexture(canvas), transparent: true, depthWrite: false, side: DoubleSide }),
  );
  mark.rotation.x = -Math.PI / 2;
  return mark;
}

// ==================================================
// 1. 선박 기본 설정
// ==================================================

// DB 제원이 없는 기존 미리보기용 기본 설정
// 실제 선박 렌더링은 DB dimensions를 우선 사용한다.
export const FERRY_CONFIG = Object.freeze({
  lengthMm: 56470,
  widthMm: 13500,

  deckLengthMm: 38670,
  deckWidthMm: 12175,

  loadingLengthMm: 32670,
  coveredDeckLengthMm: 19335,
  openDeckLengthMm: 19335,
  openLoadingLengthMm: 13335,

  maneuverLengthMm: 6000,

  casingLengthMm: 7000,
  casingWidthMm: 1600,

  casingEntranceClearanceMm: 1000,
  casingLeftClearanceMm: 600,
  casingRightClearanceMm: 600,

  coveredDeckMaxHeightMm: 3000,
  openDeckMaxHeightMm: 4500,
  minimumVehicleGapMm: 600,
  facilityClearanceMm: 1000,

  deckSurfaceY: 0,
});

export const FERRY_DISPLAY_CONFIG = Object.freeze({
  compactBowApproachMm: 3200,

  vehicleDisplayScale: 0.8,
  vehicleFootprintScale: 1,

  footprintSurfaceY: 0.015,
  footprintThickness: 0.004,
});

export const CASING_CONFIG = Object.freeze({
  sternOffsetMm: 0,
  heightMm: null,
  previewHeightMm: 2100,
});

// Visual-only elevation for the upper-deck illustration. It is not vessel data.
export const COVERED_DECK_SCHEMATIC_DISPLAY_ELEVATION_M = 4.2;


// ==================================================
// 2. 공통 숫자 검증
// ==================================================

function positiveNumber(value) {
  return (
    typeof value === 'number' &&
    Number.isFinite(value) &&
    value > 0
  );
}

function finiteNumber(value) {
  return (
    typeof value === 'number' &&
    Number.isFinite(value)
  );
}


// ==================================================
// 3. DB 선박 제원 및 좌표 변환
// ==================================================

export function resolveSceneDimensions(vessel, deck) {
  if (!vessel || !deck) {
    return null;
  }

  const lengthMm = Number(vessel.lengthMm);
  const widthMm = Number(vessel.widthMm);

  const deckLengthMm = Number(deck.lengthMm);
  const deckWidthMm = Number(deck.widthMm);
  const deckHeightMm = Number(deck.heightMm);

  if (
    ![
      lengthMm,
      widthMm,
      deckLengthMm,
      deckWidthMm,
      deckHeightMm,
    ].every(positiveNumber)
  ) {
    return null;
  }

  const layout = deck.layoutData;
  const points = layout?.boundary;

  if (
    !Array.isArray(points) ||
    points.length < 3 ||
    !points.every(point =>
      Array.isArray(point) &&
      Number.isFinite(point[0]) &&
      Number.isFinite(point[1])
    )
  ) {
    return null;
  }

  const axes = layout.coordinate_system;
  const stern40 = layout.profile === 'STERN_40';

  if (
    stern40 &&
    (
      layout.unit !== 'mm' ||
      axes?.x_axis !== 'TRANSVERSE' ||
      axes?.y_axis !== 'HEIGHT' ||
      axes?.z_axis !== 'BOW_TO_STERN' ||
      axes.origin?.length !== 3 ||
      !axes.origin.every(value => value === 0)
    )
  ) {
    return null;
  }

  const dimensions = {
    lengthMm,
    widthMm,
    // 선체 깊이는 외형에만 사용하며 갑판 높이 검증에는 사용하지 않는다.
    hullDepthMm: positiveNumber(Number(vessel.depthMm)) ? Number(vessel.depthMm) : null,
    deckLengthMm,
    deckWidthMm,
    deckHeightMm,
    layout,
    stern40,
  };

  dimensions.heightZones = resolveDisplayHeightZones(dimensions);

  const boundary = points.map(([x, second]) => {
    const position = resolveScenePosition(
      dimensions,
      x,
      second,
    );

    return [
      position.xMm / 1000,
      position.zMm / 1000,
    ];
  });

  return {
    ...dimensions,
    boundary,
  };
}

export function resolveScenePosition(
  dimensions,
  x,
  second,
) {
  // DB:
  // X = 좌우 방향
  // Z = 선수에서 선미 방향
  //
  // Three.js:
  // X = 선미에서 선수 방향
  // Z = 좌우 방향

  const center = deckCoordinateCenter(dimensions);
  if (dimensions.stern40) {
    return {
      xMm: center.second - second,
      zMm: x - center.first,
    };
  }

  return {
    xMm: x - center.first,
    zMm: second - center.second,
  };
}

/**
 * Resolve the two visible STERN_40 height areas from scene geometry.
 * The restricted stern range and boundary come from DB layout_data; the bow
 * area's 4.5 m limit comes from the DB deck height and its start from DB lanes.
 */
export function resolveDisplayHeightZones(dimensions) {
  const layout = dimensions?.layout;
  if (!dimensions?.stern40 || !layout) {
    return layout?.height_zones ?? [];
  }

  const restricted = layout.height_zones?.find(zone => zone.id === 'STERN_RESTRICTED');
  const boundary = layout.boundary;
  const lanes = layout.lanes ?? [];
  const parking = layout.parking_boundary ?? [];
  if (!restricted || !Array.isArray(boundary)) {
    return [];
  }

  const transverse = boundary.map(point => point[0]).filter(Number.isFinite);
  const laneStarts = lanes.map(lane => Number(lane.z_start_mm)).filter(Number.isFinite);
  const laneEnds = lanes.map(lane => Number(lane.z_end_mm)).filter(Number.isFinite);
  const xMin = Math.min(...transverse);
  const xMax = Math.max(...transverse);
  const parkingZ = parking.map(point => point?.[1]).filter(Number.isFinite);
  const parkingStartMm = Math.min(...(parkingZ.length ? parkingZ : laneStarts));
  const boundaryMm = Number(restricted.z_min_mm);
  const restrictedEndMm = Number(restricted.z_max_mm);
  const parkingEndMm = Math.max(...(parkingZ.length ? parkingZ : laneEnds));
  const coveredEndMm = Math.min(restrictedEndMm, parkingEndMm);
  const openMaxHeightMm = Number(dimensions.deckHeightMm);
  const coveredMaxHeightMm = Number(restricted.max_height_mm);
  if (![xMin, xMax, parkingStartMm, boundaryMm, restrictedEndMm, parkingEndMm,
    openMaxHeightMm, coveredMaxHeightMm].every(Number.isFinite)
    || xMax <= xMin || boundaryMm <= parkingStartMm || coveredEndMm <= boundaryMm
    || openMaxHeightMm <= coveredMaxHeightMm) {
    return [];
  }
  const parkingLengthMm = parkingEndMm - parkingStartMm;

  return [
    {
      id: 'BOW_OPEN',
      name: '선수 높이 구역',
      x_min_mm: xMin,
      x_max_mm: xMax,
      z_min_mm: parkingStartMm,
      z_max_mm: boundaryMm,
      max_height_mm: openMaxHeightMm,
      share_percent: (boundaryMm - parkingStartMm) / parkingLengthMm * 100,
      height_source: parkingZ.length ? 'DB_DECK_HEIGHT_AND_PARKING_BOUNDARY' : 'DB_DECK_HEIGHT_AND_LANE_LAYOUT',
    },
    {
      ...restricted,
      name: restricted.name ?? '선미 높이 제한 구역',
      x_min_mm: xMin,
      x_max_mm: xMax,
      z_max_mm: coveredEndMm,
      share_percent: (coveredEndMm - boundaryMm) / parkingLengthMm * 100,
      height_source: 'DB_LAYOUT_HEIGHT_ZONE',
    },
  ];
}


// ==================================================
// 4. 중앙 케이싱 및 안전구역
// ==================================================

export function casingBounds(
  config = CASING_CONFIG,
  dimensions = FERRY_CONFIG,
) {
  const minX =
    -dimensions.deckLengthMm / 2 +
    (config.sternOffsetMm ?? 0);

  const casingLengthMm =
    config.lengthMm ??
    FERRY_CONFIG.casingLengthMm;

  const casingWidthMm =
    config.widthMm ??
    FERRY_CONFIG.casingWidthMm;

  return {
    minX,
    maxX: minX + casingLengthMm,
    minZ: -casingWidthMm / 2,
    maxZ: casingWidthMm / 2,
  };
}

export function casingExclusionBounds(
  config = CASING_CONFIG,
  dimensions = FERRY_CONFIG,
) {
  const bounds = casingBounds(
    config,
    dimensions,
  );

  return {
    minX: bounds.minX,

    maxX:
      bounds.maxX +
      FERRY_CONFIG.casingEntranceClearanceMm,

    minZ:
      bounds.minZ -
      FERRY_CONFIG.casingLeftClearanceMm,

    maxZ:
      bounds.maxZ +
      FERRY_CONFIG.casingRightClearanceMm,
  };
}

const casingExclusion = casingExclusionBounds();

export const LOADING_AREA_M2 = (
  FERRY_CONFIG.loadingLengthMm *
  FERRY_CONFIG.deckWidthMm -

  (
    casingExclusion.maxX -
    casingExclusion.minX
  ) *
  (
    casingExclusion.maxZ -
    casingExclusion.minZ
  )
) / 1e6;

export const DECK_HEIGHT_ZONES = Object.freeze([
  Object.freeze({
    id: 'COVERED',

    minXmm:
      -FERRY_CONFIG.coveredDeckLengthMm,

    maxXmm: 0,

    maxHeightMm:
      FERRY_CONFIG.coveredDeckMaxHeightMm,
  }),

  Object.freeze({
    id: 'OPEN',

    minXmm: 0,

    maxXmm:
      FERRY_CONFIG.openLoadingLengthMm,

    maxHeightMm: null,
  }),
]);


// ==================================================
// 5. DB 제한구역 좌표 변환
// ==================================================

export function resolveLayoutRectangle(
  dimensions,
  zone,
) {
  if (!zone) {
    return null;
  }

  const polygonX = (dimensions.layout?.boundary ?? [])
    .map(point => Number(point?.[0]))
    .filter(Number.isFinite);
  const xMin = Number(zone.x_min_mm ?? (polygonX.length ? Math.min(...polygonX) : NaN));
  const xMax = Number(zone.x_max_mm ?? (polygonX.length ? Math.max(...polygonX) : NaN));
  const zMin = Number(zone.z_min_mm);
  const zMax = Number(zone.z_max_mm);

  if (
    ![
      xMin,
      xMax,
      zMin,
      zMax,
    ].every(Number.isFinite) ||

    xMax <= xMin ||
    zMax <= zMin
  ) {
    return null;
  }

  const first = resolveScenePosition(
    dimensions,
    xMin,
    zMin,
  );

  const second = resolveScenePosition(
    dimensions,
    xMax,
    zMax,
  );

  return {
    minX: Math.min(first.xMm, second.xMm),
    maxX: Math.max(first.xMm, second.xMm),

    minZ: Math.min(first.zMm, second.zMm),
    maxZ: Math.max(first.zMm, second.zMm),
  };
}

function isCasingObstacle(obstacle) {
  const identity = [
    obstacle?.id,
    obstacle?.type,
    obstacle?.name,
    obstacle?.label,
  ]
    .filter(Boolean)
    .join(' ')
    .toUpperCase();

  return (
    identity.includes('CASING') ||
    identity.includes('STAIR') ||
    identity.includes('케이싱') ||
    identity.includes('계단')
  );
}

function resolveCasingGeometry(
  dimensions,
  casingConfig,
) {
  if (dimensions.boundary) {
    const obstacles =
      dimensions.layout?.obstacles ?? [];

    const obstacle = obstacles.find(
      isCasingObstacle,
    );

    if (!obstacle) {
      return null;
    }

    const bounds = resolveLayoutRectangle(
      dimensions,
      obstacle,
    );

    if (!bounds) {
      return null;
    }

    const exclusion = resolveLayoutRectangle(
      dimensions,
      obstacle.exclusion_zone,
    );

    return {
      bounds,

      exclusion: exclusion ?? {
        minX: bounds.minX,

        maxX:
          bounds.maxX +
          FERRY_CONFIG.casingEntranceClearanceMm,

        minZ:
          bounds.minZ -
          FERRY_CONFIG.casingLeftClearanceMm,

        maxZ:
          bounds.maxZ +
          FERRY_CONFIG.casingRightClearanceMm,
      },

      obstacle,
    };
  }

  return {
    bounds: casingBounds(
      casingConfig,
      dimensions,
    ),

    exclusion: casingExclusionBounds(
      casingConfig,
      dimensions,
    ),

    obstacle: null,
  };
}


// ==================================================
// 6. Three.js 공통 모델 생성
// ==================================================

function piece(
  parent,
  geometry,
  color,
  x = 0,
  y = 0,
  z = 0,
) {
  const material = new MeshStandardMaterial({
    color,
    roughness: 0.55,
    metalness: 0.05,
  });

  const mesh = new Mesh(
    geometry,
    material,
  );

  mesh.position.set(x, y, z);

  mesh.castShadow = true;
  mesh.receiveShadow = true;

  parent.add(mesh);

  return mesh;
}

function box(
  parent,
  width,
  height,
  depth,
  color,
  x = 0,
  y = 0,
  z = 0,
) {
  return piece(
    parent,
    new BoxGeometry(
      width,
      height,
      depth,
    ),
    color,
    x,
    y,
    z,
  );
}

function contour(
  points,
  depth,
  bevel = 0,
) {
  const shape = new Shape();

  shape.moveTo(...points[0]);

  points
    .slice(1)
    .forEach(point => {
      shape.lineTo(...point);
    });

  shape.closePath();

  return new ExtrudeGeometry(shape, {
    depth,

    bevelEnabled: bevel > 0,
    bevelSize: bevel,
    bevelThickness: bevel,
    bevelSegments: 2,

    steps: 1,
  }).translate(
    0,
    0,
    -depth / 2,
  );
}


// ==================================================
// 7. 안전구역 바닥 생성
// ==================================================

function createSafetySurface(
  parent,
  bounds,
  {
    name = 'SAFETY_SURFACE',
    color = 0xfee2e2,
    outlineColor = 0xef4444,
    opacity = 0.65,
  } = {},
) {
  if (!bounds) {
    return null;
  }

  const length =
    (bounds.maxX - bounds.minX) / 1000;

  const width =
    (bounds.maxZ - bounds.minZ) / 1000;

  if (
    !positiveNumber(length) ||
    !positiveNumber(width)
  ) {
    return null;
  }

  const x =
    (bounds.minX + bounds.maxX) / 2000;

  const z =
    (bounds.minZ + bounds.maxZ) / 2000;

  const group = new Group();

  group.name = name;

  const surface = box(
    group,
    length,
    0.014,
    width,
    color,
    x,
    0.022,
    z,
  );

  surface.castShadow = false;

  surface.material.transparent = opacity < 1;
  surface.material.opacity = opacity;
  surface.material.depthWrite = opacity === 1;

  const outlineGeometry = new EdgesGeometry(
    new BoxGeometry(
      length,
      0.016,
      width,
    ),
  );

  const outline = new LineSegments(
    outlineGeometry,

    new LineBasicMaterial({
      color: outlineColor,
    }),
  );

  outline.position.set(
    x,
    0.026,
    z,
  );

  group.add(outline);
  parent.add(group);

  return group;
}


// ==================================================
// 8. 중앙 케이싱 및 입체 계단 복구
// ==================================================

function createCenterCasingStairwell(
  parent,
  geometry,
) {
  if (!geometry?.bounds) {
    return null;
  }

  const casing = geometry.bounds;
  const exclusion = geometry.exclusion;

  const group = new Group();

  group.name = 'CENTER_CASING_STAIRWELL';

  const centerX =
    (casing.minX + casing.maxX) / 2000;

  const centerZ =
    (casing.minZ + casing.maxZ) / 2000;

  const lenM =
    (casing.maxX - casing.minX) / 1000;

  const widM =
    (casing.maxZ - casing.minZ) / 1000;

  if (
    lenM <= 0.5 ||
    widM <= 0.3
  ) {
    return null;
  }

  // 케이싱 안전구역
  createSafetySurface(
    group,
    exclusion,
    {
      name: 'CASING_SAFETY_ZONE',
      color: 0xfee2e2,
      outlineColor: 0xef4444,
      opacity: 0.65,
    },
  );

  // 좌우 측벽
  for (const side of [-1, 1]) {
    const wallZ =
      centerZ +
      side * (widM / 2 - 0.07);

    box(
      group,
      lenM,
      0.72,
      0.14,
      0x475569,
      centerX,
      0.38,
      wallZ,
    );

    // 노란색 안전 난간
    box(
      group,
      lenM,
      0.07,
      0.14,
      0xfacc15,
      centerX,
      0.76,
      wallZ,
    );
  }

  // 선미 방향으로 올라가는 계단
  const stepCount = 11;

  const stepDepth =
    (lenM - 0.5) / stepCount;

  const startX =
    casing.maxX / 1000 - 0.35;

  for (let i = 0; i < stepCount; i++) {
    const stepHeight =
      0.14 + i * 0.11;

    const stepX =
      startX -
      i * stepDepth -
      stepDepth / 2;

    box(
      group,
      stepDepth * 0.92,
      stepHeight,
      widM - 0.28,
      0x64748b,
      stepX,
      stepHeight / 2 + 0.02,
      centerZ,
    );

    // 계단 끝 미끄럼 방지 표시
    box(
      group,
      Math.min(0.06, stepDepth * 0.2),
      0.02,
      widM - 0.3,
      0xfef08a,
      stepX + stepDepth * 0.42,
      stepHeight + 0.025,
      centerZ,
    );
  }

  // 상부 계단참
  const landingLength =
    Math.min(0.65, lenM * 0.15);

  box(
    group,
    landingLength,
    1.35,
    widM,
    0x334155,

    casing.minX / 1000 +
    landingLength / 2,

    0.695,
    centerZ,
  );

  parent.add(group);

  return group;
}


// ==================================================
// 9. DB 기반 갑판 제한구역 표시
// ==================================================

function addStern40Markers(
  ferry,
  dimensions,
  casingGeometry,
) {
  const layout = dimensions.layout;

  function mark(
    zone,
    color,
    opacity,
    height = 0.018,
  ) {
    const bounds = resolveLayoutRectangle(
      dimensions,
      zone,
    );

    if (!bounds) {
      return;
    }

    const length =
      (bounds.maxX - bounds.minX) / 1000;

    const width =
      (bounds.maxZ - bounds.minZ) / 1000;

    const centerX =
      (bounds.minX + bounds.maxX) / 2000;

    const centerZ =
      (bounds.minZ + bounds.maxZ) / 2000;

    const mesh = box(
      ferry,
      length,
      height,
      width,
      color,
      centerX,
      height / 2 + 0.012,
      centerZ,
    );

    mesh.name =
      zone.id ?? 'DECK_LAYOUT_MARKER';

    mesh.castShadow = height > 0.1;

    mesh.material.opacity = opacity;
    mesh.material.transparent = opacity < 1;
    mesh.material.depthWrite = opacity === 1;
    return mesh;
  }

  // 금지구역의 목적과 도면상 길이를 경계와 함께 표시한다.
  for (const zone of layout.restricted_zones ?? []) {
    const bounds = resolveLayoutRectangle(dimensions, zone);
    if (!bounds) continue;
    const outline = new LineSegments(
      new EdgesGeometry(new BoxGeometry(
        (bounds.maxX - bounds.minX) / 1000,
        0.025,
        (bounds.maxZ - bounds.minZ) / 1000,
      )),
      new LineBasicMaterial({ color: 0xef4444 }),
    );
    outline.name = `${zone.id ?? 'NO_PARKING'}_OUTLINE`;
    outline.position.set(
      (bounds.minX + bounds.maxX) / 2000,
      0.045,
      (bounds.minZ + bounds.maxZ) / 2000,
    );
    ferry.add(outline);

    const length = Number(zone.z_max_mm) - Number(zone.z_min_mm);
    const reason = zone.id === 'BOW_MOVEMENT_ZONE' ? '승하선 이동·회전 공간' : (zone.name ?? '배치 제한구역');
    const label = createNoParkingMark(
      (bounds.maxX - bounds.minX) / 1000,
      (bounds.maxZ - bounds.minZ) / 1000,
      reason + (Number.isFinite(length) && length > 0 ? ' · ' + length.toLocaleString('ko-KR') + ' mm' : ''),
    );
    if (label) {
      label.name = `${zone.id ?? 'NO_PARKING'}_LABEL`;
      label.position.set((bounds.minX + bounds.maxX) / 2000, 0.075, (bounds.minZ + bounds.maxZ) / 2000);
      ferry.add(label);
    }
  }

  // 실제 장애물
  for (const obstacle of layout.obstacles ?? []) {
    // 중앙 케이싱은 입체 계단으로 별도 생성
    if (
      casingGeometry?.obstacle === obstacle
    ) {
      continue;
    }

    if (obstacle.exclusion_zone) {
      mark(
        {
          id: `${obstacle.id}_SAFETY`,
          ...obstacle.exclusion_zone,
        },
        0xef4444,
        0.4,
      );
    }

    mark(
      obstacle,
      0x64748b,
      1,
      0.05,
    );
  }

  // 기존 높이 제한 경계 표시
  const restricted =
    dimensions.heightZones?.find(
      zone => zone.id === 'STERN_RESTRICTED',
    ) ?? layout.height_zones?.find(zone => zone.id === 'STERN_RESTRICTED');

  if (restricted) {
    // Keep the covered footprint visible independently of the roof toggle.
    const footprint = mark(restricted, 0xfbbf24, 0.24);
    if (footprint) {
      const outline = new LineSegments(
        new EdgesGeometry(footprint.geometry),
        new LineBasicMaterial({ color: 0x927544 }),
      );
      outline.name = 'COVERED_DECK_FLOOR_OUTLINE';
      outline.position.copy(footprint.position);
      ferry.add(outline);
    }
  }

  if (restricted && Number.isFinite(restricted.z_min_mm)) {
    mark({
      id: 'COVERED_DECK_BOUNDARY',
      x_min_mm: Math.min(...layout.boundary.map(point => point[0])),
      x_max_mm: Math.max(...layout.boundary.map(point => point[0])),
      z_min_mm: restricted.z_min_mm - 35,
      z_max_mm: restricted.z_min_mm + 35,
    }, 0x475569, 1);
  }
}


// ==================================================
// 10. 기본 미리보기 제한구역
// ==================================================

function addDeckZoneMarkers(
  ferry,
  dimensions = FERRY_CONFIG,
) {
  const bow =
    dimensions.deckLengthMm / 2000;

  const maneuverStart =
    bow -
    FERRY_CONFIG.maneuverLengthMm / 1000;

  const halfWidth =
    dimensions.deckWidthMm / 2000;

  const marker = new LineSegments(
    new EdgesGeometry(new BoxGeometry(bow - maneuverStart, 0.025, halfWidth * 2)),
    new LineBasicMaterial({ color: 0xef4444 }),
  );
  marker.name = 'BOW_MANEUVER_NO_PARKING_OUTLINE';
  marker.position.set((bow + maneuverStart) / 2, 0.045, 0);
  ferry.add(marker);

  const label = createNoParkingMark(bow - maneuverStart, halfWidth * 2,
    '승하선 이동·회전 공간 · ' + FERRY_CONFIG.maneuverLengthMm.toLocaleString('ko-KR') + ' mm');
  if (label) {
    label.position.set((bow + maneuverStart) / 2, 0.075, 0);
    label.name = 'BOW_MANEUVER_NO_PARKING_LABEL';
    ferry.add(label);
  }
}


// ==================================================
// 11. 상부 갑판 지붕
// ==================================================

function createCoveredDeckRoof(
  dimensions = FERRY_CONFIG,
) {
  let length =
    FERRY_CONFIG.coveredDeckLengthMm / 1000;

  let width =
    dimensions.deckWidthMm / 1000;

  let centerX = -length / 2;
  let centerZ = 0;

  if (dimensions.boundary) {
    const restricted = dimensions.heightZones?.find(zone => zone.id === 'STERN_RESTRICTED')
      ?? dimensions.layout?.height_zones?.find(zone => zone.id === 'STERN_RESTRICTED');

    if (!restricted) {
      return null;
    }

    const bounds = resolveLayoutRectangle(
      dimensions,
      restricted,
    );

    if (!bounds) {
      return null;
    }

    length =
      (bounds.maxX - bounds.minX) / 1000;

    width =
      (bounds.maxZ - bounds.minZ) / 1000;

    centerX =
      (bounds.minX + bounds.maxX) / 2000;

    centerZ =
      (bounds.minZ + bounds.maxZ) / 2000;
  }

  const roof = new Group();
  const surface = new Mesh(
    new PlaneGeometry(length, width),
    new MeshStandardMaterial({
      color: 0xfbbf24,
      transparent: false,
      opacity: 1,
      depthWrite: true,
      side: DoubleSide,
      roughness: 0.85,
    }),
  );
  surface.name = 'COVERED_UPPER_DECK_SURFACE';
  surface.rotation.x = -Math.PI / 2;
  surface.position.set(
    centerX,
    COVERED_DECK_SCHEMATIC_DISPLAY_ELEVATION_M,
    centerZ,
  );
  surface.castShadow = false;
  surface.userData = {
    physicalElevationKnown: false,
    physicalThicknessMm: null,
    displayOnlyElevationM: COVERED_DECK_SCHEMATIC_DISPLAY_ELEVATION_M,
    lowerVehicleHeightLimitMm: dimensions.heightZones?.find(
      zone => zone.id === 'STERN_RESTRICTED',
    )?.max_height_mm ?? null,
  };
  roof.add(surface);

  const outline = new LineSegments(
    new EdgesGeometry(surface.geometry),
    new LineBasicMaterial({ color: 0x9a6700 }),
  );
  outline.name = 'COVERED_UPPER_DECK_OUTLINE';
  outline.rotation.copy(surface.rotation);
  outline.position.copy(surface.position);
  outline.position.y += 0.002;
  roof.add(outline);

  roof.name = 'COVERED_DECK_ROOF';
  roof.visible = false;

  return roof;
}

function createSternSideStairs(ferry, dimensions) {
  const deckLength = dimensions.deckLengthMm / 1000;
  const deckWidth = dimensions.deckWidthMm / 1000;
  const group = new Group();
  group.name = 'STERN_SIDE_STAIRS';
  const stepCount = 7;
  const stairLength = 2.45;
  const stepDepth = stairLength / stepCount;
  const sideOffset = Math.max(0.8, deckWidth / 2 - 1.05);

  // 선미 양쪽의 계단은 모델의 선미 방향에 맞춰 갑판 가장자리에 둔다.
  for (const side of [-1, 1]) {
    for (let index = 0; index < stepCount; index += 1) {
      const rise = 0.13 + index * 0.105;
      const step = box(
        group,
        stepDepth * 1.04,
        rise,
        0.92,
        index % 2 ? 0x94a3b8 : 0x64748b,
        -deckLength / 2 + 0.25 + (index + 0.5) * stepDepth,
        rise / 2 + 0.025,
        side * sideOffset,
      );
      step.name = `STERN_STAIR_${side}_${index + 1}`;
    }
    box(
      group,
      0.52,
      0.08,
      1.05,
      0x475569,
      -deckLength / 2 + stairLength + 0.12,
      0.78,
      side * sideOffset,
    );
  }
  ferry.add(group);
  return group;
}


// ==================================================
// 12. 선박 좌우 난간
// ==================================================

function createFerryRailings(
  ferry,
  sternX,
  bowCurveStart,
  width,
) {
  const railings = new Group();

  const startX = sternX + 0.4;
  const endX = bowCurveStart;

  const railLength = endX - startX;

  if (railLength <= 0) {
    return;
  }

  const centerX =
    (startX + endX) / 2;

  for (const side of [-1, 1]) {
    const z =
      side * (width / 2 - 0.16);

    box(
      railings,
      railLength,
      0.26,
      0.22,
      0xffffff,
      centerX,
      0.72,
      z,
    );

    for (
      let x = startX;
      x <= endX;
      x += 1.45
    ) {
      box(
        railings,
        0.09,
        0.88,
        0.09,
        0xcbd5e1,
        x,
        0.46,
        z,
      );
    }

    box(
      railings,
      railLength,
      0.08,
      0.12,
      0xf8fafc,
      centerX,
      0.92,
      z,
    );
  }

  railings.name = 'FERRY_RAILINGS';

  ferry.add(railings);
}


// ==================================================
// 13. 선박 조타실
// ==================================================

function createFerryBridgeRight(
  ferry,
  bowX,
) {
  const bridge = new Group();

  const x = bowX - 4.4;

  box(
    bridge,
    3.6,
    1.5,
    7.6,
    0xf1f5f9,
    x,
    0.75,
    0,
  );

  box(
    bridge,
    3.1,
    1.25,
    6.2,
    0xffffff,
    x + 0.2,
    2.12,
    0,
  );

  box(
    bridge,
    3.5,
    0.18,
    6.6,
    0xf8fafc,
    x + 0.2,
    2.82,
    0,
  );

  for (let i = 0; i < 6; i++) {
    box(
      bridge,
      0.05,
      0.62,
      0.78,
      0x1d4ed8,
      x - 1.36,
      2.18,
      (i - 2.5) * 0.96,
    );
  }

  for (const side of [-1, 1]) {
    for (let i = 0; i < 2; i++) {
      box(
        bridge,
        0.85,
        0.58,
        0.05,
        0x1d4ed8,
        x - 0.3 + i * 1.1,
        2.18,
        side * 3.11,
      );
    }
  }

  box(
    bridge,
    0.14,
    1.5,
    0.14,
    0xcbd5e1,
    x + 0.3,
    3.6,
    0,
  );

  box(
    bridge,
    0.12,
    0.09,
    1.7,
    0xcbd5e1,
    x + 0.3,
    4.25,
    0,
  );

  box(
    bridge,
    0.10,
    0.08,
    1.1,
    0xcbd5e1,
    x + 0.3,
    3.85,
    0,
  );

  bridge.name = 'FERRY_BRIDGE';

  ferry.add(bridge);

  return bridge;
}


// ==================================================
// 14. 선수 중앙 승하선 램프
// ==================================================

function createFerryRampBow(
  ferry,
  dimensions,
  bowX,
  open = false,
) {
  const ramp = new Group();

  ramp.name = 'FERRY_RAMP';

  // 실제 램프 제원이 확인되지 않은 경우
  // 기존 모델의 시각화용 규격을 사용한다.
  const rampLength = 4.6;
  const rampWidth = Math.min(
    5.8,
    dimensions.deckWidthMm / 1000,
  );

  const deckBow =
    dimensions.deckLengthMm / 2000;

  const approachLength =
    Math.max(0, bowX - deckBow);

  // 갑판에서 램프로 이어지는 중앙 진입로
  if (approachLength > 0) {
    const approach = box(
      ferry,
      approachLength,
      0.08,
      rampWidth,
      0x64748b,

      deckBow + approachLength / 2,

      -0.04,
      0,
    );

    approach.name = 'BOW_RAMP_APPROACH';
  }

  // 램프 본체
  const surface = box(
    ramp,
    rampLength,
    0.16,
    rampWidth,
    0x64748b,
    rampLength / 2,
    0,
    0,
  );

  surface.name = 'RAMP_SURFACE';

  // 진입 방향 화살표
  const arrow = contour(
    [
      [1.1, -0.22],
      [-0.15, -0.22],
      [-0.15, -0.56],
      [-1.05, 0],
      [-0.15, 0.56],
      [-0.15, 0.22],
      [1.1, 0.22],
    ],
    0.02,
  );

  const arrowMesh = piece(
    ramp,
    arrow,
    0xffffff,
    rampLength / 2,
    0.09,
    0,
  );

  arrowMesh.rotation.x = -Math.PI / 2;

  // 램프 양쪽 끝 안전 표시
  for (const end of [-1, 1]) {
    const stripeCount = 10;

    const stripeWidth =
      rampWidth / stripeCount;

    for (
      let index = 0;
      index < stripeCount;
      index++
    ) {
      box(
        ramp,
        0.48,
        0.06,
        stripeWidth,

        index % 2 === 0
          ? 0xfacc15
          : 0x1e293b,

        rampLength / 2 + end * (rampLength / 2 - 0.25),

        0.09,

        (
          index -
          (stripeCount - 1) / 2
        ) * stripeWidth,
      );
    }
  }

  // 좌우 안전 턱
  for (const side of [-1, 1]) {
    box(
      ramp,
      rampLength,
      0.18,
      0.18,
      0xfacc15,
      rampLength / 2,
      0.14,

      side * (rampWidth / 2 - 0.09),
    );
  }

  // 선수 중앙에 배치
  ramp.position.set(
    bowX,
    0,
    0,
  );

  const openRotationZ = -0.18;
  const closedRotationZ = Math.PI * 0.46;
  ramp.rotation.z = open ? openRotationZ : closedRotationZ;

  ramp.userData = {
    visualOnly: true,
    lengthMm: rampLength * 1000,
    widthMm: rampWidth * 1000,
    hingeX: bowX,
    approachLengthMm: approachLength * 1000,
    openRotationZ,
    closedRotationZ,
  };

  ferry.add(ramp);

  return ramp;
}


// ==================================================
// 15. 실제 갑판 면적 계산
// ==================================================

function calculateBoundaryArea(boundary) {
  if (
    !Array.isArray(boundary) ||
    boundary.length < 3
  ) {
    return null;
  }

  const sum = boundary.reduce(
    (total, point, index) => {
      const next =
        boundary[
          (index + 1) % boundary.length
        ];

      return (
        total +
        point[0] * next[1] -
        next[0] * point[1]
      );
    },
    0,
  );

  return Math.abs(sum) / 2;
}


// ==================================================
// 16. 선박 전체 모델 생성
// ==================================================

function createRealScaleFerry(
  casingConfig,
  compactBow = true,
  dimensions = FERRY_CONFIG,
  rampOpen = false,
  showSternSideStairs = true,
) {
  const ferry = new Group();

  const length =
    dimensions.lengthMm / 1000;

  const width =
    dimensions.widthMm / 1000;

  const deckLength =
    dimensions.deckLengthMm / 1000;

  const deckWidth =
    dimensions.deckWidthMm / 1000;

  const halfWidth = width / 2;
  const hullEnvelope = resolveHullEnvelope(dimensions, compactBow);
  const { sternX, bowX, bowCurveStart } = hullEnvelope;
  const sternHalfWidth = hullEnvelope.sternHalfWidth;

  // 선체 외곽선
  const outline = new Shape();

  outline.moveTo(
    sternX,
    -sternHalfWidth,
  );

  outline.lineTo(
    bowCurveStart,
    -halfWidth,
  );

  outline.quadraticCurveTo(
    bowX - 1.2,
    -halfWidth * 0.85,
    bowX,
    0,
  );

  outline.quadraticCurveTo(
    bowX - 1.2,
    halfWidth * 0.85,
    bowCurveStart,
    halfWidth,
  );

  outline.lineTo(
    sternX,
    sternHalfWidth,
  );

  outline.closePath();

  const profile = outline
    .getPoints(12)
    .map(({ x, y }) => [x, y]);

  // 하부 선체
  const hullDepth = positiveNumber(dimensions.hullDepthMm) ? dimensions.hullDepthMm / 1000 : null;
  const lowerHullDepth = hullDepth == null ? 1.4 : Math.max(0.01, hullDepth - 0.15);
  const hull = piece(
    ferry,
    contour(profile, lowerHullDepth, 0.25),
    0x1a56db,
    0,
    hullDepth == null ? -1.25 : -hullDepth + 0.15,
    0,
  );

  hull.rotation.x = -Math.PI / 2;

  // 상부 선체
  const upperHull = piece(
    ferry,
    contour(profile, 0.9, 0.15),
    0xf8fafc,
    0,
    -0.58,
    0,
  );

  upperHull.rotation.x = -Math.PI / 2;

  // 선박 외곽 측벽
  for (
    let i = 1;
    i < profile.length;
    i++
  ) {
    const [ax, az] = profile[i - 1];
    const [bx, bz] = profile[i];

    if (
      ax <= sternX + 0.05 &&
      bx <= sternX + 0.05
    ) {
      continue;
    }

    // 선수 중앙 램프 진입 부분의 측벽 생략
    const rampOpeningHalfWidth = Math.min(
      2.9,
      deckWidth / 2,
    );

    const centerZ = (az + bz) / 2;

    if (
      ax >= bowCurveStart &&
      bx >= bowCurveStart &&
      Math.abs(centerZ) < rampOpeningHalfWidth
    ) {
      continue;
    }

    const span = Math.hypot(
      bx - ax,
      bz - az,
    );

    if (span < 0.01) {
      continue;
    }

    const x = (ax + bx) / 2;
    const z = -(az + bz) / 2;

    const angle = Math.atan2(
      bz - az,
      bx - ax,
    );

    const wall = box(
      ferry,
      span + 0.05,
      0.72,
      0.26,
      0xf8fafc,
      x,
      0.34,
      z,
    );

    wall.rotation.y = angle;
  }

  // DB 갑판 경계 우선 적용
  const loadingDeck = dimensions.boundary
    ? piece(
        ferry,

        contour(
          dimensions.boundary.map(
            ([x, z]) => [x, -z],
          ),
          0.04,
        ),

        0xeff6ff,
        0,
        -0.02,
        0,
      )
    : box(
        ferry,
        deckLength,
        0.04,
        deckWidth,
        0xeff6ff,
        0,
        -0.02,
        0,
      );

  loadingDeck.name = 'VEHICLE_LOADING_DECK';

  if (dimensions.boundary) {
    loadingDeck.rotation.x = -Math.PI / 2;
  }

  // 실제 배치 화면에서는 DB 및 엔진에 없는 시각 계단을 제외한다.
  if (showSternSideStairs) createSternSideStairs(ferry, dimensions);

  // 중앙 케이싱 DB 좌표 확인
  const casingGeometry = resolveCasingGeometry(
    dimensions,
    casingConfig,
  );

  // DB 연동 여부와 관계없이 계단 생성
  if (casingGeometry) {
    createCenterCasingStairwell(
      ferry,
      casingGeometry,
    );
  }

  // 실제 제한구역 표시
  if (dimensions.stern40) {
    addStern40Markers(
      ferry,
      dimensions,
      casingGeometry,
    );
  } else if (!dimensions.boundary) {
    addDeckZoneMarkers(
      ferry,
      dimensions,
    );
  }

  // 상부 갑판 지붕
  const roof = createCoveredDeckRoof(
    dimensions,
  );

  if (roof) {
    roof.visible = false;
    ferry.add(roof);
  }

  // 선박 난간
  createFerryRailings(
    ferry,
    sternX,
    bowCurveStart,
    width,
  );

  // 기존 조타실은 중앙 램프 진입로를 막으므로
  // DB 연동 모델에서는 표시하지 않는다.
  if (!dimensions.boundary) {
    const bridge = createFerryBridgeRight(
      ferry,
      bowX,
    );

    bridge.visible = false;
  }

  // 선수 중앙 승하선 램프
  const ramp = createFerryRampBow(
    ferry,
    dimensions,
    bowX,
    rampOpen,
  );

  const deckAreaM2 = dimensions.boundary
    ? calculateBoundaryArea(
        dimensions.boundary,
      )
    : deckLength * deckWidth;

  ferry.name = 'RAMPWAY_FERRY';

  ferry.userData = {
    legacy: false,

    geometryVerified: false,

    compactBow,

    hullEnvelope,

    displayBowX: bowX,

    displayLengthMm:
      Math.round(
        (bowX - sternX) * 1000,
      ),

    lengthMm: dimensions.lengthMm,
    widthMm: dimensions.widthMm,

    deckLengthMm: dimensions.deckLengthMm,
    deckWidthMm: dimensions.deckWidthMm,

    deckAreaM2,

    // DB 기반 적재 가능 면적은
    // 기존 하드코딩 값으로 대체하지 않는다.
    loadingAreaM2: dimensions.boundary
      ? null
      : LOADING_AREA_M2,

    casing:
      casingGeometry?.bounds ?? null,

    casingExclusion:
      casingGeometry?.exclusion ?? null,

    deckZones: new Map(),

    vehicleWeightSurfaces: new Map(),

    heightZones: dimensions.boundary
      ? dimensions.layout?.height_zones ?? []
      : DECK_HEIGHT_ZONES,

    dimensions,

    loadingDeck,
    roof,
    ramp,
  };

  return ferry;
}

/**
 * Resolve the rendered hull envelope around the DB deck without changing the
 * deck polygon. In STERN_40, deck coordinates are centered in the vessel view:
 * the bow is +X and deck corners are +/- half deck width on Z.
 */
export function resolveHullEnvelope(dimensions, compactBow = false) {
  const length = Number(dimensions.lengthMm) / 1000;
  const width = Number(dimensions.widthMm) / 1000;
  const deckLength = Number(dimensions.deckLengthMm) / 1000;
  const deckWidth = Number(dimensions.deckWidthMm) / 1000;
  const halfWidth = width / 2;
  const deckHalfWidth = deckWidth / 2;
  const deckHalfLength = deckLength / 2;
  const hasDbBoundary = Array.isArray(dimensions.boundary);
  // DB 선체 외형은 선체 길이를 사용하고 갑판 경계는 별도 치수를 유지한다.
  const sternX = hasDbBoundary || !compactBow ? -length / 2 : -deckHalfLength - 2.6;
  const bowX = hasDbBoundary || !compactBow ? length / 2 : deckHalfLength + 5.2;

  // Preserve the former flare for the hard-coded preview. For DB-backed decks,
  // carry the side wall past the rectangular deck's bow corner before tapering.
  const bowCurveStart = Math.max(
    bowX - 7.5,
    hasDbBoundary ? deckHalfLength + 0.15 : -Infinity,
  );
  const sternHalfWidth = hasDbBoundary
    ? Math.max(halfWidth - 0.6, deckHalfWidth + 0.15)
    : halfWidth - 0.6;
  const widthAtDeckCorner = x => sternHalfWidth
    + (halfWidth - sternHalfWidth) * (x - sternX) / (bowCurveStart - sternX);

  return {
    sternX,
    bowX,
    bowCurveStart,
    sternHalfWidth,
    deckHalfLength,
    deckHalfWidth,
    sternDeckCornerHalfWidth: widthAtDeckCorner(-deckHalfLength),
    bowDeckCornerHalfWidth: widthAtDeckCorner(deckHalfLength),
  };
}


// ==================================================
// 17. 지붕 표시 제어
// ==================================================

export function setCoveredDeckVisible(
  ferry,
  visible,
) {
  if (!ferry?.userData?.roof) {
    return false;
  }

  ferry.userData.roof.visible =
    Boolean(visible);

  return true;
}


// ==================================================
// 18. 차량별 실제 점유 바닥 생성
// ==================================================

export function createVehicleWeightSurface(
  vehicle = {},
) {
  const {
    id,
    reservationVehicleId,

    xMm,
    zMm,
    rotationDeg = 0,

    lengthMm,
    widthMm,

    actualWeightKg = null,
    status = null,
  } = vehicle;

  if (
    ![
      xMm,
      zMm,
      rotationDeg,
    ].every(finiteNumber) ||

    ![
      lengthMm,
      widthMm,
    ].every(positiveNumber)
  ) {
    return null;
  }

  if (
    status === 'UNLOADED' ||
    status === 'CANCELLED' ||
    status === 'NO_SHOW'
  ) {
    return null;
  }

  const weight = resolveDeckWeightStyle({
    actualWeightKg,
  });

  // 실제 차량 제원 100%
  const length = lengthMm / 1000;
  const width = widthMm / 1000;

  const group = new Group();

  const surface = box(
    group,
    length,

    FERRY_DISPLAY_CONFIG.footprintThickness,

    width,
    weight.hex,

    0,

    FERRY_DISPLAY_CONFIG.footprintSurfaceY,

    0,
  );

  surface.name = 'VEHICLE_WEIGHT_SURFACE';

  surface.castShadow = false;
  surface.receiveShadow = false;

  surface.material.roughness = 1;
  surface.material.metalness = 0;

  surface.material.transparent = false;
  surface.material.opacity = 1;

  surface.material.polygonOffset = true;
  surface.material.polygonOffsetFactor = -1;
  surface.material.polygonOffsetUnits = -1;

  // 실제 차량 점유 면적 외곽선
  const outline = new LineSegments(
    new EdgesGeometry(
      new BoxGeometry(
        length,
        0.006,
        width,
      ),
    ),

    new LineBasicMaterial({
      color: weight.hex,
    }),
  );

  outline.position.y =
    FERRY_DISPLAY_CONFIG.footprintSurfaceY +
    0.003;

  group.add(outline);

  // 차량 중심 좌표와 회전값을 동일하게 적용
  group.position.set(
    xMm / 1000,
    FERRY_CONFIG.deckSurfaceY,
    zMm / 1000,
  );

  group.rotation.y =
    rotationDeg * Math.PI / 180;

  group.name =
    `VEHICLE_FOOTPRINT_${id ?? reservationVehicleId ?? 'UNKNOWN'}`;

  group.userData = {
    vehicleId: id ?? null,

    reservationVehicleId:
      reservationVehicleId ?? null,

    actualWeightKg:
      weight.actualWeightKg,

    weightSource:
      weight.source,

    weightKnown:
      weight.isKnown,

    color:
      weight.color,

    lengthMm,
    widthMm,

    areaM2:
      length * width,

    footprintScale: 1,

    surface,
    outline,
  };

  return group;
}


// ==================================================
// 19. 차량별 바닥 중량 색상 갱신
// ==================================================

export function updateVehicleWeightSurface(
  group,
  actualWeightKg,
) {
  if (!group?.userData?.surface) {
    return null;
  }

  const weight = resolveDeckWeightStyle({
    actualWeightKg,
  });

  group.userData.surface.material.color.setHex(
    weight.hex,
  );

  if (group.userData.outline) {
    group.userData.outline.material.color.setHex(
      weight.hex,
    );
  }

  group.userData.actualWeightKg =
    weight.actualWeightKg;

  group.userData.weightSource =
    weight.source;

  group.userData.weightKnown =
    weight.isKnown;

  group.userData.color =
    weight.color;

  return weight;
}


// ==================================================
// 20. 차량 점유 바닥 위치 및 회전 갱신
// ==================================================

export function updateVehicleWeightSurfacePosition(
  group,
  placement = {},
) {
  if (!group) {
    return false;
  }

  const {
    xMm,
    zMm,
    rotationDeg = 0,
  } = placement;

  if (
    ![
      xMm,
      zMm,
      rotationDeg,
    ].every(finiteNumber)
  ) {
    return false;
  }

  group.position.set(
    xMm / 1000,
    FERRY_CONFIG.deckSurfaceY,
    zMm / 1000,
  );

  group.rotation.y =
    rotationDeg * Math.PI / 180;

  return true;
}


// ==================================================
// 21. 기존 구역 렌더링 호환 함수
// ==================================================

// VesselDeckPreview.vue의 참조 변경 이후 제거 대상

export function createDeckZone({
  id,
  x,
  z,
  length,
  width,
  actualWeightKg = null,
  maxWeightKg = null,
} = {}) {
  if (
    id == null ||
    !finiteNumber(x) ||
    !finiteNumber(z) ||
    !positiveNumber(length) ||
    !positiveNumber(width)
  ) {
    return null;
  }

  const load = resolveDeckLoadStyle({
    actualWeightKg,
    maxWeightKg,
  });

  const zone = new Group();

  const surface = box(
    zone,
    length,
    0.002,
    width,
    load.color,
    0,
    0.015,
    0,
  );

  surface.castShadow = false;

  surface.material.transparent = true;
  surface.material.opacity = 0.88;

  surface.material.polygonOffset = true;
  surface.material.polygonOffsetFactor = -1;
  surface.material.polygonOffsetUnits = -1;

  zone.position.set(
    x,
    FERRY_CONFIG.deckSurfaceY,
    z,
  );

  zone.name = `DECK_ZONE_${id}`;

  zone.userData = {
    zoneId: id,
    length,
    width,
    surface,
    load,
  };

  return zone;
}

export function updateDeckZoneLoad(
  zone,
  weights = {},
) {
  if (!zone?.userData?.surface) {
    return null;
  }

  const previousLoad =
    zone.userData.load;

  const load = resolveDeckLoadStyle({
    actualWeightKg:
      previousLoad.actualWeightKg,

    maxWeightKg:
      previousLoad.maxWeightKg,

    ...weights,
  });

  zone.userData.surface.material.color.set(
    load.color,
  );

  zone.userData.load = load;

  return load;
}


// ==================================================
// 22. 선박 모델 외부 생성 함수
// ==================================================

export function createFerry(options = {}) {
  const ferry = createRealScaleFerry(
    {
      ...CASING_CONFIG,
      ...options.casing,
    },

    options.dimensions
      ? false
      : options.compactBow !== false,

    options.dimensions ?? FERRY_CONFIG,
    options.rampOpen === true,
    options.showSternSideStairs !== false,
  );

  setCoveredDeckVisible(
    ferry,
    options.showRoof === true,
  );

  // 신규 차량별 점유 바닥 방식에서는
  // 고정 구역을 생성하지 않는다.
  //
  // 기존 호출부 호환이 필요한 경우에만
  // showLegacyZones: true를 전달한다.
  if (options.showLegacyZones === true) {
    const zones = Array.isArray(options.zones)
      ? options.zones
      : [];

    for (const definition of zones) {
      if (
        !definition ||
        ferry.userData.deckZones.has(
          definition.id,
        )
      ) {
        continue;
      }

      const zone = createDeckZone(
        definition,
      );

      if (zone) {
        ferry.add(zone);

        ferry.userData.deckZones.set(
          definition.id,
          zone,
        );
      }
    }
  }

  return ferry;
}


// ==================================================
// 23. 차량 모델 생성
// ==================================================

export function createVehicle(
  vehicle,
  options = {},
) {
  const model = createVehicleModel(
    vehicle ?? {},
    options,
  );

  if (!model) {
    return null;
  }

  // 외형 축소는 VesselDeckPreview.vue에서 처리한다.
  // 기존 차량 모델 자체의 실제 제원은 유지한다.
  return model;
}

export { updateVehicleWeight };


// ==================================================
// 24. 차량 배치 좌표 변환
// ==================================================

export function resolvePlacementPosition({
  xMm,
  zMm,
  rotationDeg = 0,
} = {}) {
  if (
    ![
      xMm,
      zMm,
      rotationDeg,
    ].every(finiteNumber)
  ) {
    return null;
  }

  return {
    x: xMm / 1000,

    y: FERRY_CONFIG.deckSurfaceY,

    z: zMm / 1000,

    rotationY:
      rotationDeg * Math.PI / 180,
  };
}


// ==================================================
// 25. 실제 차량 외곽 경계 계산
// ==================================================

export function calculateVehicleBounds({
  xMm,
  zMm,
  rotationDeg = 0,
  lengthMm,
  widthMm,
} = {}) {
  if (
    ![
      xMm,
      zMm,
      rotationDeg,
    ].every(finiteNumber) ||

    ![
      lengthMm,
      widthMm,
    ].every(positiveNumber)
  ) {
    return null;
  }

  const angle =
    rotationDeg * Math.PI / 180;

  const cos =
    Math.abs(Math.cos(angle));

  const sin =
    Math.abs(Math.sin(angle));

  const halfX = (
    lengthMm * cos +
    widthMm * sin
  ) / 2;

  const halfZ = (
    lengthMm * sin +
    widthMm * cos
  ) / 2;

  return {
    minX: xMm - halfX,
    maxX: xMm + halfX,

    minZ: zMm - halfZ,
    maxZ: zMm + halfZ,
  };
}


// ==================================================
// 26. 갑판 경계 및 높이 검증
// ==================================================

export function validateDeckHeightPlacement(
  {
    xMm,
    zMm,
    rotationDeg = 0,

    lengthMm,
    widthMm,
    heightMm,
  } = {},

  dimensions = FERRY_CONFIG,
) {
  const bounds = calculateVehicleBounds({
    xMm,
    zMm,
    rotationDeg,
    lengthMm,
    widthMm,
  });

  if (
    !bounds ||
    !positiveNumber(heightMm)
  ) {
    return {
      valid: false,
      status: 'UNKNOWN',
      zone: null,
    };
  }

  // 실제 갑판 높이를 초과할 수 없다. 제한 구역 접촉은 허용한다.
  const maxDeckHeight = dimensions.deckHeightMm ?? FERRY_CONFIG.openDeckMaxHeightMm;
  if (heightMm > maxDeckHeight) {
    return { valid: false, status: 'HEIGHT_LIMIT', zone: 'DECK_HEIGHT' };
  }

  const halfDeckLength =
    dimensions.deckLengthMm / 2;

  const halfDeckWidth =
    dimensions.deckWidthMm / 2;

  const tolerance = 1e-7;

  const zone = bounds.minX < -tolerance
    ? (
        bounds.maxX > tolerance
          ? 'CROSSING'
          : 'COVERED'
      )
    : 'OPEN';

  const outsideDeck = (
    bounds.minX <
      -halfDeckLength - tolerance ||

    bounds.maxX >
      halfDeckLength + tolerance ||

    bounds.minZ <
      -halfDeckWidth - tolerance ||

    bounds.maxZ >
      halfDeckWidth + tolerance
  );

  if (outsideDeck) {
    return {
      valid: false,
      status: 'OUTSIDE_DECK',
      zone,
    };
  }

  // DB 높이 제한구역 확인
  if (dimensions.boundary) {
    const heightZones =
      dimensions.layout?.height_zones ?? [];

    for (const heightZone of heightZones) {
      const restricted = resolveLayoutRectangle(
        dimensions,
        heightZone,
      );

      const maxHeightMm = Number(
        heightZone.max_height_mm,
      );

      if (
        !restricted ||
        !positiveNumber(maxHeightMm)
      ) {
        continue;
      }

      const intersects = (
        bounds.minX < restricted.maxX &&
        bounds.maxX > restricted.minX &&
        bounds.minZ < restricted.maxZ &&
        bounds.maxZ > restricted.minZ
      );

      if (
        intersects &&
        heightMm > maxHeightMm
      ) {
        return {
          valid: false,
          status: 'HEIGHT_LIMIT',
          zone: heightZone.id ?? zone,
        };
      }
    }
  }

  // 실제 다각형 경계, 장애물 및 안전거리 검증은
  // 기존 배치 검증 로직과 함께 처리한다.
  return {
    valid: true,
    status: 'WITHIN_HEIGHT_AND_BOUNDS',
    zone,
  };
}


// ==================================================
// 27. Three.js 메모리 해제
// ==================================================

export function disposeFerry(ferry) {
  if (!ferry?.traverse) {
    return;
  }

  const geometries = new Set();
  const materials = new Set();

  ferry.traverse(object => {
    if (object.geometry) {
      geometries.add(
        object.geometry,
      );
    }

    if (object.material) {
      const objectMaterials =
        Array.isArray(object.material)
          ? object.material
          : [object.material];

      objectMaterials.forEach(material => {
        materials.add(material);
      });
    }
  });

  geometries.forEach(geometry => {
    geometry.dispose();
  });

  materials.forEach(material => {
    material.dispose();
  });

  ferry.removeFromParent();
  ferry.clear();

  ferry.userData = {};
}

export function disposeVehicle(vehicle) {
  if (vehicle?.userData?.bodyMaterial) {
    disposeVehicleModel(vehicle);
  } else {
    disposeFerry(vehicle);
  }
}

export function disposeVehicleWeightSurface(
  surface,
) {
  disposeFerry(surface);
}

import {
  BoxGeometry,
  EdgesGeometry,
  ExtrudeGeometry,
  Group,
  LineBasicMaterial,
  LineSegments,
  Mesh,
  MeshStandardMaterial,
  Shape,
} from 'three';

import {
  createVehicleModel,
  updateVehicleWeight,
  disposeVehicleModel,
} from './vehicleFactory.js';

import {
  resolveDeckLoadStyle,
} from './deckWeightColor.js';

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
  minimumVehicleGapMm: 600,
  facilityClearanceMm: 1000,
  deckSurfaceY: 0,
});

export const FERRY_DISPLAY_CONFIG = Object.freeze({
  compactBowApproachMm: 3200,
});

export const CASING_CONFIG = Object.freeze({
  sternOffsetMm: 0,
  heightMm: null,
  previewHeightMm: 2100,
});

export function resolveSceneDimensions(vessel, deck) {
  if (!vessel || !deck) return null;
  const lengthMm = Number(vessel.lengthMm);
  const widthMm = Number(vessel.widthMm);
  const deckLengthMm = Number(deck.lengthMm);
  const deckWidthMm = Number(deck.widthMm);
  if (![lengthMm, widthMm, deckLengthMm, deckWidthMm].every(positiveNumber)) return null;

  const points = deck.layoutData?.boundary;
  if (!Array.isArray(points) || points.length < 3 || !points.every(point =>
    Array.isArray(point) && Number.isFinite(point[0]) && Number.isFinite(point[1]))) return null;

  const layout = deck.layoutData;
  const axes = layout.coordinate_system;
  const stern40 = layout.profile === 'STERN_40';
  if (stern40 && (layout.unit !== 'mm' || axes?.x_axis !== 'TRANSVERSE'
    || axes?.y_axis !== 'HEIGHT' || axes?.z_axis !== 'BOW_TO_STERN'
    || axes.origin?.length !== 3 || !axes.origin.every(value => value === 0))) return null;

  const dimensions = { lengthMm, widthMm, deckLengthMm, deckWidthMm, layout, stern40 };
  const boundary = points.map(([x, second]) => {
    const position = resolveScenePosition(dimensions, x, second);
    return [position.xMm / 1000, position.zMm / 1000];
  });
  return { ...dimensions, boundary };
}

export function resolveScenePosition(dimensions, x, second) {
  // STERN_40의 X는 횡방향, Z는 선수에서 선미 방향이다.
  return dimensions.stern40
    ? { xMm: dimensions.deckLengthMm / 2 - second, zMm: x }
    : { xMm: x - dimensions.deckLengthMm / 2, zMm: second - dimensions.deckWidthMm / 2 };
}

export function casingBounds(config = CASING_CONFIG) {
  const minX = -FERRY_CONFIG.deckLengthMm / 2 + (config.sternOffsetMm ?? 0);
  return {
    minX,
    maxX: minX + FERRY_CONFIG.casingLengthMm,
    minZ: -FERRY_CONFIG.casingWidthMm / 2,
    maxZ: FERRY_CONFIG.casingWidthMm / 2,
  };
}

export function casingExclusionBounds(config = CASING_CONFIG) {
  const bounds = casingBounds(config);
  return {
    minX: bounds.minX,
    maxX: bounds.maxX + FERRY_CONFIG.casingEntranceClearanceMm,
    minZ: bounds.minZ - FERRY_CONFIG.casingLeftClearanceMm,
    maxZ: bounds.maxZ + FERRY_CONFIG.casingRightClearanceMm,
  };
}

const casingExclusion = casingExclusionBounds();
export const LOADING_AREA_M2 = (
  FERRY_CONFIG.loadingLengthMm * FERRY_CONFIG.deckWidthMm
  - (casingExclusion.maxX - casingExclusion.minX) * (casingExclusion.maxZ - casingExclusion.minZ)
) / 1e6;

export const DECK_HEIGHT_ZONES = Object.freeze([
  Object.freeze({
    id: 'COVERED',
    minXmm: -FERRY_CONFIG.coveredDeckLengthMm,
    maxXmm: 0,
    maxHeightMm: FERRY_CONFIG.coveredDeckMaxHeightMm,
  }),
  Object.freeze({
    id: 'OPEN',
    minXmm: 0,
    maxXmm: FERRY_CONFIG.openLoadingLengthMm,
    maxHeightMm: null,
  }),
]);

function positiveNumber(value) {
  return typeof value === 'number' && Number.isFinite(value) && value > 0;
}

function finiteNumber(value) {
  return typeof value === 'number' && Number.isFinite(value);
}

function piece(parent, geometry, color, x = 0, y = 0, z = 0) {
  const material = new MeshStandardMaterial({
    color,
    roughness: 0.55,
    metalness: 0.05,
  });
  const mesh = new Mesh(geometry, material);
  mesh.position.set(x, y, z);
  mesh.castShadow = true;
  mesh.receiveShadow = true;
  parent.add(mesh);
  return mesh;
}

function box(parent, width, height, depth, color, x = 0, y = 0, z = 0) {
  return piece(parent, new BoxGeometry(width, height, depth), color, x, y, z);
}

function contour(points, depth, bevel = 0) {
  const shape = new Shape();
  shape.moveTo(...points[0]);
  points.slice(1).forEach(point => shape.lineTo(...point));
  shape.closePath();

  return new ExtrudeGeometry(shape, {
    depth,
    bevelEnabled: bevel > 0,
    bevelSize: bevel,
    bevelThickness: bevel,
    bevelSegments: 2,
    steps: 1,
  }).translate(0, 0, -depth / 2);
}

// 선미 중앙 케이싱 (여객실 출입 계단통 1.6m x 7.0m + 안전 이격 구역 시각화)
function createCenterCasingStairwell(parent, casingConfig) {
  const casing = casingBounds(casingConfig);
  const exclusion = casingExclusionBounds(casingConfig);

  const group = new Group();
  group.name = 'CENTER_CASING_STAIRWELL';

  const centerX = (casing.minX + casing.maxX) / 2000;
  const centerZ = (casing.minZ + casing.maxZ) / 2000;
  const lenM = (casing.maxX - casing.minX) / 1000;
  const widM = (casing.maxZ - casing.minZ) / 1000;

  // 안전 이격 구역 바닥 (연한 붉은 경고 존 + 점선 테두리 느낌의 외곽선)
  const exCenterX = (exclusion.minX + exclusion.maxX) / 2000;
  const exCenterZ = (exclusion.minZ + exclusion.maxZ) / 2000;
  const exLenM = (exclusion.maxX - exclusion.minX) / 1000;
  const exWidM = (exclusion.maxZ - exclusion.minZ) / 1000;

  const safetyFloor = box(group, exLenM, 0.014, exWidM, 0xfee2e2, exCenterX, 0.022, exCenterZ);
  safetyFloor.castShadow = false;
  const safetyOutline = new LineSegments(
    new EdgesGeometry(new BoxGeometry(exLenM, 0.016, exWidM)),
    new LineBasicMaterial({ color: 0xef4444 }),
  );
  safetyOutline.position.set(exCenterX, 0.026, exCenterZ);
  group.add(safetyOutline);

  // 계단 좌우 측벽 (난간/격벽)
  for (const side of [-1, 1]) {
    box(group, lenM, 0.72, 0.14, 0x475569, centerX, 0.38, centerZ + side * (widM / 2 - 0.07));
    box(group, lenM + 0.04, 0.07, 0.18, 0xfacc15, centerX, 0.76, centerZ + side * (widM / 2 - 0.07));
  }

  // 계단 디딤판 (선미 상부 여객실로 올라가는 11단 계단)
  const stepCount = 11;
  const stepDepth = (lenM - 0.5) / stepCount;
  const startX = casing.maxX / 1000 - 0.35;
  for (let i = 0; i < stepCount; i++) {
    const stepHeight = 0.14 + i * 0.11;
    const stepX = startX - i * stepDepth - stepDepth / 2;
    box(group, stepDepth * 0.92, stepHeight, widM - 0.28, 0x64748b, stepX, stepHeight / 2 + 0.02, centerZ);
    // 계단 끝 논슬립 안전 노란 줄
    box(group, 0.06, 0.02, widM - 0.3, 0xfef08a, stepX + stepDepth * 0.42, stepHeight + 0.025, centerZ);
  }

  // 선미 쪽 상부 계단참(Landing)
  box(group, 0.65, 1.35, widM, 0x334155, casing.minX / 1000 + 0.325, 0.695, centerZ);

  parent.add(group);
  return group;
}

function createRealScaleFerry(casingConfig, compactBow = true, dimensions = FERRY_CONFIG) {
  const ferry = new Group();

  const length = dimensions.lengthMm / 1000;
  const width = dimensions.widthMm / 1000;
  const deckLength = dimensions.deckLengthMm / 1000;
  const deckWidth = dimensions.deckWidthMm / 1000;

  const sternX = compactBow ? -deckLength / 2 - 2.6 : -length / 2;
  const bowX = compactBow ? deckLength / 2 + 5.2 : length / 2;
  const halfWidth = width / 2;
  const bowCurveStart = bowX - 7.5;

  const outline = new Shape();
  outline.moveTo(sternX, -halfWidth + 0.6);
  outline.lineTo(bowCurveStart, -halfWidth);
  outline.quadraticCurveTo(bowX - 1.2, -halfWidth * 0.85, bowX, 0);
  outline.quadraticCurveTo(bowX - 1.2, halfWidth * 0.85, bowCurveStart, halfWidth);
  outline.lineTo(sternX, halfWidth - 0.6);
  outline.closePath();

  const profile = outline.getPoints(12).map(({ x, y }) => [x, y]);

  const hull = piece(ferry, contour(profile, 1.4, 0.25), 0x1a56db, 0, -1.25, 0);
  hull.rotation.x = -Math.PI / 2;

  const upperHull = piece(ferry, contour(profile, 0.9, 0.15), 0xf8fafc, 0, -0.58, 0);
  upperHull.rotation.x = -Math.PI / 2;

  for (let i = 1; i < profile.length; i++) {
    const [ax, az] = profile[i - 1];
    const [bx, bz] = profile[i];
    if (ax <= sternX + 0.05 && bx <= sternX + 0.05) continue;
    const span = Math.hypot(bx - ax, bz - az);
    if (span < 0.01) continue;

    const x = (ax + bx) / 2;
    const z = -(az + bz) / 2;
    const angle = Math.atan2(bz - az, bx - ax);
    box(ferry, span + 0.05, 0.72, 0.26, 0xf8fafc, x, 0.34, z).rotation.y = angle;
  }

  // 기본 갑판 바닥
  const loadingDeck = dimensions.boundary
    ? piece(ferry, contour(dimensions.boundary.map(([x, z]) => [x, -z]), 0.04), 0xeff6ff, 0, -0.04, 0)
    : box(ferry, deckLength + 2.4, 0.04, deckWidth + 0.4, 0xeff6ff, 0.4, -0.015, 0);
  loadingDeck.name = 'VEHICLE_LOADING_DECK';
  if (dimensions.boundary) loadingDeck.rotation.x = -Math.PI / 2;

  // 선미 중앙 케이싱(계단통) 구조물 생성
  const roof = dimensions.boundary ? null : createCoveredDeckRoof();
  if (roof) {
    createCenterCasingStairwell(ferry, casingConfig);
    addDeckZoneMarkers(ferry);
    roof.visible = false;
    ferry.add(roof);
  }
  if (dimensions.stern40) addStern40Markers(ferry, dimensions);

  createFerryRailings(ferry, sternX, bowCurveStart, width);
  createFerryBridgeRight(ferry, bowX);
  if (!dimensions.boundary) createFerryRampLeft(ferry, sternX, deckLength);

  ferry.name = 'RAMPWAY_FERRY';
  ferry.userData = {
    legacy: false,
    geometryVerified: false,
    compactBow,
    displayBowX: bowX,
    displayLengthMm: Math.round((bowX - sternX) * 1000),
    lengthMm: dimensions.lengthMm,
    widthMm: dimensions.widthMm,
    deckLengthMm: dimensions.deckLengthMm,
    deckWidthMm: dimensions.deckWidthMm,
    deckAreaM2: deckLength * deckWidth,
    loadingAreaM2: LOADING_AREA_M2,
    casingExclusion: casingExclusionBounds(casingConfig),
    casing: casingBounds(casingConfig),
    deckZones: new Map(),
    heightZones: DECK_HEIGHT_ZONES,
    loadingDeck,
    roof,
  };

  return ferry;
}

function addStern40Markers(ferry, dimensions) {
  const { layout, deckWidthMm } = dimensions;
  function mark(zone, color, opacity, height = 0.018) {
    const { x_min_mm: xMin, x_max_mm: xMax, z_min_mm: zMin, z_max_mm: zMax } = zone;
    if (![xMin, xMax, zMin, zMax].every(Number.isFinite) || xMax <= xMin || zMax <= zMin) return;
    const center = resolveScenePosition(dimensions, (xMin + xMax) / 2, (zMin + zMax) / 2);
    const mesh = box(ferry, (zMax - zMin) / 1000, height, (xMax - xMin) / 1000, color,
      center.xMm / 1000, height / 2 + 0.012, center.zMm / 1000);
    mesh.name = zone.id ?? 'DECK_LAYOUT_MARKER';
    mesh.castShadow = height > 0.1;
    mesh.material.opacity = opacity;
    mesh.material.transparent = opacity < 1;
    mesh.material.depthWrite = opacity === 1;
  }

  for (const zone of layout.restricted_zones ?? []) mark(zone, 0xfbbf24, 0.4);
  for (const obstacle of layout.obstacles ?? []) {
    if (obstacle.exclusion_zone) mark({ id: obstacle.id + '_SAFETY', ...obstacle.exclusion_zone }, 0xef4444, 0.4);
    mark(obstacle, 0x64748b, 1, 0.05);
  }
  const restricted = layout.height_zones?.find(zone => zone.id === 'STERN_RESTRICTED');
  if (restricted && Number.isFinite(restricted.z_min_mm)) {
    mark({ id: 'COVERED_DECK_BOUNDARY', x_min_mm: -deckWidthMm / 2, x_max_mm: deckWidthMm / 2,
      z_min_mm: restricted.z_min_mm - 35, z_max_mm: restricted.z_min_mm + 35 }, 0x2563eb, 1);
  }
}

function addDeckZoneMarkers(ferry) {
  const { deckLengthMm, deckWidthMm, openLoadingLengthMm } = FERRY_CONFIG;
  const maneuverStart = openLoadingLengthMm / 1000;
  const bow = deckLengthMm / 2000;
  const halfWidth = deckWidthMm / 2000;
  const heightBoundary = DECK_HEIGHT_ZONES[0].maxXmm / 1000;

  // 선수 이동 구역은 기존 적재 경계에서 갑판 선수 끝까지 표시한다.
  const maneuver = box(ferry, bow - maneuverStart, 0.012, halfWidth * 2, 0xfbbf24,
    (bow + maneuverStart) / 2, 0.018, 0);
  maneuver.name = 'BOW_MANEUVER_ZONE';
  maneuver.material.transparent = true;
  maneuver.material.opacity = 0.28;
  maneuver.castShadow = false;

  for (const [name, x, color] of [
    ['BOW_MANEUVER_BOUNDARY', maneuverStart, 0xb45309],
    ['COVERED_DECK_BOUNDARY', heightBoundary, 0x2563eb],
  ]) {
    const marker = box(ferry, 0.07, 0.014, halfWidth * 2, color, x, 0.034, 0);
    marker.name = name;
    marker.castShadow = false;
  }
}

function createCoveredDeckRoof() {
  const roof = new Group();
  const length = FERRY_CONFIG.coveredDeckLengthMm / 1000;
  const width = FERRY_CONFIG.deckWidthMm / 1000;
  const height = FERRY_CONFIG.coveredDeckMaxHeightMm / 1000;
  const roofMesh = box(roof, length, 0.12, width, 0xeaf3fb, -length / 2, height + 0.06, 0);
  roofMesh.material.transparent = true;
  roofMesh.material.opacity = 0.22;
  roofMesh.material.depthWrite = false;
  roofMesh.castShadow = false;
  roof.name = 'COVERED_DECK_ROOF';
  return roof;
}

function createFerryRailings(ferry, sternX, bowCurveStart, width) {
  const railings = new Group();
  const startX = sternX + 0.4;
  const endX = bowCurveStart;
  const railLength = endX - startX;
  const centerX = (startX + endX) / 2;

  for (const side of [-1, 1]) {
    const z = side * (width / 2 - 0.16);
    box(railings, railLength, 0.26, 0.22, 0xffffff, centerX, 0.72, z);
    for (let x = startX; x <= endX; x += 1.45) {
      box(railings, 0.09, 0.88, 0.09, 0xcbd5e1, x, 0.46, z);
    }
    box(railings, railLength, 0.08, 0.12, 0xf8fafc, centerX, 0.92, z);
  }

  railings.name = 'FERRY_RAILINGS';
  ferry.add(railings);
}

function createFerryBridgeRight(ferry, bowX) {
  const bridge = new Group();
  const x = bowX - 4.4;

  box(bridge, 3.6, 1.5, 7.6, 0xf1f5f9, x, 0.75, 0);
  box(bridge, 3.1, 1.25, 6.2, 0xffffff, x + 0.2, 2.12, 0);
  box(bridge, 3.5, 0.18, 6.6, 0xf8fafc, x + 0.2, 2.82, 0);

  for (let i = 0; i < 6; i++) {
    box(bridge, 0.05, 0.62, 0.78, 0x1d4ed8, x - 1.36, 2.18, (i - 2.5) * 0.96);
  }
  for (const side of [-1, 1]) {
    for (let i = 0; i < 2; i++) {
      box(bridge, 0.85, 0.58, 0.05, 0x1d4ed8, x - 0.3 + i * 1.1, 2.18, side * 3.11);
    }
  }

  box(bridge, 0.14, 1.5, 0.14, 0xcbd5e1, x + 0.3, 3.6, 0);
  box(bridge, 0.12, 0.09, 1.7, 0xcbd5e1, x + 0.3, 4.25, 0);
  box(bridge, 0.10, 0.08, 1.1, 0xcbd5e1, x + 0.3, 3.85, 0);

  bridge.name = 'FERRY_BRIDGE';
  ferry.add(bridge);
}

function createFerryRampLeft(ferry, sternX, deckLength) {
  const ramp = new Group();
  const rampLength = 4.6;
  const rampWidth = 5.8;

  const approachLength = Math.max(0.5, -deckLength / 2 - sternX);
  box(ferry, approachLength, 0.08, rampWidth, 0x64748b, -deckLength / 2 - approachLength / 2, 0.04, 0);

  const surface = box(ramp, rampLength, 0.16, rampWidth, 0x64748b, 0, 0, 0);
  surface.name = 'RAMP_SURFACE';

  const arrow = contour([
    [-1.1, -0.22],
    [0.15, -0.22],
    [0.15, -0.56],
    [1.05, 0],
    [0.15, 0.56],
    [0.15, 0.22],
    [-1.1, 0.22],
  ], 0.02);
  const arrowMesh = piece(ramp, arrow, 0xffffff, 0, 0.09, 0);
  arrowMesh.rotation.x = -Math.PI / 2;

  for (const end of [-1, 1]) {
    const stripeCount = 10;
    const stripeW = rampWidth / stripeCount;
    for (let index = 0; index < stripeCount; index++) {
      box(
        ramp,
        0.48,
        0.06,
        stripeW,
        index % 2 === 0 ? 0xfacc15 : 0x1e293b,
        end * (rampLength / 2 - 0.25),
        0.09,
        (index - (stripeCount - 1) / 2) * stripeW,
      );
    }
  }

  for (const side of [-1, 1]) {
    box(ramp, rampLength, 0.18, 0.18, 0xfacc15, 0, 0.14, side * (rampWidth / 2 - 0.08));
  }

  ramp.position.set(sternX - rampLength / 2 + 0.1, -0.28, 0);
  ramp.rotation.z = 0.11;
  ramp.name = 'FERRY_RAMP';

  ferry.add(ramp);
}

export function setCoveredDeckVisible(ferry, visible) {
  if (!ferry?.userData?.roof) return false;
  ferry.userData.roof.visible = Boolean(visible);
  return true;
}

export function createDeckZone({ id, x, z, length, width, actualWeightKg = null, maxWeightKg = null } = {}) {
  if (id == null || !finiteNumber(x) || !finiteNumber(z) || !positiveNumber(length) || !positiveNumber(width)) {
    return null;
  }

  const load = resolveDeckLoadStyle({ actualWeightKg, maxWeightKg });
  const zone = new Group();
  const surface = box(zone, length, 0.002, width, load.color, 0, 0.015, 0);
  surface.castShadow = false;
  surface.material.transparent = true;
  surface.material.opacity = 0.88;
  surface.material.polygonOffset = true;
  surface.material.polygonOffsetFactor = -1;
  surface.material.polygonOffsetUnits = -1;

  zone.position.set(x, FERRY_CONFIG.deckSurfaceY, z);
  zone.name = `DECK_ZONE_${id}`;
  zone.userData = { zoneId: id, length, width, surface, load };
  return zone;
}

export function updateDeckZoneLoad(zone, weights = {}) {
  if (!zone?.userData?.surface) return null;
  const previousLoad = zone.userData.load;
  const load = resolveDeckLoadStyle({
    actualWeightKg: previousLoad.actualWeightKg,
    maxWeightKg: previousLoad.maxWeightKg,
    ...weights,
  });
  zone.userData.surface.material.color.set(load.color);
  zone.userData.load = load;
  return load;
}

export function createFerry(options = {}) {
  const ferry = createRealScaleFerry({ ...CASING_CONFIG, ...options.casing },
    options.dimensions ? false : options.compactBow !== false, options.dimensions);
  setCoveredDeckVisible(ferry, options.showRoof === true);

  const zones = Array.isArray(options.zones) ? options.zones : [];
  for (const definition of zones) {
    if (!definition || ferry.userData.deckZones.has(definition.id)) continue;
    const zone = createDeckZone(definition);
    if (zone) {
      ferry.add(zone);
      ferry.userData.deckZones.set(definition.id, zone);
    }
  }
  return ferry;
}

export function createVehicle(vehicle, options = {}) {
  return createVehicleModel(vehicle ?? {}, options);
}

export { updateVehicleWeight };

export function resolvePlacementPosition({ xMm, zMm, rotationDeg = 0 } = {}) {
  if (![xMm, zMm, rotationDeg].every(finiteNumber)) return null;
  return {
    x: xMm / 1000,
    y: FERRY_CONFIG.deckSurfaceY,
    z: zMm / 1000,
    rotationY: rotationDeg * Math.PI / 180,
  };
}

export function calculateVehicleBounds({ xMm, zMm, rotationDeg = 0, lengthMm, widthMm } = {}) {
  if (![xMm, zMm, rotationDeg].every(finiteNumber) || ![lengthMm, widthMm].every(positiveNumber)) return null;
  const angle = rotationDeg * Math.PI / 180;
  const cos = Math.abs(Math.cos(angle));
  const sin = Math.abs(Math.sin(angle));
  const halfX = (lengthMm * cos + widthMm * sin) / 2;
  const halfZ = (lengthMm * sin + widthMm * cos) / 2;
  return {
    minX: xMm - halfX,
    maxX: xMm + halfX,
    minZ: zMm - halfZ,
    maxZ: zMm + halfZ,
  };
}

export function validateDeckHeightPlacement({ xMm, zMm, rotationDeg = 0, lengthMm, widthMm, heightMm } = {}) {
  const bounds = calculateVehicleBounds({ xMm, zMm, rotationDeg, lengthMm, widthMm });
  if (!bounds || !positiveNumber(heightMm)) {
    return { valid: false, status: 'UNKNOWN', zone: null };
  }

  const halfDeckLength = FERRY_CONFIG.deckLengthMm / 2;
  const halfDeckWidth = FERRY_CONFIG.deckWidthMm / 2;
  const tolerance = 1e-7;

  const zone = bounds.minX < -tolerance ? (bounds.maxX > tolerance ? 'CROSSING' : 'COVERED') : 'OPEN';
  const outsideDeck = (
    bounds.minX < -halfDeckLength - tolerance ||
    bounds.maxX > halfDeckLength + tolerance ||
    bounds.minZ < -halfDeckWidth - tolerance ||
    bounds.maxZ > halfDeckWidth + tolerance
  );

  if (outsideDeck) return { valid: false, status: 'OUTSIDE_DECK', zone };
  return { valid: true, status: 'WITHIN_HEIGHT_AND_BOUNDS', zone };
}

export function disposeFerry(ferry) {
  if (!ferry?.traverse) return;
  const geometries = new Set();
  const materials = new Set();
  ferry.traverse(object => {
    if (object.geometry) geometries.add(object.geometry);
    if (object.material) {
      const mats = Array.isArray(object.material) ? object.material : [object.material];
      mats.forEach(m => materials.add(m));
    }
  });
  geometries.forEach(g => g.dispose());
  materials.forEach(m => m.dispose());
  ferry.removeFromParent();
  ferry.clear();
  ferry.userData = {};
}

export function disposeVehicle(vehicle) {
  if (vehicle?.userData?.bodyMaterial) disposeVehicleModel(vehicle);
  else disposeFerry(vehicle);
}

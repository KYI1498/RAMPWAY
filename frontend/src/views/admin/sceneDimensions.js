// 1. DB 갑판 제원을 화면 좌표로 변환한다. Three.js 렌더러와 독립적으로 사용한다.
import { deckCoordinateCenter } from './placementRevisionCoordinates.js'

function positiveNumber(value) {
  return typeof value === 'number' && Number.isFinite(value) && value > 0
}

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

// 2. 장면 좌표 값 결정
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

// Display only. The safety zones remain the unmodified DB layout.
export function resolveSternTintZone(dimensions) {
  if (!dimensions?.stern40) return null
  const points = dimensions.layout?.boundary
  if (!Array.isArray(points) || points.length < 3) return null
  const xs = points.map(p => p[0]), zs = points.map(p => p[1])
  if (![...xs, ...zs].every(Number.isFinite)) return null
  const minZ = Math.min(...zs), maxZ = Math.max(...zs)
  if (maxZ <= minZ || Math.max(...xs) <= Math.min(...xs)) return null
  return { id: 'STERN_40_DISPLAY', x_min_mm: Math.min(...xs), x_max_mm: Math.max(...xs),
    z_min_mm: minZ + (maxZ - minZ) * 0.6, z_max_mm: maxZ }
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

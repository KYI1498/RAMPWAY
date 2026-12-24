import {
  DB_VEHICLE_MODEL_MAP,
  getVehicleModelDefinition,
  getVehicleModelKeyById,
  hasVehicleModel,
} from './vehicleModelDefinitions.js'

const numeric = value => value !== null && value !== undefined && value !== '' && Number.isFinite(Number(value))
const positive = value => numeric(value) && Number(value) > 0

function pointPair(point) {
  if (Array.isArray(point) && point.length >= 2 && point.slice(0, 2).every(numeric)) {
    return [Number(point[0]), Number(point[1])]
  }
  const x = point?.xMm ?? point?.x
  const y = point?.yMm ?? point?.y
  return numeric(x) && numeric(y) ? [Number(x), Number(y)] : null
}

function geometryPoints(value, deck) {
  let points = value
  if (value && !Array.isArray(value)) {
    points = value.points ?? value.boundary ?? value.polygon ?? value.coordinates
    if (value.type === 'Polygon' && Array.isArray(points?.[0])) points = points[0]
  }
  if (!Array.isArray(points) || points.length < 3) return null
  const raw = points.map(pointPair)
  if (raw.some(point => !point)) return null
  const inBounds = raw.every(([x, y]) => x >= 0 && x <= Number(deck.widthMm) && y >= 0 && y <= Number(deck.lengthMm))
  if (!inBounds) return null
  // V7.4 layout contract is x from port and y from bow, in millimetres.
  return raw.map(([x, y]) => ({ xMm: Number(deck.lengthMm) / 2 - y, zMm: x - Number(deck.widthMm) / 2 }))
}

function featurePolygons(features, deck, kind, warnings) {
  if (!Array.isArray(features)) return []
  return features.flatMap((feature, index) => {
    const polygon = geometryPoints(feature, deck)
    if (!polygon) {
      warnings.push(`${kind}[${index}] 형상을 읽을 수 없어 실제 위치에 표시하지 않았습니다.`)
      return []
    }
    return [{ id: String(feature.id ?? `${kind}-${index + 1}`), polygon, heightMm: positive(feature.heightMm) ? Number(feature.heightMm) : null }]
  })
}

function resolvePlacementModelKey(modelId, model) {
  const normalizedId = String(modelId ?? '').trim()
  const registeredKey = getVehicleModelKeyById(modelId)
  if (normalizedId && Object.hasOwn(DB_VEHICLE_MODEL_MAP, normalizedId)
    && hasVehicleModel(registeredKey)) return registeredKey

  // 시연 SQL의 신규 모델 ID는 DB마다 달라 차량 종류와 제원으로 그래픽을 선택한다.
  const length = Number(model?.lengthMm)
  const width = Number(model?.widthMm)
  const height = Number(model?.heightMm)
  if (model?.vehicleType === 'PASSENGER_CAR') {
    if (length === 3595 && width === 1595 && height === 1460) return 'compact_car'
    if (length === 4845 && width === 1835 && height === 1455) return 'sedan'
  }
  return null
}

/** Convert the job's deck-corner coordinates and master data to VesselDeckPreview's local frame. */
export function adaptPlacementCandidate(candidate, input, vehicleModels = [], selectedDeckId = null) {
  const source = Array.isArray(candidate?.placements) ? candidate.placements : []
  const inputVehicles = Array.isArray(input?.vehicles) ? input.vehicles : []
  const decks = Array.isArray(input?.decks) ? input.decks : []
  const vessel = input?.vessel ?? null
  const byVehicleId = new Map(inputVehicles.map(vehicle => [String(vehicle.id), vehicle]))
  const byModelId = new Map(vehicleModels.map(model => [String(model.id), model]))
  const candidateDeckId = source.find(item => item.vesselDeckId != null || item.deckId != null)?.vesselDeckId
    ?? source.find(item => item.deckId != null)?.deckId
  const deckId = selectedDeckId ?? candidateDeckId
  const deck = decks.find(item => String(item.id) === String(deckId)) ?? null
  const errors = []
  const warnings = []

  if (!candidate || source.length === 0) errors.push('배치 결과에 차량 좌표가 없습니다.')
  if (!vessel || !positive(vessel.id) || !positive(vessel.lengthMm) || !positive(vessel.widthMm)) {
    errors.push('DB 선박 ID 또는 길이·너비(mm)가 없어 선박 외형을 만들 수 없습니다.')
  }
  if (!deck) errors.push('배치 결과와 연결되는 DB 갑판이 없습니다.')
  if (deck && (!positive(deck.lengthMm) || !positive(deck.widthMm) || !positive(deck.heightMm))) {
    errors.push('갑판 길이·너비·높이(mm)가 누락되어 렌더링을 중단했습니다.')
  }
  if (deck && vessel && String(deck.vesselId) !== String(vessel.id)) {
    errors.push('배치 갑판의 vesselId가 조회한 선박 ID와 다릅니다.')
  }

  const layout = deck?.layoutData ?? null
  const contract = layout?.v74?.coordinateContract
  const coordinateVerified = contract === 'X_FROM_PORT_6400_Y_FROM_BOW'
  if (deck && !coordinateVerified) {
    errors.push('갑판에 V7.4 좌표 계약(X_FROM_PORT_6400_Y_FROM_BOW)이 없어 배치 좌표 변환을 중단했습니다.')
  }

  const geometry = { boundary: null, obstacles: [], ramps: [], incomplete: true }
  if (deck && layout && coordinateVerified) {
    geometry.boundary = geometryPoints(layout.boundary, deck)
    geometry.obstacles = featurePolygons(layout.obstacles, deck, 'obstacles', warnings)
    geometry.ramps = featurePolygons(layout.ramps, deck, 'ramps', warnings)
    geometry.incomplete = !geometry.boundary || warnings.length > 0 || !Array.isArray(layout.lanes)
    if (!geometry.boundary) warnings.push('갑판 boundary Polygon이 없어 DB 길이·너비를 따른 개략 사각 갑판으로 표시합니다.')
    if (!Array.isArray(layout.lanes)) warnings.push('차선 geometry가 DB layout_data에 없습니다.')
    if (!vessel.hullBoundary && !vessel.hullPolygon) {
      warnings.push('선체 외곽 Polygon이 DB에 없어 선박 길이·너비의 개략 외곽만 표시합니다.')
    }
  }

  const excluded = []
  const placements = []
  for (const item of source) {
    const itemDeckId = item.vesselDeckId ?? item.deckId
    if (deckId != null && String(itemDeckId) !== String(deckId)) continue
    const id = String(item.reservationVehicleId ?? '')
    const reservation = byVehicleId.get(id)
    if (!reservation) {
      excluded.push({ id, reason: 'placement-input 예약 차량 정보가 없습니다.' })
      continue
    }
    const modelId = reservation.vehicleModelId ?? reservation.vehicle_model_id
    const model = byModelId.get(String(modelId))
    const modelKey = resolvePlacementModelKey(modelId, model)
    if (!model) {
      excluded.push({ id, reason: `차량 마스터 API 응답 없음 (vehicleModelId=${modelId ?? '없음'})` })
      continue
    }
    if (!hasVehicleModel(modelKey)) {
      excluded.push({ id, reason: `기존 차량 모델 그래픽 매핑 없음 (vehicleModelId=${modelId})` })
      continue
    }
    const dimensions = [model.lengthMm, model.widthMm, model.heightMm]
    if (!dimensions.every(positive)) {
      excluded.push({ id, reason: '차량 마스터의 길이·너비·높이(mm)가 불완전합니다.' })
      continue
    }
    if ([item.lengthMm, item.widthMm, item.heightMm].some((value, index) => !numeric(value) || Number(value) !== Number(dimensions[index]))) {
      excluded.push({ id, reason: '배치 결과 제원과 DB 차량 마스터 제원이 달라 표시를 중단했습니다.' })
      continue
    }
    if (![item.xMm, item.yMm, item.rotationDeg].every(numeric)) {
      excluded.push({ id, reason: '배치 좌표(mm) 또는 회전각이 없습니다.' })
      continue
    }
    if (!positive(item.loadingOrder)) {
      excluded.push({ id, reason: '선적 순서가 없습니다.' })
      continue
    }
    if (errors.length) continue

    const definition = getVehicleModelDefinition(modelKey)
    const lengthMm = Number(model.lengthMm)
    const widthMm = Number(model.widthMm)
    const weightKg = item.weightKg ?? reservation.actualWeightKg ?? reservation.weightKg
    const xMm = Number(deck.lengthMm) / 2 - Number(item.yMm)
    const zMm = Number(item.xMm) - Number(deck.widthMm) / 2
    const angle = Number(item.rotationDeg) * Math.PI / 180
    const halfLongitudinal = (Math.abs(Math.cos(angle) * lengthMm) + Math.abs(Math.sin(angle) * widthMm)) / 2
    const halfTransverse = (Math.abs(Math.sin(angle) * lengthMm) + Math.abs(Math.cos(angle) * widthMm)) / 2
    if (Math.abs(xMm) + halfLongitudinal > Number(deck.lengthMm) / 2
      || Math.abs(zMm) + halfTransverse > Number(deck.widthMm) / 2) {
      excluded.push({ id, reason: '차량 footprint가 DB 갑판 경계를 벗어납니다.' })
      continue
    }

    placements.push({
      id,
      vehicleModelId: modelId,
      modelKey,
      modelName: [model.manufacturer, model.modelName, model.trimName].filter(Boolean).join(' '),
      lengthMm,
      widthMm,
      heightMm: Number(model.heightMm),
      weightKg: numeric(weightKg) ? Number(weightKg) : null,
      actualWeightKg: numeric(weightKg) ? Number(weightKg) : null,
      type: model.modelName || reservation.vehicleType || definition.label,
      vehicleType: model.vehicleType,
      plate: reservation.plateNumber ?? reservation.plate_number ?? '',
      order: Number(item.loadingOrder),
      zoneCode: null,
      locked: true,
      rotationDeg: Number(item.rotationDeg),
      xMm,
      zMm,
      placement: { xMm, zMm, rotationDeg: Number(item.rotationDeg) },
      apiXmm: Number(item.xMm),
      apiYmm: Number(item.yMm),
      vesselDeckId: itemDeckId,
    })
  }

  return {
    vessel,
    deck,
    decks,
    geometry,
    placements,
    excluded,
    errors,
    warnings: [...new Set(warnings)],
    sourceCount: source.length,
    coordinateContract: contract ?? null,
  }
}

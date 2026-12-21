const comparedFields = [
  'reservationId', 'status', 'checkedInAt', 'actualWeightKg', 'weightKg',
  'boardingStopOrder', 'alightingStopOrder', 'yardState', 'vehicleModelId',
  'vehicleTypeId', 'vehicleType', 'modelKey', 'lengthMm', 'widthMm', 'heightMm',
]

const numericFields = new Set([
  'actualWeightKg', 'weightKg', 'boardingStopOrder', 'alightingStopOrder',
  'vehicleModelId', 'vehicleTypeId', 'lengthMm', 'widthMm', 'heightMm',
])

function keyOf(vehicle) {
  const id = vehicle?.id ?? vehicle?.reservationVehicleId
  return id == null ? null : String(id)
}

function comparable(vehicle) {
  return Object.fromEntries(comparedFields.map(field => {
    const value = vehicle?.[field] ?? null
    return [field, numericFields.has(field) && value != null ? Number(value) : value]
  }))
}

function eligibleVehicles(snapshot, mode) {
  const vehicles = Array.isArray(snapshot?.vehicles) ? snapshot.vehicles : null
  if (!vehicles) return null
  if (mode === 'VIRTUAL') return vehicles

  const order = Number(snapshot.currentStopOrder)
  if (!Number.isFinite(order)) return null
  return vehicles.filter(vehicle => {
    const staysOnBoard = vehicle.status === 'LOADED'
    const readyAtThisStop = Number(vehicle.boardingStopOrder) === order
      && vehicle.status === 'CHECKED_IN'
      && typeof vehicle.actualWeightKg === 'number'
      && Number.isFinite(vehicle.actualWeightKg)
      && vehicle.yardState !== 'TEMP_EXIT'
    return Number(vehicle.alightingStopOrder) > order && (staysOnBoard || readyAtThisStop)
  })
}

export function comparePlacementVehicleInputs(currentSnapshot, savedSnapshot, executionMode) {
  const mode = String(executionMode ?? savedSnapshot?.executionMode ?? '').toUpperCase()
  if (!['FINAL', 'REARRANGEMENT', 'VIRTUAL'].includes(mode)) {
    return { available: false, reason: 'UNKNOWN_EXECUTION_MODE', executionMode: mode }
  }

  const currentEligible = eligibleVehicles(currentSnapshot, mode)
  const savedVehicles = Array.isArray(savedSnapshot?.vehicles) ? savedSnapshot.vehicles : null
  if (!currentEligible || !savedVehicles) {
    return { available: false, reason: 'VEHICLE_SNAPSHOT_MISSING', executionMode: mode }
  }

  const currentById = new Map(currentEligible.map(vehicle => [keyOf(vehicle), vehicle]).filter(([id]) => id != null))
  const savedById = new Map(savedVehicles.map(vehicle => [keyOf(vehicle), vehicle]).filter(([id]) => id != null))
  const addedVehicleIds = [...currentById.keys()].filter(id => !savedById.has(id)).sort()
  const removedVehicleIds = [...savedById.keys()].filter(id => !currentById.has(id)).sort()
  const changedVehicles = []

  for (const [id, current] of currentById) {
    const saved = savedById.get(id)
    if (!saved) continue
    const currentFields = comparable(current)
    const savedFields = comparable(saved)
    const changedFields = comparedFields.filter(field => currentFields[field] !== savedFields[field])
    if (changedFields.length) changedVehicles.push({ id, fields: changedFields })
  }

  return {
    available: true,
    executionMode: mode,
    currentRawCount: currentSnapshot.vehicles.length,
    currentEligibleCount: currentEligible.length,
    savedEligibleCount: savedVehicles.length,
    addedVehicleIds,
    removedVehicleIds,
    changedVehicles,
    addedCount: addedVehicleIds.length,
    removedCount: removedVehicleIds.length,
    changedCount: changedVehicles.length,
    stale: addedVehicleIds.length > 0 || removedVehicleIds.length > 0 || changedVehicles.length > 0,
  }
}

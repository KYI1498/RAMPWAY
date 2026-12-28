/**
 * Balance moments use the V7.4 centered deck frame. Placement API xMm is
 * measured from port, while layout.balance.reference_x_mm is centerline based.
 */
export function calculateDeckBalance(items, dimensions, balanceReference) {
  const widthMm = Number(dimensions?.deckWidthMm)
  const lengthMm = Number(dimensions?.deckLengthMm)
  const referenceXmm = Number(balanceReference?.reference_x_mm)
  const referenceZmm = Number(balanceReference?.reference_z_mm)
  const boundary = dimensions?.layout?.boundary
  if (![widthMm, lengthMm, referenceXmm, referenceZmm].every(Number.isFinite)
    || widthMm <= 0 || lengthMm <= 0 || !Array.isArray(boundary) || boundary.length < 3
    || !Array.isArray(items) || items.length === 0) return null

  const points = boundary.filter(point => Array.isArray(point) && point.length >= 2
    && Number.isFinite(Number(point[0])) && Number.isFinite(Number(point[1])))
  if (points.length !== boundary.length) return null
  const minXmm = Math.min(...points.map(point => Number(point[0])))
  const maxXmm = Math.max(...points.map(point => Number(point[0])))
  const minZmm = Math.min(...points.map(point => Number(point[1])))
  const maxZmm = Math.max(...points.map(point => Number(point[1])))
  if (maxXmm <= minXmm || maxZmm <= minZmm) return null

  let totalWeightKg = 0
  let transverseKgM = 0
  let longitudinalKgM = 0
  for (const item of items) {
    const weightKg = Number(item?.actualWeightKg)
    const portOriginXmm = Number(item?.xMm)
    const bowOriginZmm = Number(item?.yMm)
    if (![weightKg, portOriginXmm, bowOriginZmm].every(Number.isFinite) || weightKg <= 0) return null
    const centeredXmm = portOriginXmm - widthMm / 2
    totalWeightKg += weightKg
    transverseKgM += weightKg * (centeredXmm - referenceXmm) / 1000
    longitudinalKgM += weightKg * (bowOriginZmm - referenceZmm) / 1000
  }

  if (totalWeightKg <= 0) return null
  return {
    count: items.length,
    totalWeightKg,
    transverseKgM,
    longitudinalKgM,
    transverseOffsetM: transverseKgM / totalWeightKg,
    longitudinalOffsetM: longitudinalKgM / totalWeightKg,
    reference: { reference_x_mm: referenceXmm, reference_z_mm: referenceZmm },
    physicalRange: {
      transverse: { minM: (minXmm - referenceXmm) / 1000, maxM: (maxXmm - referenceXmm) / 1000 },
      longitudinal: { minM: (minZmm - referenceZmm) / 1000, maxM: (maxZmm - referenceZmm) / 1000 },
    },
  }
}

/** Map physical offsets to the chart's left-to-right display axis. */
export function getMomentAxisPositions(minM, maxM, offsetM, reverseAxis = false) {
  const min = Number(minM)
  const max = Number(maxM)
  const offset = Number(offsetM)
  const range = max - min
  if (![min, max, offset].every(Number.isFinite) || range <= 0) {
    return { zeroPosition: 50, valuePosition: 50 }
  }

  const toPosition = value => (reverseAxis ? (max - value) : (value - min)) / range * 100
  return {
    zeroPosition: toPosition(0),
    valuePosition: Math.min(100, Math.max(0, toPosition(offset))),
  }
}

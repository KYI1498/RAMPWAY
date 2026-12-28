// 1. 화면 · deckMoments
// Convert the Three.js scene axes back to the V7.4 STERN_40 reference axes.
export function calculateDeckMoments(items, dimensions) {
  if (!dimensions?.stern40 || dimensions.deckLengthMm !== 50200 ||
    dimensions.deckWidthMm !== 12800 || !items.length) return null
  const referenceX = 6400
  const referenceZ = 28100
  let transverse = 0, longitudinal = 0
  for (const item of items) {
    if (![item.actualWeightKg, item.xMm, item.zMm].every(Number.isFinite) || item.actualWeightKg <= 0) return null
    transverse += item.actualWeightKg * (item.zMm + dimensions.deckWidthMm / 2 - referenceX) / 1000
    longitudinal += item.actualWeightKg * (dimensions.deckLengthMm / 2 - item.xMm - referenceZ) / 1000
  }
  return { transverse, longitudinal }
}

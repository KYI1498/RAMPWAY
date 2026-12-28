// Live occupancy for virtual playback. Coordinates use the backend deck-local mm contract.
const validPoint = p => p && Number.isFinite(p.xMm) && Number.isFinite(p.yMm)

function segmentGap(a, b, moving, other) {
  const rx = (moving.widthMm + other.widthMm) / 2
  const ry = (moving.lengthMm + other.lengthMm) / 2
  const gap = t => Math.max(
    Math.abs(a.xMm + (b.xMm - a.xMm) * t - other.xMm) - rx,
    Math.abs(a.yMm + (b.yMm - a.yMm) * t - other.yMm) - ry,
  )
  let lo = 0, hi = 1
  for (let i = 0; i < 60; i++) {
    const x = (2 * lo + hi) / 3, y = (lo + 2 * hi) / 3
    if (gap(x) <= gap(y)) hi = y
    else lo = x
  }
  return Math.min(gap(0), gap(1), gap((lo + hi) / 2))
}

export function boardingOccupancyReport({ vehicleId, event, vehicles, deckId, target }) {
  const points = event?.waypoints
  const path = Array.isArray(points) && points.length >= 2 && points.every(validPoint) ? points : null
  const moving = { lengthMm: event?.lengthMm, widthMm: event?.widthMm }
  const dimensionsValid = [moving.lengthMm, moving.widthMm].every(n => Number.isFinite(n) && n > 0)
  const rows = (vehicles ?? []).map(v => {
    const base = { id: v.id, status: v.status, position: v.onboardPosition ?? v.plannedPosition ?? null }
    if (String(v.id) === String(vehicleId)) return { ...base, included: false, reason: '대상 차량' }
    if (v.status !== 'LOADED') return { ...base, included: false, reason: '승선 완료 전 또는 하선 상태' }
    const p = v.onboardPosition
    if (!v.onboardPositionVerified || !validPoint(p) || p.deckId == null)
      return { ...base, included: false, unknown: true, reason: '실제 선내 위치 미확인' }
    if (deckId == null) return { ...base, included: false, unknown: true, reason: '대상 갑판 미확인' }
    if (String(p.deckId) !== String(deckId)) return { ...base, included: false, reason: '다른 갑판' }
    const lengthMm = Number(v.lengthMm), widthMm = Number(v.widthMm)
    if (![lengthMm, widthMm].every(n => Number.isFinite(n) && n > 0))
      return { ...base, included: true, unknown: true, reason: '차량 제원 미확인' }
    const minGapMm = path && dimensionsValid ? Math.min(...path.slice(1).map((b, i) =>
      segmentGap(path[i], b, moving, { ...p, lengthMm, widthMm }))) : null
    const blocked = minGapMm != null && minGapMm < 600 - 1e-6
    return { ...base, included: true, minGapMm, blocked, reason: blocked ? '600mm 이격 미달' : '실제 승선 차량' }
  })
  const reason = !path || !dimensionsValid ? '검증 경로 또는 차량 제원 없음'
    : rows.some(r => r.unknown) ? '실제 점유 정보 미확인'
    : rows.some(r => r.blocked) ? '600mm 이격 미달' : null
  return { vehicleId, source: path?.[0] ?? null, target: target ?? path?.at(-1) ?? null,
    requiredGapMm: 600, rows, reason, ok: !reason }
}


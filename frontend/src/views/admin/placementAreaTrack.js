// 1. 화면 · placementAreaTrack
/** Original policy segments stay fixed. Released area remains inside its original segment. */
export function placementAreaTrack(pools) {
  const amount = value => Math.max(0, Number(value) || 0)
  const general = pools.find(pool => pool.pool === 'GENERAL')
  let generalOverflow = Math.max(0, amount(general?.usedAreaMm2) - amount(general?.reservedAreaMm2))

  return pools.map(pool => {
    const base = amount(pool.reservedAreaMm2)
    if (pool.pool === 'GENERAL') {
      const used = Math.min(base, amount(pool.usedAreaMm2))
      const incoming = amount(pool.transferredInAreaMm2)
      const overflow = Math.max(0, amount(pool.usedAreaMm2) - base)
      const remaining = Math.min(base - used, Math.max(0, amount(pool.remainingAreaMm2) - Math.max(0, incoming - overflow)))
      return { ...pool, parts: parts(base, used, remaining, 0, 0) }
    }
    const released = Math.min(base, amount(pool.releasedToGeneralAreaMm2))
    const protectedBase = base - released
    const used = Math.min(protectedBase, amount(pool.usedAreaMm2))
    const remaining = Math.min(protectedBase - used, amount(pool.remainingAreaMm2))
    // The API reports aggregate general usage. Show overflow in released segments in legend order.
    const transferUsed = Math.min(released, generalOverflow)
    generalOverflow -= transferUsed
    return { ...pool, parts: parts(base, used, remaining, transferUsed, released - transferUsed) }
  })
}

function parts(base, used, remaining, transferUsed, transferFree) {
  const widths = { used, remaining, transferUsed, transferFree }
  return Object.entries(widths).filter(([, value]) => value > 0 && base > 0)
    .map(([kind, value]) => ({ kind, width: 100 * value / base, area: value }))
}

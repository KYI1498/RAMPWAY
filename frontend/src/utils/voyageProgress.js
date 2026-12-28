// 1. 공통 도우미 · voyageProgress
const STOP_COMPLETE = new Set(['DEPARTED', 'COMPLETED'])
const VOYAGE_KNOWN = new Set(['SCHEDULED', 'BOARDING', 'SAILING', 'COMPLETED', 'CANCELLED'])

const orderOf = (stop, index) => Number(stop?.stopOrder ?? stop?.stopSequence ?? index)
const sameId = (a, b) => a != null && b != null && String(a) === String(b)

function ordered(stops) {
  return [...(Array.isArray(stops) ? stops : [])]
    .map((stop, index) => ({ stop, index }))
    .sort((a, b) => orderOf(a.stop, a.index) - orderOf(b.stop, b.index))
    .map(({ stop }) => stop)
}

function matchingSegment(segments, from, to) {
  if (!from?.id || !to?.id) return null
  return (Array.isArray(segments) ? segments : []).find(segment =>
    sameId(segment.departureStopId, from.id)
      && sameId(segment.arrivalStopId, to.id)
      && String(segment.status ?? '').toUpperCase() !== 'CANCELLED') ?? null
}

/**
 * Public voyage and stop statuses define the display position.
 * A vessel is shown at sea only when a matching saved segment exists.
 */
export function getVoyageProgress(voyage = {}, stops = voyage?.stops, segments = voyage?.segments) {
  const route = ordered(stops)
  const status = String(voyage?.status ?? '').toUpperCase()
  let currentStop = null
  let previousStop = null
  let nextStop = null
  let activeSegment = null
  let position = { kind: 'none' }

  if (status === 'SCHEDULED') {
    if (route[0] && String(route[0].status ?? 'SCHEDULED').toUpperCase() === 'SCHEDULED') {
      currentStop = route[0]
      nextStop = route[1] ?? null
      position = { kind: 'stop', stopId: route[0].id }
    }
  } else if (status === 'BOARDING') {
    const activeStops = route.filter(stop => ['ARRIVED', 'BOARDING'].includes(String(stop.status ?? '').toUpperCase()))
    if (activeStops.length === 1) {
      currentStop = activeStops[0]
      const index = route.indexOf(currentStop)
      previousStop = route[index - 1] ?? null
      nextStop = route[index + 1] ?? null
      position = { kind: 'stop', stopId: currentStop.id }
    }
  } else if (status === 'SAILING') {
    const departureIndex = route.findLastIndex(stop => String(stop.status ?? '').toUpperCase() === 'DEPARTED')
    const from = departureIndex >= 0 ? route[departureIndex] : null
    const to = departureIndex >= 0 ? route[departureIndex + 1] : null
    activeSegment = matchingSegment(segments, from, to)
    if (activeSegment && String(to.status ?? '').toUpperCase() === 'SCHEDULED') {
      previousStop = from
      nextStop = to
      position = { kind: 'segment', segmentId: activeSegment.id, fromStopId: from.id, toStopId: to.id }
    } else {
      activeSegment = null
    }
  } else if (status === 'COMPLETED') {
    currentStop = route.at(-1) ?? null
    previousStop = route.at(-2) ?? null
    if (currentStop) position = { kind: 'stop', stopId: currentStop.id }
  }

  const known = VOYAGE_KNOWN.has(status)
  const stopState = stop => {
    const stopStatus = String(stop?.status ?? '').toUpperCase()
    if (status === 'CANCELLED') return 'cancelled'
    if (stopStatus === 'CANCELLED') return 'cancelled'
    if (status === 'COMPLETED' || STOP_COMPLETE.has(stopStatus)) return 'done'
    if (sameId(stop?.id, currentStop?.id)) return 'current'
    if (sameId(stop?.id, nextStop?.id)) return 'next'
    return 'pending'
  }

  return {
    status,
    statusKnown: known,
    route,
    currentStop,
    previousStop,
    nextStop,
    activeSegment,
    position,
    stopState,
    locationUnknown: !known || (status === 'SAILING' && position.kind !== 'segment')
      || (status === 'BOARDING' && position.kind !== 'stop')
      || (status === 'SCHEDULED' && position.kind !== 'stop'),
  }
}

export function voyageStatusKey(status) {
  const key = String(status ?? '').toUpperCase()
  return VOYAGE_KNOWN.has(key) ? key : 'UNKNOWN'
}

export function voyageStopStatusKey(status) {
  const key = String(status ?? '').toUpperCase()
  if (key === 'ARRIVED') return 'arrived'
  if (key === 'BOARDING') return 'boarding'
  if (key === 'DEPARTED' || key === 'COMPLETED') return 'done'
  if (key === 'CANCELLED') return 'cancelled'
  if (key === 'SCHEDULED') return 'pending'
  return 'unknown'
}

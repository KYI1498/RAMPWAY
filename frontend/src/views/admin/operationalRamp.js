// Only the selected active stop may show its ramp open.
export function isOperationalRampOpen(progress, selectedStopId) {
  if (!progress?.currentStop || selectedStopId == null) return false
  return String(progress.currentStop.id) === String(selectedStopId)
    && ['ARRIVED', 'BOARDING'].includes(progress.currentStop.status)
    && !['SAILING', 'COMPLETED', 'CANCELLED'].includes(progress.status)
}

// Never start playback before the server confirms the operation.
export async function runConfirmedVehicleOperation({ request, held, onConfirmed, onPlaybackError, refresh }) {
  try { await request() }
  catch (error) { held?.cancel(); throw error }
  onConfirmed()
  try { await held?.complete() }
  catch (error) { held?.cancel(); onPlaybackError(error) }
  await refresh()
}

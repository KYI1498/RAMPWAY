// 1. 서버 요청 및 응답 · reservationChanges
import { http } from './http'
import { requestPlacementPreview } from './booking'

const reservationPath = id => '/reservations/' + encodeURIComponent(id)
const orderPath = order => '/reservations/orders/' + encodeURIComponent(order)

async function post(path, body, token, key) {
  const { data } = await http.post(path, body, {
    headers: { Authorization: `Bearer ${token}`, ...(key && { 'Idempotency-Key': key }) },
  })
  return data
}

export function addReservationPassengers(id, additionalPassengers, token, key) {
  return post(reservationPath(id) + '/changes', { additionalPassengers }, token, key)
}

export function reduceReservationPassengers(id, passengerIds, replacementDriverId, token, key) {
  return post(reservationPath(id) + '/changes/passenger-reduction', { passengerIds, replacementDriverId }, token, key)
}

export async function changeReservationSchedule({ leg, destination, hasVehicle, order, token, key, attempt }) {
  const base = order ? orderPath(order.orderNumber) : reservationPath(leg.id)
  let previewId
  if (hasVehicle) {
    const scope = order ? base + '/legs/' + encodeURIComponent(leg.id) : base
    if (!attempt.previewId) {
      const preview = await post(scope + '/changes/schedule/vehicle/preview', destination, token)
      attempt.previewId = await requestPlacementPreview(destination, preview.vehicleModelId, preview.previewContext, { token, kind: 'SCHEDULE', reservationId: leg.id })
    }
    previewId = attempt.previewId
  }
  if (order) {
    const direction = order.reservations[0].id === leg.id ? 'outbound' : 'inbound'
    return post(base + '/changes/schedule/priced', { [direction]: { destination, previewId } }, token, key)
  }
  return hasVehicle
    ? post(base + '/changes/schedule/vehicle', { destination, previewId }, token, key)
    : post(base + '/changes/schedule/priced', destination, token, key)
}

export async function previewReplacement(leg, vehicle, token) {
  const base = reservationPath(leg.id)
  const preview = await post(base + '/changes/vehicle/preview', vehicle, token)
  const destination = { voyageId: leg.voyageId, boardingStopId: leg.boardingStopId, alightingStopId: leg.alightingStopId }
  const { requestId, replacedVehicleId, allowedSpacePools, segmentRevisions, inputFingerprint } = preview
  const previewId = await requestPlacementPreview(destination, vehicle.vehicleModelId,
    { allowedSpacePools, segmentRevisions, inputFingerprint },
    { token, kind: 'REPLACEMENT', reservationId: leg.id, requestId })
  return { requestId, previewId }
}

export function confirmReplacement(id, preview, token) {
  return post(reservationPath(id) + '/changes/vehicle', preview, token)
}

export function cancelOrderLeg(orderNumber, id, token) {
  return post(orderPath(orderNumber) + '/legs/' + encodeURIComponent(id) + '/cancel', {}, token)
}

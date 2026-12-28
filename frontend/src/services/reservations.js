// 1. 서버 요청 및 응답 · reservations
import { http } from './http'

const auth = token => ({ Authorization: `Bearer ${token}` })
const idPath = id => '/reservations/' + encodeURIComponent(id)
async function read(url, token, params, signal) {
  const { data } = await http.get(url, { params, signal, headers: auth(token) })
  return data
}

export const listMyReservations = (token, page, signal) => read('/reservations', token, { page, size: 10 }, signal)
export const getReservation = (token, id, signal) => read(idPath(id), token, undefined, signal)
export const listReservationPassengers = (token, id, page, signal) => read(idPath(id) + '/passengers', token, { page, size: 10 }, signal)
export const listReservationVehicles = (token, id, page, signal) => read(idPath(id) + '/vehicles', token, { page, size: 10 }, signal)
export const getVehicleDeckPosition = (token, id, vehicle, signal) =>
  read(idPath(id) + '/vehicles/' + encodeURIComponent(vehicle) + '/deck-position', token, undefined, signal)
export const getVehicleCallStatus = (token, id, vehicle, signal) =>
  read(idPath(id) + '/vehicles/' + encodeURIComponent(vehicle) + '/call-status', token, undefined, signal)
export const getGuestSession = (token, signal) => read('/auth/guest/session', token, undefined, signal)
export const getGuestReservation = (token, signal) => read('/guest/reservations/me', token, undefined, signal)
export async function lookupGuestReservation(reservationNumber) {
  // 공개 일정 조회에는 예매번호만 보낸다.
  const { data } = await http.post('/guest/reservations/lookup', { reservationNumber })
  return data
}
export const getReservationOrder = (token, number, signal) => read('/reservations/orders/' + encodeURIComponent(number), token, undefined, signal)
export const getPayment = (token, id, signal) => read('/payments/' + encodeURIComponent(id), token, undefined, signal)
export const listPaymentRefunds = (token, id, page, signal) => read('/payments/' + encodeURIComponent(id) + '/refunds', token, { page, size: 10 }, signal)
export const getRefund = (token, id, signal) => read('/refunds/' + encodeURIComponent(id), token, undefined, signal)

async function requestGuestLookupCode(identifier, email, challengeId) {
  const { data } = challengeId
    ? await http.post('/auth/guest/challenges/resend', { challengeId })
    : await http.post('/auth/guest/challenges', { purpose: 'MANAGE', ...identifier, email })
  return data
}

export const requestGuestOrderCode = (orderNumber, email, challengeId) =>
  requestGuestLookupCode({ orderNumber }, email, challengeId)

export const requestGuestReservationCode = (reservationNumber, email, challengeId) =>
  requestGuestLookupCode({ reservationNumber }, email, challengeId)

// 차량번호와 예약 이메일로 본인확인 코드를 요청한다.
export const requestGuestPlateCode = (plateNumber, email, operationDate, challengeId) =>
  requestGuestLookupCode({ plateNumber, operationDate: operationDate || null }, email, challengeId)

export async function endGuestSession(token) {
  await http.delete('/auth/guest/session', { headers: auth(token) })
}

// 2. 예약 취소
export async function cancelReservation(token, id, reason) {
  const { data } = await http.post(idPath(id) + '/cancel', reason ? { reason } : {}, { headers: auth(token) })
  return data
}

// 3. 예약 순서 취소
export async function cancelReservationOrder(token, orderNumber, key) {
  const path = '/reservations/orders/' + encodeURIComponent(orderNumber) + '/cancel'
  const { data } = await http.post(path, {}, {
    headers: { ...auth(token), 'Idempotency-Key': key },
  })
  return data
}

export async function requestRefund(token, id, body, idempotencyKey) {
  const { data } = await http.post('/payments/' + encodeURIComponent(id) + '/refunds', body, {
    headers: { ...auth(token), 'Idempotency-Key': idempotencyKey },
  })
  return data
}

import axios from 'axios'
import { http } from './http'
import { listPorts } from './catalogs'

const bookingPortNames = {
  incheon: '인천', jawol: '자월', seungbong: '승봉', daeijak: '대이작', soijak: '소이작',
}

// 화면의 번역 키는 DB 항구 코드와 다를 수 있어 서버가 반환한 ID로 검색한다.
async function resolveBookingPorts(request, signal) {
  if (!bookingPortNames[request.from] || !bookingPortNames[request.to]) return request
  const ports = []
  let page = 0
  let result
  do {
    result = await listPorts(page++, signal)
    if (!Array.isArray(result?.content)) throw new Error('항구 목록을 확인해 주세요.')
    ports.push(...result.content)
  } while (page < result.totalPages)
  const find = key => ports.find(port => port.name?.replace(/도$/, '') === bookingPortNames[key])?.id
  const departurePortId = find(request.from)
  const arrivalPortId = find(request.to)
  if (!departurePortId || !arrivalPortId) throw new Error('선택한 항구를 조회할 수 없습니다.')
  const { from, to, ...rest } = request
  return { ...rest, departurePortId, arrivalPortId }
}

// AI는 Vue에서 직접 호출한다. 예약 서버에 보내는 Bearer 토큰과 예약자 개인정보는 전달하지 않는다.
const aiOrigin = import.meta.env.VITE_AI_API_BASE_URL?.replace(/\/+$/, '')

export class BookingSubmissionError extends Error {
  constructor(status) {
    super(status)
    this.status = status
  }
}

export async function searchBookingTrips(request, demo, page = 0, signal) {
  const params = await resolveBookingPorts(request, signal)
  const { data } = await http.get('/voyages', { params: { ...params, page, size: 10 }, signal })
  return data
}

export async function lookupBookingVehicle(plateNumber, demo, accessToken) {
  // 이 요청에만 회원 토큰이나 비회원 CREATE 토큰을 보낸다.
  const { data } = await http.post('/booking/vehicle-lookup', { plateNumber }, {
    headers: { Authorization: `Bearer ${accessToken}` },
  })
  return data.matched ? {
    model: data.modelName,
    vehicleModelId: data.vehicleModelId,
    fareClassCode: data.fareClassCode,
  } : null
}

export async function requestBookingEmailCode(email, challengeId) {
  if (challengeId) {
    const { data } = await http.post('/auth/guest/challenges/resend', { challengeId })
    return data
  }
  const { data } = await http.post('/auth/guest/challenges', { email, purpose: 'CREATE' })
  return data
}

export async function verifyBookingEmailCode(challengeId, code) {
  const { data } = await http.post('/auth/guest/challenges/verify', { challengeId, code })
  return data
}

export async function quoteBooking(request, demo) {
  // 운항 목록의 항차 ID는 견적 계약에서 voyageId라는 이름을 사용한다.
  const trips = request.trips.map(trip => ({
    voyageId: trip.id, boardingStopId: trip.boardingStopId, alightingStopId: trip.alightingStopId,
    date: trip.date, surcharge: Boolean(trip.surcharge),
  }))
  const { data } = await http.post('/reservations/quote', { ...request, trips })
  return data
}

export async function requestPlacementPreview(leg, vehicleModelId, previewContext, replacement) {
  // 도서민 신청이나 자격 상태로 공간을 추정하지 않고 서버가 구간별로 허용한 후보만 사용한다.
  if (!Array.isArray(previewContext?.allowedSpacePools) || !previewContext.allowedSpacePools.length) {
    throw new BookingSubmissionError('previewUnavailable')
  }
  if (!aiOrigin) throw new BookingSubmissionError('previewUnavailable')
  let preview
  try {
    const { data } = await axios.post(`${aiOrigin}/api/ai/placement/recommend`, {
      mode: 'PREVIEW',
      voyageId: leg.voyageId,
      boardingStopId: leg.boardingStopId,
      alightingStopId: leg.alightingStopId,
      vehicles: [{ vehicleModelId }],
      previewContext,
      ...(replacement && { replacement }),
    }, { timeout: 8000 })
    preview = data
  } catch {
    throw new BookingSubmissionError('previewUnavailable')
  }
  if (preview?.available !== true) {
    throw new BookingSubmissionError(preview?.available === false ? 'placementUnavailable' : 'previewUnavailable')
  }
  if (typeof preview.previewId !== 'string' || !/^[A-Za-z0-9_-]{1,128}$/.test(preview.previewId)) {
    throw new BookingSubmissionError('previewUnavailable')
  }
  return preview.previewId
}

async function prepareReservation(request, accessToken) {
  let previewId
  if (request.vehicles.length) {
    const { vehicleModelId, plateNumber, savedVehicleId } = request.vehicles[0]
    const { data: capacity } = await http.post('/reservations/availability', {
      ...request.leg,
      passengers: request.passengers.length,
      vehicles: 1,
      vehicleModelId, plateNumber, savedVehicleId,
    }, { headers: { Authorization: `Bearer ${accessToken}` } })
    if (capacity?.available !== true) {
      throw new BookingSubmissionError(capacity?.available === false ? 'capacityUnavailable' : 'previewUnavailable')
    }

    previewId = await requestPlacementPreview(request.leg, vehicleModelId, capacity.previewContext)
  }

  return previewId ? { ...request, previewId } : request
}

async function createReservation(path, request, accessToken) {
  try {
    const { data } = await http.post(path, request, {
      headers: { Authorization: `Bearer ${accessToken}` },
    })
    return data
  } catch (error) {
    if (!error.response || [502, 504].includes(error.response.status)) {
      throw new BookingSubmissionError('reservationUncertain')
    }
    throw error
  }
}

export async function submitBookingReservation(request, accessToken) {
  const data = await createReservation('/reservations', await prepareReservation(request, accessToken), accessToken)
  if (!data?.id || !data.reservationNumber) throw new BookingSubmissionError('reservationUncertain')
  return data
}

export async function submitRoundTripReservation(request, accessToken) {
  const [outbound, inbound] = await Promise.all([
    prepareReservation(request.outbound, accessToken),
    prepareReservation(request.inbound, accessToken),
  ])
  const data = await createReservation('/reservations/round-trip', { outbound, inbound }, accessToken)
  if (!data?.roundTripRootId || !data.outbound?.reservationNumber || !data.inbound?.reservationNumber) {
    throw new BookingSubmissionError('reservationUncertain')
  }
  return { ...data, id: data.roundTripRootId, reservationNumber: data.outbound.reservationNumber }
}

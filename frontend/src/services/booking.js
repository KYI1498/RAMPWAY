// 1. 예약, 차량 조회, 이메일 인증 API 연결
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

export class BookingSubmissionError extends Error {
  constructor(status) {
    super(status)
    this.status = status
  }
}

export async function searchBookingTrips(request, page = 0, signal) {
  const params = await resolveBookingPorts(request, signal)
  const { data } = await http.get('/voyages', { params: { ...params, page, size: 10 }, signal })
  return data
}

export async function lookupBookingVehicle(plateNumber, accessToken) {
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

export async function quoteBooking(request) {
  // 운항 목록의 항차 ID는 견적 계약에서 voyageId라는 이름을 사용한다.
  const trips = request.trips.map(trip => ({
    voyageId: trip.id, boardingStopId: trip.boardingStopId, alightingStopId: trip.alightingStopId,
    date: trip.date, surcharge: Boolean(trip.surcharge),
  }))
  const { data } = await http.post('/reservations/quote', { ...request, trips })
  return data
}

export async function requestPlacementPreview(leg, vehicleModelId, previewContext, options = {}) {
  // 생성 미리보기만 토큰 없이 가능하다. 기존 예약 변경은 인증이 필요하다.
  const kind = options.kind || 'BOOKING'
  if (!previewContext?.inputFingerprint || !previewContext.allowedSpacePools?.length || (kind !== 'BOOKING' && !options.token))
    throw new BookingSubmissionError('previewUnavailable')
  let preview
  try {
    const { data } = await http.post('/reservations/placement-preview', {
      voyageId: leg.voyageId, boardingStopId: leg.boardingStopId, alightingStopId: leg.alightingStopId,
      vehicleModelId, passengers: options.passengers, plateNumber: options.plateNumber,
      savedVehicleId: options.savedVehicleId, kind,
      reservationId: options.reservationId, requestId: options.requestId,
      inputFingerprint: previewContext.inputFingerprint,
    }, { headers: options.token ? { Authorization: `Bearer ${options.token}` } : {}, timeout: 180000 })
    preview = data
  } catch {
    throw new BookingSubmissionError('previewUnavailable')
  }
  if (preview?.available !== true) {
    throw new BookingSubmissionError(preview?.available === false ? 'placementUnavailable' : 'previewUnavailable')
  }
  if (typeof preview.previewId !== 'string' || !/^[A-Za-z0-9_-]{1,128}$/.test(preview.previewId))
    throw new BookingSubmissionError('previewUnavailable')
  return preview.previewId
}

/**
 * 다중 차량 예약 연결(2~10대). 기존 백엔드 BatchVehicleBookingService를 사용한다.
 * vehicles에는 번호판·모델 ID·driverPassengerIndex·rate를 최종 예약과 동일하게 전달한다.
 * 운전자 인덱스는 승객 배열의 0부터 시작하며 차량별로 달라야 한다(5대면 최소 여객 5명).
 * 서버가 중복 번호판/운전자, 소유권, 중량, 공간 정책, 전체 배치를 검증한다.
 * 반환 previewId는 이 전체 입력에 묶인 일회용 판정이며 예약 확정이나 결제 완료가 아니다.
 * 번호판 조회 승인 설정과 차량 마스터 등록은 별개이므로 이 함수에서 DB 차량을 생성하지 않는다.
 */
async function requestBatchPlacement(leg, vehicles, passengers, accessToken) {
  let preview
  try {
    const { data } = await http.post('/reservations/placement-preview/batch', {
      leg: { voyageId: leg.voyageId, boardingStopId: leg.boardingStopId, alightingStopId: leg.alightingStopId },
      passengers, vehicles,
    }, { headers: accessToken ? { Authorization: `Bearer ${accessToken}` } : {}, timeout: 180000 })
    preview = data
  } catch (error) {
    // 통신·서버 장애와 입력/정책 거절을 구분한다. 실패한 판정으로 예약을 강행하지 않는다.
    if (!error.response || error.response.status >= 500) throw new BookingSubmissionError('previewUnavailable')
    throw error
  }
  if (preview?.available !== true) throw new BookingSubmissionError('placementUnavailable')
  if (typeof preview.previewId !== 'string' || !/^[A-Za-z0-9_-]{1,128}$/.test(preview.previewId))
    throw new BookingSubmissionError('previewUnavailable')
  return preview.previewId
}

// 결제 확인 화면으로 이동하기 전에 각 항차의 차량 배치 가능 여부를 확인한다.
export async function checkBookingPlacement(legs, vehicles, passengers, accessToken, onProgress = () => {}) {
  // 여객 전용(0대)은 기존처럼 배치 검사를 생략하고, 1대는 아래 단일 판정 경로를 유지한다.
  if (!vehicles.length) return []
  if (vehicles.length > 1) {
    onProgress('capacity', 'active')
    // 왕복이면 각 편의 판정을 따로 받는다. 한 편이라도 실패하면 다음 단계로 진행하지 않는다.
    const previews = await Promise.all(legs.map(async leg => ({
      ...leg, previewId: await requestBatchPlacement(leg, vehicles, passengers, accessToken),
    })))
    // 서버 일괄 API가 전체 차량의 수용량·공간 정책·배치를 함께 검증한다.
    for (const key of ['capacity', 'policy', 'preview']) onProgress(key, 'passed')
    return previews
  }
  const vehicle = vehicles[0]
  let capacityPassed = 0
  let previewPassed = 0
  let policyPassed = 0
  onProgress('capacity', 'active')
  const previews = await Promise.all(legs.map(async leg => {
    let capacity
    try {
      const { data } = await http.post('/reservations/availability', {
        ...leg, passengers, vehicles: 1, vehicleModelId: vehicle.vehicleModelId, plateNumber: vehicle.plateNumber,
      }, { headers: accessToken ? { Authorization: `Bearer ${accessToken}` } : {} })
      capacity = data
    } catch {
      throw new BookingSubmissionError('previewUnavailable')
    }
    if (capacity?.available !== true) {
      throw new BookingSubmissionError(capacity?.available === false ? 'capacityUnavailable' : 'previewUnavailable')
    }
    if (++capacityPassed === legs.length) onProgress('capacity', 'passed')
    // 수용량 응답의 허용 공간과 입력 지문을 확인한 뒤 AI 판정을 시작한다.
    if (!capacity.previewContext?.allowedSpacePools?.length || !capacity.previewContext?.inputFingerprint)
      throw new BookingSubmissionError('previewUnavailable')
    if (++policyPassed === legs.length) onProgress('policy', 'passed')
    onProgress('preview', 'active')
    const previewId = await requestPlacementPreview(leg, vehicle.vehicleModelId, capacity.previewContext, {
      token: accessToken, passengers, plateNumber: vehicle.plateNumber,
    })
    if (++previewPassed === legs.length) onProgress('preview', 'passed')
    return { ...leg, previewId }
  }))
  return previews
}

async function prepareReservation(request, accessToken) {
  // 미리 확인한 판정은 서버가 예약 저장 시 잠금 상태에서 다시 검증한다.
  let previewId = request.previewId
  if (request.vehicles.length > 1 && !previewId) {
    // 리뷰 단계의 판정이 없거나 만료되어 제거됐으면 전체 차량을 다시 판정한다.
    // 첫 차량만으로 만든 단일 previewId를 다중 차량 예약에 대신 사용할 수 없다.
    previewId = await requestBatchPlacement(request.leg, request.vehicles, request.passengers.length, accessToken)
  }
  if (request.vehicles.length && !previewId) {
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

    previewId = await requestPlacementPreview(request.leg, vehicleModelId, capacity.previewContext, { token: accessToken, passengers: request.passengers.length, plateNumber, savedVehicleId })
  }

  // 최종 저장 시 서버가 판정의 입력 일치·유효기간·재사용 여부를 다시 검사한다.
  return previewId ? { ...request, previewId } : request
}

// 2. 예약 생성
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

// 3. 예약 예약 제출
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

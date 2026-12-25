
import {
  listPorts,
  listVessels,
  getVessel,
  getPort,
  listVoyageStatus,
  listVoyageStops,
  listVoyageSegments,
  listVoyageTimetables,
} from './catalogs'

import {
  getVoyageDetails,
} from './voyageDetails'

import {
  getReservation,
  listReservationVehicles,
  getGuestReservation,
} from './reservations'


/**
 * 한국 기준 현재 날짜
 */
export function getOperationDate() {
  return new Date().toLocaleDateString('sv-SE', {
    timeZone: 'Asia/Seoul',
  })
}


/**
 * 항구 목록 조회
 */
export async function fetchGuidancePorts({
  page = 0,
  signal,
} = {}) {
  return listPorts(page, signal)
}


/**
 * 선박 목록 조회
 */
export async function fetchGuidanceVessels({
  page = 0,
  signal,
} = {}) {
  return listVessels(page, signal)
}


/**
 * 항구 상세 조회
 */
export async function fetchGuidancePort(
  portId,
  signal,
) {
  return getPort(portId, signal)
}


/**
 * 선박 상세 조회
 */
export async function fetchGuidanceVessel(
  vesselId,
  signal,
) {
  return getVessel(vesselId, signal)
}


/**
 * 날짜별 운항 현황 조회
 */
export async function fetchLiveVoyages({
  date = getOperationDate(),
  page = 0,
  signal,
} = {}) {
  return listVoyageStatus(
    {
      date,
      page,
    },
    signal,
  )
}


/**
 * 항차 상세 및 기항지, 운항 구간 조회
 */
export async function fetchVoyageTracking(
  voyageId,
  signal,
) {
  if (!/^\d+$/.test(String(voyageId ?? ''))) {
    throw new Error('유효한 항차 ID가 필요합니다.')
  }

  const [voyage, stops, segments] = await Promise.all([
    getVoyageDetails({
      id: voyageId,
      signal,
    }),

    listVoyageStops(
      voyageId,
      0,
      signal,
    ),

    listVoyageSegments(
      voyageId,
      0,
      signal,
    ),
  ])

  return {
    voyage,
    stops,
    segments,
    lastUpdatedAt: new Date().toISOString(),
  }
}


/**
 * 운항 시간표 조회
 */
export async function fetchGuidanceTimetables(
  params = {},
  signal,
) {
  return listVoyageTimetables(
    params,
    signal,
  )
}


/**
 * 회원 개인 예약 및 차량 정보 조회
 *
 * 반드시 고객 인증 토큰을 사용한다.
 */
export async function fetchPersonalBoarding({
  token,
  reservationId,
  signal,
}) {
  if (!token) {
    throw new Error('고객 인증 정보가 필요합니다.')
  }

  if (!reservationId) {
    throw new Error('예약 ID가 필요합니다.')
  }

  const [reservation, vehicles] = await Promise.all([
    getReservation(
      token,
      reservationId,
      signal,
    ),

    listReservationVehicles(
      token,
      reservationId,
      0,
      signal,
    ),
  ])

  return {
    reservation,
    vehicles,
    lastUpdatedAt: new Date().toISOString(),
  }
}


/**
 * 인증된 비회원 예약 조회
 */
export async function fetchGuestBoarding({
  token,
  signal,
}) {
  if (!token) {
    throw new Error('비회원 인증 정보가 필요합니다.')
  }

  const reservation = await getGuestReservation(
    token,
    signal,
  )

  return {
    reservation,
    lastUpdatedAt: new Date().toISOString(),
  }
}

// 1. 서버 요청 및 응답 · fieldBoarding
import { http } from './http'
import { useAdminAuthStore } from '../stores/adminAuth'

function headers(extra = {}) {
  const token = useAdminAuthStore().adminAccessToken()
  if (!token) throw new Error('관리자 세션이 만료되었습니다.')
  return { Authorization: `Bearer ${token}`, ...extra }
}

export const getFieldOperationContext = () => http.get('/admin/field-operation-context', {
  headers: headers(),
}).then(response => response.data || null)

export const getFieldBoardingStops = (date, signal) => http.get('/admin/dashboard/summary', {
  params: { date, page: 0, size: 100 }, signal, headers: headers(),
}).then(response => response.data)

export const getFieldBoardingVehicles = (voyageId, stopId, page, size, signal) => http.get(
  `/admin/voyages/${voyageId}/reservations`,
  { params: { voyageStopId: stopId, queue: 'BOARDING_ALL', page, size }, signal, headers: headers() },
).then(response => response.data)

export const markFieldVehicleLoaded = (vehicleId, stopId, key) => http.patch(
  `/reservation-vehicles/${vehicleId}/load`, { voyageStopId: stopId },
  { headers: headers({ 'Idempotency-Key': key }) },
)

export const markFieldVehicleNoShow = (vehicleId, stopId, key) => http.patch(
  `/admin/reservation-vehicles/${vehicleId}/no-show`, { voyageStopId: stopId },
  { headers: headers({ 'Idempotency-Key': key }) },
)

// 차량 접수는 서버의 기항지 상태와 처리 조건을 따른다.
export const checkInFieldVehicle = (vehicleId, stopId, key) => http.patch(
  `/reservation-vehicles/${vehicleId}/check-in`, { voyageStopId: stopId },
  { headers: headers({ 'Idempotency-Key': key }) },
)

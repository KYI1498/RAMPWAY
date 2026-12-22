import { http } from './http'
import { useAdminAuthStore } from '../stores/adminAuth'

function headers(extra = {}) {
  const token = useAdminAuthStore().adminAccessToken()
  if (!token) throw new Error('관리자 세션이 만료되었습니다.')
  return { Authorization: `Bearer ${token}`, ...extra }
}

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

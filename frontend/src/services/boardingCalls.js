// 1. 승선 호출과 현장 처리 API 연결
import { useAdminAuthStore } from '../stores/adminAuth'
import { http } from './http'

function headers() {
  return { Authorization: 'Bearer ' + useAdminAuthStore().adminAccessToken() }
}
const path = stop => '/admin/voyage-stops/' + encodeURIComponent(stop) + '/boarding-calls'
export const getBoardingCall = stop => http.get(path(stop), { headers: headers() }).then(r => r.data)
export const callBoarding = (stop, action, vehicleId) => http.post(path(stop) + '/' + action, null, {
  headers: headers(), params: vehicleId == null ? {} : { vehicleId },
}).then(r => r.data)
export const listBoardingAlerts = () => http.get('/admin/boarding-alerts', { headers: headers() }).then(r => r.data)
export const listVesselBoardingUpdates = () => http.get('/admin/boarding-updates', { headers: headers() }).then(r => r.data)
export const decideBoarding = (stop, vehicle, noShow) => http.post(path(stop) + '/' + vehicle + '/confirm', null, {
  headers: headers(), params: { noShow },
}).then(r => r.data)

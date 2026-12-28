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

// 시연 호출은 실제 승선 처리 API와 분리한다.
const demoPath = stop => '/admin/voyage-stops/' + encodeURIComponent(stop) + '/demo-boarding-calls'
export const publishDemoBoarding = (stop, previewId, vehicleId) =>
  http.post(demoPath(stop), { previewId, vehicleId: Number(vehicleId) }, { headers: headers() })
    .then(response => response.data)
export const clearDemoBoarding = stop => http.delete(demoPath(stop), { headers: headers() })

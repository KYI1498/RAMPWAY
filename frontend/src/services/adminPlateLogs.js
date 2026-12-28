// 1. 서버 요청 및 응답 · adminPlateLogs
import { useAdminAuthStore } from '../stores/adminAuth'
import { http } from './http'
import { requireAiApiBase } from './aiEndpoints'

const headers = () => ({ Authorization: 'Bearer ' + useAdminAuthStore().adminAccessToken() })
const cameraBase = () => requireAiApiBase()
export const getIncheonRecognitionContext = () => http.get('/admin/plate-logs/incheon-context', { headers: headers() }).then(r => r.data)
export const getIncheonRecognitionVoyages = (date, signal) => http.get('/admin/plate-logs/incheon-voyages', {
  headers: headers(), params: { date }, signal,
}).then(r => r.data)
export const lookupPlateReservations = (stop, plate, signal, entryOnly = false) => http.get('/admin/plate-logs/reservation-lookup', {
  headers: headers(), signal, params: { voyageStopId: stop, plate, entryOnly },
}).then(r => r.data)

export const getCameraResults = (cameraId, signal) => http.get(`${cameraBase()}/api/cameras/${encodeURIComponent(cameraId)}/results`, { signal }).then(r => r.data)
export const getCameraStatus = (cameraId, signal) => http.get(`${cameraBase()}/api/cameras/${encodeURIComponent(cameraId)}/status`, { signal }).then(r => r.data)
export const cameraStreamUrl = cameraId => `${cameraBase()}/api/cameras/${encodeURIComponent(cameraId)}/stream`
export const cameraAction = (id, action, body) => http.post(`${cameraBase()}/api/cameras/${encodeURIComponent(id)}/${action}`, body).then(r => r.data)
export const importPlateResult = body => http.post('/admin/plate-logs/ai-import', body, { headers: headers() }).then(r => r.data)
export const correctPlateLog = (id, plateNumber, reason) => http.patch(
  `/admin/plate-logs/${id}/correction`, { plateNumber, reason }, { headers: headers() },
).then(r => r.data)
export const matchPlateLog = (id, reservationVehicleId) => http.patch(
  `/admin/plate-logs/${id}/match`, null, { headers: headers(), params: { reservationVehicleId } },
).then(r => r.data)

export const getPlateLogs = (stop, signal, page = 0, size = 10, recognitionType) => http.get('/admin/plate-logs', { headers: headers(), signal, params: { voyageStopId: stop, page, size, recognitionType } }).then(r => r.data)
export const getPlateCrop = (id, signal) => http.get(`/admin/plate-logs/${id}/crop`, { headers: headers(), signal, responseType: 'blob' }).then(r => r.data)
export const getLivePlateCrop = (stop, camera, track, signal) => http.get(`/admin/plate-logs/live-crop/${track}`, {
  headers: headers(), signal, responseType: 'blob', params: { voyageStopId: stop, cameraId: camera },
}).then(r => r.data)
export const getSessionPlateCrop = (stop, camera, session, signal) => http.get(
  `/admin/plate-logs/session-crop/${encodeURIComponent(session)}`, {
    headers: headers(), signal, responseType: 'blob', params: { voyageStopId: stop, cameraId: camera },
  }).then(r => r.data)

export const retryPlateImage = (blob, signal) => http.post(
  `${cameraBase()}/api/ai/plates/retry`, blob,
  { signal, headers: { 'Content-Type': 'image/jpeg' } },
).then(r => r.data)

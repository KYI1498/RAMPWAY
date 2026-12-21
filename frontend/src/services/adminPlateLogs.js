import { useAdminAuthStore } from '../stores/adminAuth'
import { http } from './http'

const headers = () => ({ Authorization: 'Bearer ' + useAdminAuthStore().adminAccessToken() })
const cameraBase = () => (import.meta.env.VITE_AI_API_BASE_URL || 'http://localhost:8001').replace(/\/+$/, '')

export const getCameraResults = (cameraId, signal) => http.get(`${cameraBase()}/api/cameras/${encodeURIComponent(cameraId)}/results`, { signal }).then(r => r.data)
export const cameraStreamUrl = cameraId => `${cameraBase()}/api/cameras/${encodeURIComponent(cameraId)}/stream`
export const cameraAction = (id, action) => http.post(`${cameraBase()}/api/cameras/${encodeURIComponent(id)}/${action}`).then(r => r.data)
export const importPlateResult = body => http.post('/admin/plate-logs/ai-import', body, { headers: headers() }).then(r => r.data)
export const getPlateLogs = (stop, signal) => http.get('/admin/plate-logs', { headers: headers(), signal, params: { voyageStopId: stop } }).then(r => r.data)
export const getPlateCrop = id => http.get(`/admin/plate-logs/${id}/crop`, { headers: headers(), responseType: 'blob' }).then(r => r.data)

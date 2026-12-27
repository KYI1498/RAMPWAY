// 1. 서버 요청 및 응답 · passengerOperations
import { http } from './http'
import { useAdminAuthStore } from '../stores/adminAuth'

const headers = () => ({ Authorization: 'Bearer ' + useAdminAuthStore().adminAccessToken() })
export const listVoyagePassengers = (voyage, stop, page = 0, size = 10) => http.get('/admin/voyages/' + voyage + '/passengers', {
  headers: headers(), params: { voyageStopId: stop, page, size },
}).then(r => r.data)
export const changePassenger = (id, stop, action) => http.patch('/passengers/' + id + '/' + action,
  { voyageStopId: stop }, { headers: headers() }).then(r => r.data)
export const runOperationBatch = (type, action, stop, ids, requestId) =>
  http.post('/admin/' + type + '-batches/' + action, { voyageStopId: stop, ids, requestId },
    { headers: headers(), timeout: 180000 }).then(r => r.data)

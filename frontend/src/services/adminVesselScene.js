import { http } from './http'

const tokenKey = 'rampway-admin-access-token'

export function getVesselAdminToken() {
  return sessionStorage.getItem(tokenKey)
}

export function clearVesselAdminToken() {
  sessionStorage.removeItem(tokenKey)
}

export async function loginVesselAdmin(loginId, password) {
  const { data } = await http.post('/admin/auth/login', { loginId, password })
  sessionStorage.setItem(tokenKey, data.accessToken)
}

async function get(path, signal) {
  const { data } = await http.get(path, {
    signal,
    headers: { Authorization: 'Bearer ' + getVesselAdminToken() },
  })
  return data
}

export const getVesselAdminSummary = signal => get('/admin/dashboard/summary', signal)
export const getVesselPlacementScene = (stopId, signal) => get('/voyage-stops/' + stopId + '/placement-scene', signal)

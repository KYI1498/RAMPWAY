import { http } from './http'
import { useAdminAuthStore } from '../stores/adminAuth'

const tokenKey = 'rampway-admin-access-token'

export function getVesselAdminToken() {
  return sessionStorage.getItem(tokenKey)
}

export function clearVesselAdminToken() {
  useAdminAuthStore().clearSession()
}

export async function loginVesselAdmin(loginId, password) {
  const { data } = await http.post('/admin/auth/login', { loginId, password })
  await useAdminAuthStore().acceptSession(data, loginId)
}

async function get(path, signal) {
  const { data } = await http.get(path, {
    signal,
    headers: { Authorization: 'Bearer ' + getVesselAdminToken() },
  })
  return data
}

export const getVesselAdminSummary = signal => get('/admin/dashboard/summary', signal)
export const getVesselPlacementScene = (stopId, signal, planId = null) => get(
  '/voyage-stops/' + stopId + '/placement-scene' + (planId ? '?planId=' + encodeURIComponent(planId) : ''),
  signal,
)
export const getPlacementPlan = (planId, signal) => get('/placement-plans/' + planId, signal)

async function mutate(path, method, body) {
  const { data } = await http.request({
    url: path,
    method,
    data: body,
    headers: { Authorization: 'Bearer ' + getVesselAdminToken() },
  })
  return data
}

// 배치 초안은 서버 revision을 기준으로 저장해 검증 결과가 낡은 좌표에 적용되지 않게 한다.
export const createPlacementPlan = body => mutate('/placement-plans', 'POST', body)
export const updatePlacementPlan = (planId, body) => mutate('/placement-plans/' + planId + '/placements', 'PATCH', body)
export const validatePlacementPlan = (planId, revision) => mutate('/placement-plans/' + planId + '/validate', 'POST', { revision })
export const approvePlacementPlan = (planId, revision) => mutate('/placement-plans/' + planId + '/approve', 'POST', { revision })

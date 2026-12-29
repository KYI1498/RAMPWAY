// 1. 선박 장면과 배치 관리 API 연결
import { http } from './http'
import { useAdminAuthStore } from '../stores/adminAuth'
import { placementJobPaths } from './placementJobPaths.js'

function headers() {
  const token = useAdminAuthStore().adminAccessToken()
  if (!token) throw new Error('관리자 세션이 만료되었습니다.')
  return { Authorization: `Bearer ${token}` }
}
async function get(path, signal) {
  return (await http.get(path, { signal, headers: headers() })).data
}
async function mutate(path, method, data) {
  return (await http.request({ url: path, method, data, headers: headers() })).data
}
export const shareFieldOperationContext = stop => mutate(`/admin/field-operation-context/${stop}`, 'POST')
// 서버에서 관리자의 담당 항차 범위를 확인한다.
export const getVesselAdminSummary = (date, page, signal) =>
  get('/admin/dashboard/summary?' + new URLSearchParams({ date, page, size: 100 }), signal)
export const getVesselSchedule = (date, port, page, signal) => {
  const params = new URLSearchParams({ date, page, size: 20 })
  if (port) params.set('portId', port)
  return get('/admin/dashboard/vessel-schedule?' + params, signal)
}
export const getVesselVoyageDetail = (id, signal) => get(`/admin/dashboard/assigned-voyages/${id}`, signal)
export const getVesselPlacementPlans = (id, signal) => get(`/voyage-stops/${id}/placement-plans?page=0&size=100`, signal)
export const getVesselPlacementScene = (id, signal, planId = null) => get(
  `/voyage-stops/${id}/placement-scene` + (planId == null ? '' : `?planId=${encodeURIComponent(planId)}`), signal)
export const getVesselVehicleProgress = (voyageId, stopId, page, signal) => get(
  `/admin/voyages/${voyageId}/reservations?` + new URLSearchParams({ voyageStopId: stopId, page, size: 100 }), signal)
export const getVesselPlacementPlanDetail = (id, signal) => get(`/placement-plans/${id}`, signal)
export const getPlacementPlan = getVesselPlacementPlanDetail
export const getVesselPlacementInput = (id, signal) => get(`/voyage-stops/${id}/placement-input`, signal)
export const getVesselWhitelistSpace = (id, signal) => get(`/voyage-stops/${id}/whitelist-space`, signal)
export const getVehicleOperationEvents = (id, page = 0, signal) =>
  get(`/reservation-vehicles/${id}/events?page=${page}&size=20`, signal)
export const markVehicleNoShow = (id, voyageStopId, key) => http.patch(
  `/reservation-vehicles/${id}/no-show`, { voyageStopId },
  { headers: { ...headers(), 'Idempotency-Key': key } })
export const getVesselPlacementJobStatus = (id, signal) => get(placementJobPaths.status(id), signal)
export const getVesselPlacementGenerationProgress = (id, signal) => get(`/placement-jobs/${id}/progress`, signal)
export const getActiveVesselPlacementGeneration = (stop, signal) => get(`/voyage-stops/${stop}/placement-generation`, signal)
export const getVesselPlacementJobResult = (id, signal) => get(placementJobPaths.result(id), signal)
export async function createVesselPlacementJob(id, signal, mode = 'FINAL') {
  return (await http.post(`/voyage-stops/${id}/placement-generation`, null, {
    signal, timeout: 30000, params: { mode }, headers: headers(),
  })).data
}
export async function diagnoseVesselPlacement(id, mode = 'FINAL') {
  return (await http.post(`/voyage-stops/${id}/placement-diagnostics`, null, {
    timeout: 300000, params: { mode }, headers: headers(),
  })).data
}
export const createPlacementPlan = body => mutate('/placement-plans', 'POST', body)
export const updatePlacementPlan = (id, body) => mutate(`/placement-plans/${id}/placements`, 'PATCH', body)
export const createPlacementRevision = (id, body) => mutate(`/placement-plans/${id}/validated-revisions`, 'POST', body)
export const validatePlacementPlan = (id, revision) => mutate(`/placement-plans/${id}/validate`, 'POST', { revision })
export const approvePlacementPlan = (id, revision) => mutate(`/placement-plans/${id}/approve`, 'POST', { revision })

export const operateVesselRamp = (stop, action) => mutate(`/admin/voyage-stops/${stop}/ramp/${action}`, 'POST')
export const getVoyageOperations = (id, signal) => get('/admin/voyages/' + id + '/operations', signal)
export const getDemoResetAvailability = (id, signal) => get('/admin/voyages/' + id + '/demo-reset', signal)
export const resetDemoVoyage = id => mutate('/admin/voyages/' + id + '/demo-reset', 'POST', { confirmation: 'RESET_DEMO' })
export const transitionVoyage = (id, voyageStopId, action) =>
  mutate('/admin/voyages/' + id + '/operations', 'PATCH', { voyageStopId, action })

export async function completeVehicleOperation(id, voyageStopId, action, key) {
  if (!['load', 'unload'].includes(action)) throw new Error('Unknown vehicle operation')
  return (await http.patch('/reservation-vehicles/' + id + '/' + action, { voyageStopId }, {
    headers: { ...headers(), 'Idempotency-Key': key },
  })).data
}

export const getPlacementAreaSummary = (stop, signal) => get('/placement-plans/area-summary?voyageStopId=' + encodeURIComponent(stop), signal)

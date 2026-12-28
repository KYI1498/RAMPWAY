// 1. 서버 요청 및 응답 · adminDashboard
import { http } from './http'
import { useAdminAuthStore } from '../stores/adminAuth'

function read(path, params, signal) {
  const token = useAdminAuthStore().adminAccessToken()
  return http.get(path, { params, signal, headers: { Authorization: `Bearer ${token}` } }).then(r => r.data)
}

export const getAdminDashboard = (page, signal, date) => read('/admin/dashboard/summary', { page, size: 20, date }, signal)
export const getDashboardVoyages = (date, page, signal) => read('/admin/dashboard/voyages', { date, page, size: 10 }, signal)
export const getDashboardOccupancy = (voyage, category, page, size, signal) => read(`/admin/voyages/${voyage}/occupancy`, { category, page, size }, signal)

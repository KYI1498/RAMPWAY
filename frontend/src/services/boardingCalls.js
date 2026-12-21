import { useAdminAuthStore } from '../stores/adminAuth'
import { http } from './http'

const request = (stop, suffix = '', method = 'get') => http.request({
  method,
  url: '/admin/voyage-stops/' + encodeURIComponent(stop) + '/boarding-calls' + suffix,
  headers: { Authorization: 'Bearer ' + useAdminAuthStore().adminAccessToken() },
}).then(response => response.data)

export const listBoardingCalls = stop => request(stop)
export const listBoardingStops = () => http.get('/admin/boarding-stops', {
  headers: { Authorization: 'Bearer ' + useAdminAuthStore().adminAccessToken() },
}).then(response => response.data)
export const startBoardingCalls = stop => request(stop, '', 'post')
export const recallBoarding = (stop, id) => request(stop, '/' + id + '/recall', 'post')
export const skipBoarding = (stop, id) => request(stop, '/' + id + '/skip', 'post')
export const listBoardingNotifications = () => http.get('/admin/boarding-notifications', {
  headers: { Authorization: 'Bearer ' + useAdminAuthStore().adminAccessToken() },
}).then(response => response.data)

export const confirmBoarding = (stop, id) => request(stop, '/' + id + '/board', 'post')
export const confirmNoShow = (stop, id) => request(stop, '/' + id + '/no-show', 'post')

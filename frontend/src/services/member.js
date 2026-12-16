import { http } from './http'

const memberPath = '/members/me'

async function read(url, token, params, signal) {
  const { data } = await http.get(url, { params, signal, headers: { Authorization: `Bearer ${token}` } })
  return data
}

async function write(method, url, token, data) {
  const response = await http.request({ method, url, data, headers: { Authorization: `Bearer ${token}` } })
  return response.data
}

export const getMyProfile = (token, signal) => read(memberPath, token, undefined, signal)
const residentVerificationPath = memberPath + '/resident-verification'
export const getMyResidentVerification = (token, signal) => read(residentVerificationPath, token, undefined, signal)
export const applyForResidentVerification = (token, portId) => write('post', residentVerificationPath, token, { portId })
export const updateMyProfile = (token, data) => write('patch', memberPath, token, data)
// 인증번호 요청과 확인을 프로필 저장과 분리한다.
export const requestMyEmailChange = (token, data) => write('post', memberPath + '/email-change', token, data)
export const confirmMyEmailChange = (token, data) => write('post', memberPath + '/email-change/confirm', token, data)
export const withdrawMyAccount = token => write('delete', memberPath, token)
export const changeMyPassword = (token, data) => write('patch', memberPath + '/password', token, data)
export const listMyConsents = (token, page, signal) => read(memberPath + '/consents', token, { page, size: 10 }, signal)
export const listMyVehicles = (token, page, signal) => read(memberPath + '/vehicles', token, { page, size: 10 }, signal)
export const listMyRefunds = (token, params, signal) => read(memberPath + '/refunds', token, params, signal)
export const createMyVehicle = (token, data) => write('post', memberPath + '/vehicles', token, data)
export const updateMyVehicle = (token, id, data) => write('patch', memberPath + '/vehicles/' + encodeURIComponent(id), token, data)
export const deleteMyVehicle = (token, id) => write('delete', memberPath + '/vehicles/' + encodeURIComponent(id), token)
export const createInquiry = (token, data) => write('post', memberPath + '/inquiries', token, data)
export const listMyInquiries = (token, params, signal) => read(memberPath + '/inquiries', token, { size: 10, ...params }, signal)
export const getMyInquiry = (token, id, signal) => read(memberPath + '/inquiries/' + encodeURIComponent(id), token, undefined, signal)
export const listMyNotifications = (token, params, signal) => read(memberPath + '/notifications', token, { size: 10, ...params }, signal)
export const getUnreadNotificationCount = (token, signal) => read(memberPath + '/notifications/unread-count', token, undefined, signal)
export const markNotificationRead = (token, id) => write('patch', memberPath + '/notifications/' + encodeURIComponent(id) + '/read', token)
export const markAllNotificationsRead = token => write('patch', memberPath + '/notifications/read-all', token)

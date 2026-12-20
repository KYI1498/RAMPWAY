import { ref } from 'vue'
import { defineStore } from 'pinia'
import { http } from '../services/http'

export const ADMIN_ROUTES = Object.freeze({
  ADMIN: 'site-admin',
  FIELD_MANAGER: 'field-admin',
  VESSEL_MANAGER: 'vessel-admin',
  SUPER_ADMIN: 'super-admin',
})

const tokenKey = 'rampway-admin-access-token'
const expiryKey = 'rampway-admin-access-expires-at'

export const useAdminAuthStore = defineStore('adminAuth', () => {
  const loginId = ref(null)
  const memberId = ref(null)
  const role = ref(null)
  const scope = ref(null)
  const accessToken = ref(null)
  let expiresAt = 0

  function adminAccessToken() {
    return accessToken.value && Date.now() < expiresAt ? accessToken.value : null
  }

  function destination() {
    return { name: ADMIN_ROUTES[role.value] ?? 'login' }
  }

  function clearSession(persist = true) {
    loginId.value = null
    memberId.value = null
    role.value = null
    scope.value = null
    accessToken.value = null
    expiresAt = 0
    if (persist) {
      sessionStorage.removeItem(tokenKey)
      sessionStorage.removeItem(expiryKey)
    }
  }

  async function loadSession() {
    const token = adminAccessToken()
    if (!token) throw new Error('Administrator session unavailable')
    const { data } = await http.get('/admin/auth/session', {
      headers: { Authorization: `Bearer ${token}` },
    })
    if (!Object.hasOwn(ADMIN_ROUTES, data.role)) throw new Error('Invalid administrator role')
    memberId.value = data.memberId
    loginId.value = data.loginId ?? loginId.value
    role.value = data.role
    scope.value = data.scope
    return data
  }

  async function acceptSession(data, accountLoginId) {
    if (!Object.hasOwn(ADMIN_ROUTES, data.role) || !data.accessToken ||
        !Number.isFinite(data.expiresIn) || data.expiresIn <= 0) {
      throw new Error('Invalid administrator session')
    }
    loginId.value = accountLoginId
    role.value = data.role
    scope.value = data.scope
    accessToken.value = data.accessToken
    expiresAt = Date.now() + data.expiresIn * 1000
    sessionStorage.setItem(tokenKey, data.accessToken)
    sessionStorage.setItem(expiryKey, String(expiresAt))
    try {
      await loadSession()
    } catch (error) {
      clearSession()
      throw error
    }
  }

  async function restoreSession() {
    const token = sessionStorage.getItem(tokenKey)
    const expiry = Number(sessionStorage.getItem(expiryKey))
    if (!token || !Number.isFinite(expiry) || expiry <= Date.now()) {
      clearSession()
      return
    }
    accessToken.value = token
    expiresAt = expiry
    try {
      await loadSession()
    } catch (error) {
      // 연결 실패 때 저장된 세션은 남겨 다음 새로고침에서 다시 확인한다.
      clearSession([401, 403].includes(error.response?.status))
    }
  }

  function hasRole(...roles) {
    return Boolean(adminAccessToken() && roles.includes(role.value))
  }

  async function endSession() {
    const token = adminAccessToken()
    try {
      if (token) await http.post('/admin/auth/logout', null, {
        headers: { Authorization: `Bearer ${token}` },
      })
    } finally {
      clearSession()
    }
  }

  return { loginId, memberId, role, scope, adminAccessToken, destination,
    clearSession, loadSession, acceptSession, restoreSession, hasRole, endSession }
})

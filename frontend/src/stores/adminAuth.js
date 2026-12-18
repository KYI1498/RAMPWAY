import { ref } from 'vue'
import { defineStore } from 'pinia'
import { http } from '../services/http'

export const ADMIN_ROUTES = Object.freeze({
  ADMIN: 'site-admin',
  FIELD_MANAGER: 'field-admin',
  VESSEL_MANAGER: 'vessel-admin',
  SUPER_ADMIN: 'super-admin',
})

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

  function clearSession() {
    loginId.value = null
    memberId.value = null
    role.value = null
    scope.value = null
    accessToken.value = null
    expiresAt = 0
  }

  async function loadSession() {
    const token = adminAccessToken()
    if (!token) throw new Error('Administrator session unavailable')
    const { data } = await http.get('/admin/auth/session', {
      headers: { Authorization: `Bearer ${token}` },
    })
    if (!Object.hasOwn(ADMIN_ROUTES, data.role)) throw new Error('Invalid administrator role')
    memberId.value = data.memberId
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
    try {
      await loadSession()
    } catch (error) {
      clearSession()
      throw error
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
    clearSession, loadSession, acceptSession, hasRole, endSession }
})

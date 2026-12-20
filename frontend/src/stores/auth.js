import { ref } from 'vue'
import { defineStore } from 'pinia'
import { http } from '../services/http'
import { clearCheckout } from '../services/bookingPayment'
import { ADMIN_ROUTES, useAdminAuthStore } from './adminAuth'

const demoSessionKey = 'rampway-demo-login'
const refreshSessionKey = 'rampway-member-refresh-token'

export const useAuthStore = defineStore('auth', () => {
  const loginId = ref(null)
  const accessToken = ref(null)
  const accessExpiresAt = ref(null)
  let refreshToken = null
  let refreshRequest = null
  let logoutRequest = null

  async function signIn(credentials) {
    const { data } = await http.post('/auth/login', credentials)
    const admin = useAdminAuthStore()
    if (Object.hasOwn(ADMIN_ROUTES, data.role)) {
      await endSession()
      await admin.acceptSession(data, credentials.loginId)
      return admin.destination()
    }
    if (data.member?.role !== 'USER') throw new Error('Invalid member role')
    if (admin.adminAccessToken()) await admin.endSession()
    else admin.clearSession()
    acceptSession(data)
    return { name: 'member-home' }
  }

  function acceptSession(data) {
    clearCheckout()
    applyTokens(data)
  }

  function applyTokens(data) {
    accessToken.value = data.accessToken
    accessExpiresAt.value = data.expiresAt
    refreshToken = data.refreshToken
    // 새로고침 후 한 번만 갱신할 수 있도록 탭 세션에 리프레시 토큰을 보관한다.
    if (refreshToken) sessionStorage.setItem(refreshSessionKey, refreshToken)
    loginId.value = data.member.loginId
  }

  function memberAccessToken() {
    return accessToken.value && Date.parse(accessExpiresAt.value) > Date.now() ? accessToken.value : null
  }

  function refreshMemberSession() {
    const token = refreshToken
    if (!token || logoutRequest) return Promise.resolve(null)
    if (refreshRequest?.token === token) return refreshRequest.promise
    const promise = http.post('/auth/refresh', { refreshToken: token }).then(({ data }) => {
      if (refreshToken !== token) return null
      applyTokens(data)
      return memberAccessToken()
    }).finally(() => {
      if (refreshRequest?.token === token) refreshRequest = null
    })
    refreshRequest = { token, promise }
    return promise
  }

  async function ensureMemberAccessToken() {
    const token = memberAccessToken() ?? await refreshMemberSession()
    if (!token) throw new Error('Member session unavailable')
    return token
  }

  async function restoreSession() {
    refreshToken = sessionStorage.getItem(refreshSessionKey)
    if (!refreshToken) return
    try {
      await refreshMemberSession()
    } catch (error) {
      refreshToken = null
      if ([401, 403].includes(error.response?.status)) sessionStorage.removeItem(refreshSessionKey)
    }
  }

  function endSession() {
    if (logoutRequest) return logoutRequest
    const pendingRefresh = refreshRequest?.promise
    const originalToken = refreshToken
    logoutRequest = Promise.resolve(pendingRefresh).catch(() => null).then(async () => {
      const token = refreshToken ?? originalToken
      clearCheckout()
      refreshToken = null
      sessionStorage.removeItem(refreshSessionKey)
      accessToken.value = null
      accessExpiresAt.value = null
      if (import.meta.env.DEV) sessionStorage.removeItem(demoSessionKey)
      loginId.value = null
      if (token) await http.post('/auth/logout', { refreshToken: token }).catch(() => {})
    }).finally(() => { logoutRequest = null })
    return logoutRequest
  }

  return { loginId, signIn, acceptSession, memberAccessToken, refreshMemberSession, ensureMemberAccessToken, restoreSession, endSession }
})

// 1. 회원 인증 상태 또는 인증 API 관리
import { ref } from 'vue'
import { defineStore } from 'pinia'
import { http } from '../services/http'
import { clearCheckout } from '../services/bookingPayment'
import { ADMIN_ROUTES, useAdminAuthStore } from './adminAuth'

const refreshSessionKey = 'rampway-member-refresh-token'

export const useAuthStore = defineStore('auth', () => {
  const loginId = ref(null)
  const memberName = ref(null)
  const accessToken = ref(null)
  const accessExpiresAt = ref(null)
  let refreshToken = null
  let refreshRequest = null
  let logoutRequest = null

  // 1. 로그인 응답의 역할에 따라 관리자 세션과 회원 세션을 분리한다.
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
    memberName.value = data.member.name ?? null
  }

  function memberAccessToken() {
    return accessToken.value && Date.parse(accessExpiresAt.value) > Date.now() ? accessToken.value : null
  }

  // 2. 동시에 발생한 갱신 요청은 같은 Promise를 공유한다.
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

  // 3. 새로고침 시 탭에 남은 토큰으로 회원 세션을 복원한다.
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

  // 4. 진행 중인 갱신을 기다린 뒤 로컬 인증과 결제 정보를 정리한다.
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
      loginId.value = null
      memberName.value = null
      if (token) await http.post('/auth/logout', { refreshToken: token }).catch(() => {})
    }).finally(() => { logoutRequest = null })
    return logoutRequest
  }

  return { loginId, memberName, signIn, acceptSession, memberAccessToken, refreshMemberSession, ensureMemberAccessToken, restoreSession, endSession }
})

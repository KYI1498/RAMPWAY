import { ref } from 'vue'
import { defineStore } from 'pinia'
import { http } from '../services/http'
import { clearCheckout } from '../services/bookingPayment'

const demoSessionKey = 'rampway-demo-login'

export const useAuthStore = defineStore('auth', () => {
  const loginId = ref(null)
  const accessToken = ref(null)
  const accessExpiresAt = ref(null)
  let refreshToken = null
  let refreshRequest = null
  let logoutRequest = null

  // 사용자 토큰은 이 탭의 메모리에 보관한다.
  async function signIn(credentials) {
    const { data } = await http.post('/auth/login', credentials)
    acceptSession(data)
  }

  // 일반 로그인과 소셜 로그인에 같은 회원 세션을 적용한다.
  function acceptSession(data) {
    clearCheckout()
    applyTokens(data)
  }

  function applyTokens(data) {
    accessToken.value = data.accessToken
    accessExpiresAt.value = data.expiresAt
    refreshToken = data.refreshToken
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

  function endSession() {
    if (logoutRequest) return logoutRequest
    // 이미 시작된 갱신이 회전시킨 최신 토큰으로 로그아웃한다.
    const pendingRefresh = refreshRequest?.promise
    const originalToken = refreshToken
    logoutRequest = Promise.resolve(pendingRefresh).catch(() => null).then(async () => {
      const token = refreshToken ?? originalToken
      clearCheckout()
      refreshToken = null
      accessToken.value = null
      accessExpiresAt.value = null
      if (import.meta.env.DEV) sessionStorage.removeItem(demoSessionKey)
      loginId.value = null
      if (token) await http.post('/auth/logout', { refreshToken: token }).catch(() => {})
    }).finally(() => { logoutRequest = null })
    return logoutRequest
  }

  return { loginId, signIn, acceptSession, memberAccessToken, refreshMemberSession, ensureMemberAccessToken, endSession }
})

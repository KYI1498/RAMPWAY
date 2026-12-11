import { ref } from 'vue'
import { defineStore } from 'pinia'

const demoSessionKey = 'rampway-demo-login'

export const useAuthStore = defineStore('auth', () => {
  const loginId = ref(import.meta.env.DEV ? sessionStorage.getItem(demoSessionKey) : null)

  function startDemoSession(member) {
    if (!import.meta.env.DEV) return

    sessionStorage.setItem(demoSessionKey, member.loginId)
    loginId.value = member.loginId
  }

  function endSession() {
    sessionStorage.removeItem(demoSessionKey)
    loginId.value = null
  }

  return { loginId, startDemoSession, endSession }
})

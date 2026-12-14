import { ref } from 'vue'
import { defineStore } from 'pinia'

const demoSessionKey = 'rampway-demo-login'

export const useAuthStore = defineStore('auth', () => {
  const loginId = ref(null)

  function endSession() {
    if (import.meta.env.DEV) sessionStorage.removeItem(demoSessionKey)
    loginId.value = null
  }

  return { loginId, endSession }
})

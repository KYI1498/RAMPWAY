// 1. 공유 상태 · ui
import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

export const useUiStore = defineStore('ui', () => {
  const theme = ref(localStorage.getItem('rampway-theme') || 'light')
  const isDark = computed(() => theme.value === 'dark')
  function toggleTheme() {
    theme.value = isDark.value ? 'light' : 'dark'
    localStorage.setItem('rampway-theme', theme.value)
  }
  return { theme, isDark, toggleTheme }
})

// 1. 재사용 상태 로직 · useDropdown
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'

export function useDropdown(container) {
  const route = useRoute()
  const activeMenuId = ref(null)

  function close() {
    activeMenuId.value = null
  }

  function toggle(id) {
    activeMenuId.value = activeMenuId.value === id ? null : id
  }

  function onOutsidePointer(event) {
    if (!container.value?.contains(event.target)) {
      close()
    }
  }

  watch(() => route.fullPath, close)
  onMounted(() => document.addEventListener('pointerdown', onOutsidePointer))
  onUnmounted(() => document.removeEventListener('pointerdown', onOutsidePointer))

  return { activeMenuId, close, toggle }
}

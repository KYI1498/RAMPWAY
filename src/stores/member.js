import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { getMemberDemo } from '../services/member'

export const useMemberStore = defineStore('member', () => {
  const notifications = ref([])
  const bookings = ref([])
  const refunds = ref([])
  const vehicles = ref([])
  let loading

  function load() {
    // 헤더와 마이페이지가 동시에 진입해도 같은 초기화 요청을 공유한다.
    loading ??= Promise.resolve(getMemberDemo()).then((demo) => {
      if (!demo) return null

      bookings.value = structuredClone(demo.data.mockBookings)
      refunds.value = structuredClone(demo.data.mockRefunds)
      vehicles.value = structuredClone(demo.data.mockVehicles)
      notifications.value = structuredClone(demo.data.mockNotifications)
      return demo.auth
    }).catch(() => {
      // 초기화 실패를 캐시하면 화면을 다시 열어도 재시도할 수 없다.
      loading = undefined
      return null
    })
    return loading
  }
  const unread = computed(() => notifications.value.filter(item => !item.read).length)

  return { notifications, bookings, refunds, vehicles, unread, load }
})

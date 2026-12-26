// 1. 공유 상태 · member
import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { getUnreadNotificationCount } from '../services/member'

export const useMemberStore = defineStore('member', () => {
  const notifications = ref([])
  const bookings = ref([])
  const refunds = ref([])
  const vehicles = ref([])


  const serverUnread = ref(null)
  let badgeVersion = 0
  const unread = computed(() => serverUnread.value ?? notifications.value.filter(item => !item.read).length)

  function setUnread(count) {
    badgeVersion++
    serverUnread.value = count
  }

  async function loadUnread(token, signal) {
    const version = ++badgeVersion
    if (!token) {
      serverUnread.value = 0
      return
    }

    try {
      const data = await getUnreadNotificationCount(token, signal)
      if (!signal?.aborted && version === badgeVersion) serverUnread.value = data.unreadCount
    } catch {
      // 헤더 배지 조회 실패는 다른 화면의 진입을 막지 않는다.
    }
  }

  return { notifications, bookings, refunds, vehicles, unread, loadUnread, setUnread }
})

import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { adminPages } from './admin-pages'

const storageKey = 'rampway-admin-reservation-operations-preview'

function readOperations() {
  try {
    const stored = JSON.parse(localStorage.getItem(storageKey))
    return stored && typeof stored === 'object' && !Array.isArray(stored) ? stored : {}
  } catch {
    return {}
  }
}

export const useAdminReservations = defineStore('admin-reservation-operations-preview', () => {
  const operations = ref(readOperations())
  const rows = computed(() => adminPages.reservations.rows.map(row => {
    const operation = operations.value[row.id]
    let current = row
    if (operation?.cancelled && row.status === '취소 요청') {
      current = {
        ...row,
        status: '취소 완료',
        refund: row.payment === '결제 완료' ? '처리 대기' : row.refund,
      }
    }
    return operation?.refunded && current.refund === '처리 대기'
      ? { ...current, payment: '환불 완료', refund: '환불 완료' }
      : current
  }))
  const pendingCancellations = computed(() => rows.value.filter(row => row.status === '취소 요청').length)
  const pendingRefunds = computed(() => rows.value.filter(row => row.refund === '처리 대기').length)

  function update(id, operation) {
    const next = { ...operations.value, [id]: { ...operations.value[id], [operation]: true } }
    localStorage.setItem(storageKey, JSON.stringify(next))
    operations.value = next
  }

  function approveCancellation(id) {
    if (!rows.value.some(row => row.id === id && row.status === '취소 요청')) return
    update(id, 'cancelled')
  }

  function completeRefund(id) {
    if (!rows.value.some(row => row.id === id && row.refund === '처리 대기')) return
    update(id, 'refunded')
  }

  return { rows, pendingCancellations, pendingRefunds, approveCancellation, completeRefund }
})

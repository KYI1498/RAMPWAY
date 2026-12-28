// 1. 화면 · adminReservations
import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { adminRequest, adminError, dateLabel } from '../../services/adminData'

const labels = { PENDING: '대기', CONFIRMED: '예약 확정', CANCELLED: '취소 완료',
  PARTIALLY_CANCELLED: '부분 취소', COMPLETED: '이용 완료', EXPIRED: '만료' }
const refundLabels = { REQUESTED: '처리 대기', PROCESSING: '처리 중', COMPLETED: '환불 완료',
  FAILED: '처리 실패', REJECTED: '반려' }
const pageSize = 10

function reservationRow(row) {
  return { ...row, id: String(row.id), name: row.bookerName,
    kind: row.bookerType === 'MEMBER' ? '회원' : '비회원', route: '—',
    date: dateLabel(row.createdAt), status: labels[row.status] ?? row.status,
    payment: '—', refund: '해당 없음', amount: '—', passengers: '—' }
}

function refundRow(row) {
  return { ...row, id: String(row.id), refundId: row.id, name: '결제 ' + row.paymentId,
    date: dateLabel(row.requestedAt), status: refundLabels[row.refundStatus] ?? row.refundStatus,
    refund: refundLabels[row.refundStatus] ?? row.refundStatus, payment: '—', route: '—',
    amount: Number(row.cancellationAmount).toLocaleString('ko-KR') + '원',
    fee: Number(row.cancellationFee).toLocaleString('ko-KR') + '원',
    refundAmount: Number(row.refundAmount).toLocaleString('ko-KR') + '원' }
}

export const useAdminReservations = defineStore('admin-reservations', () => {
  const rows = ref([])
  const refunds = ref([])
  const error = ref('')
  const refundError = ref('')
  const reservationPage = ref(0)
  const reservationPages = ref(0)
  const reservationTotal = ref(0)
  const refundPage = ref(0)
  const refundPages = ref(0)
  const refundTotal = ref(0)
  const requestedRefundCount = ref(0)
  let latestReservationRequest = 0
  let latestRefundRequest = 0

  async function loadReservations(page = 0, filters = {}, fieldAdmin = false) {
    const request = ++latestReservationRequest
    try {
      const result = await adminRequest('get', fieldAdmin ? '/field-reservations' : '/reservations', {
        params: { page, size: pageSize, ...filters },
      })
      if (request !== latestReservationRequest) return result
      rows.value = (result.content ?? []).map(reservationRow)
      reservationPage.value = result.page ?? page
      reservationPages.value = result.totalPages ?? 0
      reservationTotal.value = result.totalElements ?? 0
      error.value = ''
      return result
    } catch (failure) {
      if (request !== latestReservationRequest) throw failure
      rows.value = []
      reservationTotal.value = 0
      reservationPages.value = 0
      error.value = adminError(failure)
      throw failure
    }
  }

  async function loadRefunds(page = 0, filters = {}) {
    const request = ++latestRefundRequest
    try {
      const result = await adminRequest('get', '/refunds', {
        params: { page, size: pageSize, ...filters },
      })
      if (request !== latestRefundRequest) return result
      refunds.value = (result.content ?? []).map(refundRow)
      refundPage.value = result.page ?? page
      refundPages.value = result.totalPages ?? 0
      refundTotal.value = result.totalElements ?? 0
      refundError.value = ''
      return result
    } catch (failure) {
      if (request !== latestRefundRequest) throw failure
      refunds.value = []
      refundTotal.value = 0
      refundPages.value = 0
      refundError.value = adminError(failure)
      throw failure
    }
  }

  async function refreshRequestedRefundCount() {
    try {
      const result = await adminRequest('get', '/refunds', {
        params: { status: 'REQUESTED', page: 0, size: 1 },
      })
      requestedRefundCount.value = result.totalElements ?? 0
    } catch {
      requestedRefundCount.value = 0
    }
  }

  async function load() {
    await Promise.allSettled([loadReservations(0), loadRefunds(0), refreshRequestedRefundCount()])
  }

  const pendingCancellations = computed(() => 0)
  const pendingRefunds = computed(() => requestedRefundCount.value)

  async function completeRefund(id) {
    await adminRequest('post', '/refunds/' + id + '/execute')
    await Promise.allSettled([loadRefunds(refundPage.value), refreshRequestedRefundCount()])
  }

  return {
    rows, refunds, error, refundError,
    reservationPage, reservationPages, reservationTotal,
    refundPage, refundPages, refundTotal,
    loadReservations, loadRefunds, load, pendingCancellations, pendingRefunds, completeRefund,
  }
})

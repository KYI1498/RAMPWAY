import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { adminList, adminRequest, adminError, dateLabel } from '../../services/adminData'

const labels = { CONFIRMED: '예약 확정', PENDING: '대기', CANCELLED: '취소 완료',
  PARTIALLY_CANCELLED: '부분 취소', COMPLETED: '이용 완료', EXPIRED: '만료' }
const refundLabels = { REQUESTED: '처리 대기', PROCESSING: '처리 중', COMPLETED: '환불 완료',
  FAILED: '처리 실패', REJECTED: '반려' }

export const useAdminReservations = defineStore('admin-reservations', () => {
  const rows = ref([])
  const refunds = ref([])
  const error = ref('')
  const refundError = ref('')
  async function load() {
    try {
      rows.value = (await adminList('/reservations')).map(r => ({
        ...r, id: String(r.id), name: r.bookerName, kind: r.bookerType === 'MEMBER' ? '회원' : '비회원',
        route: '—', date: dateLabel(r.createdAt), status: labels[r.status] ?? r.status,
        payment: '—', refund: '해당 없음', amount: '—', passengers: '—',
      }))
      error.value = ''
    } catch (e) { rows.value = []; error.value = adminError(e) }
    try {
      refunds.value = (await adminList('/refunds')).map(r => ({
        ...r, id: String(r.id), refundId: r.id, name: '결제 ' + r.paymentId,
        date: dateLabel(r.requestedAt), status: refundLabels[r.refundStatus] ?? r.refundStatus,
        refund: refundLabels[r.refundStatus] ?? r.refundStatus, payment: '—', route: '—',
        amount: Number(r.cancellationAmount).toLocaleString('ko-KR') + '원',
        fee: Number(r.cancellationFee).toLocaleString('ko-KR') + '원',
        refundAmount: Number(r.refundAmount).toLocaleString('ko-KR') + '원',
      }))
      refundError.value = ''
    } catch (e) { refunds.value = []; refundError.value = adminError(e) }
  }
  const pendingCancellations = computed(() => 0)
  const pendingRefunds = computed(() => refunds.value.filter(r => r.refund === '처리 대기').length)
  async function completeRefund(id) {
    await adminRequest('post', '/refunds/' + id + '/execute')
    await load()
  }
  return { rows, refunds, error, refundError, load, pendingCancellations, pendingRefunds, completeRefund }
})

// 1. 화면 · adminInquiries
import { ref } from 'vue'
import { defineStore } from 'pinia'
import { adminRequest, adminError, dateLabel } from '../../services/adminData'

const pageSize = 10

function normalize(row) {
  return { ...row, id: String(row.id), date: dateLabel(row.createdAt),
    body: row.content ?? '', answer: row.answer?.content ?? '',
    status: row.status === 'ANSWERED' ? '답변 완료' : '답변 대기' }
}

export const useAdminInquiries = defineStore('admin-inquiries', () => {
  const rows = ref([])
  const error = ref('')
  const page = ref(0)
  const totalPages = ref(0)
  const total = ref(0)
  let latestRequest = 0
  async function load(requestedPage = 0, filters = {}) {
    const request = ++latestRequest
    try {
      const result = await adminRequest('get', '/inquiries', {
        params: { page: requestedPage, size: pageSize, ...filters },
      })
      if (request !== latestRequest) return result
      rows.value = (result.content ?? []).map(normalize)
      page.value = result.page ?? requestedPage
      totalPages.value = result.totalPages ?? 0
      total.value = result.totalElements ?? 0
      error.value = ''
      return result
    } catch (e) {
      if (request !== latestRequest) throw e
      rows.value = []
      total.value = 0
      totalPages.value = 0
      error.value = adminError(e)
      throw e
    }
  }
  async function saveAnswer(id, content, editing = false) {
    // 최초 등록과 기존 답변 수정은 서버에서 서로 다른 메서드로 처리한다.
    await adminRequest(editing ? 'patch' : 'post', '/inquiries/' + id + '/answer', { data: { content } })
    await load(page.value)
  }
  return { rows, error, page, totalPages, total, load, saveAnswer }
})

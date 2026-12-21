import { ref } from 'vue'
import { defineStore } from 'pinia'
import { adminList, adminRequest, adminError, dateLabel } from '../../services/adminData'

function normalize(row) {
  return { ...row, id: String(row.id), date: dateLabel(row.createdAt),
    body: row.content ?? '', answer: row.answer?.content ?? '',
    status: row.status === 'ANSWERED' ? '답변 완료' : '답변 대기' }
}

export const useAdminInquiries = defineStore('admin-inquiries', () => {
  const rows = ref([])
  const error = ref('')
  async function load() {
    try {
      rows.value = (await adminList('/inquiries')).map(normalize)
      error.value = ''
    } catch (e) { rows.value = []; error.value = adminError(e) }
  }
  async function saveAnswer(id, content) {
    await adminRequest('post', '/inquiries/' + id + '/answer', { data: { content } })
    await load()
  }
  return { rows, error, load, saveAnswer }
})

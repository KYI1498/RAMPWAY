import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { adminPages } from './admin-pages'

const storageKey = 'rampway-admin-inquiry-answers-preview'

function readAnswers() {
  try {
    const saved = JSON.parse(localStorage.getItem(storageKey))
    return Object.fromEntries(adminPages.inquiries.rows.flatMap(({ id }) =>
      typeof saved?.[id] === 'string' && saved[id].trim() ? [[id, saved[id]]] : [],
    ))
  } catch {
    return {}
  }
}

export const useAdminInquiries = defineStore('admin-inquiries-preview', () => {
  const answers = ref(readAnswers())
  const rows = computed(() => adminPages.inquiries.rows.map(row => answers.value[row.id]
    ? { ...row, answer: answers.value[row.id], status: '답변 완료' }
    : row))

  function saveAnswer(id, text) {
    const next = { ...answers.value, [id]: text }
    localStorage.setItem(storageKey, JSON.stringify(next))
    answers.value = next
  }

  return { rows, saveAnswer }
})

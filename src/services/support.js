import { http } from './http'

export async function getFaqs(params, { demo, signal }) {
  if (import.meta.env.DEV && demo) {
    const { listMockFaqs } = await import('../mocks/support')
    signal.throwIfAborted()
    return listMockFaqs(params)
  }

  const { data } = await http.get('/faqs', { params, signal })
  if (!Array.isArray(data?.content) || !Number.isInteger(data.totalPages)) {
    throw new Error('Unexpected FAQ list response')
  }
  return data
}

export async function getFaqAnswer(id, signal) {
  const { data } = await http.get(`/faqs/${encodeURIComponent(id)}`, { signal })
  if (typeof data?.answer !== 'string') throw new Error('Unexpected FAQ detail response')
  return data.answer
}

export async function getDemoInquiries(loginId) {
  if (!import.meta.env.DEV || !loginId) return []

  const { listMockInquiries } = await import('../mocks/support')
  return listMockInquiries(loginId)
}

export async function submitDemoInquiry(loginId, fields) {
  if (!import.meta.env.DEV || !loginId) return null

  const { createMockInquiry } = await import('../mocks/support')
  return createMockInquiry(loginId, fields)
}

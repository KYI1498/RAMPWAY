import { http } from './http'

export async function getNotices(params, { demo, signal }) {
  if (import.meta.env.DEV && demo) {
    const { listMockNotices } = await import('../mocks/notices')
    signal.throwIfAborted()
    return listMockNotices(params)
  }

  const { data } = await http.get('/notices', { params, signal })
  if (!Array.isArray(data?.content) || !Number.isInteger(data.totalPages)) {
    throw new Error('Unexpected notice list response')
  }
  return data
}

export async function getNotice(id, { demo, signal }) {
  if (import.meta.env.DEV && demo) {
    const { getMockNotice } = await import('../mocks/notices')
    signal.throwIfAborted()
    return getMockNotice(id)
  }

  const { data } = await http.get(`/notices/${encodeURIComponent(id)}`, { signal })
  if (typeof data?.title !== 'string' || typeof data?.content !== 'string') {
    throw new Error('Unexpected notice detail response')
  }
  return data
}

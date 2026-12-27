// 1. 서버 요청 및 응답 · notices
import { http } from './http'

export async function getNotices(params, { demo, signal }) {
  const { data } = await http.get('/notices', { params, signal })
  if (!Array.isArray(data?.content) || !Number.isInteger(data.totalPages)) {
    throw new Error('Unexpected notice list response')
  }
  return data
}

export async function getNotice(id, { demo, signal }) {
  const { data } = await http.get(`/notices/${encodeURIComponent(id)}`, { signal })
  if (typeof data?.title !== 'string' || typeof data?.content !== 'string') {
    throw new Error('Unexpected notice detail response')
  }
  return data
}

// 1. 서버 요청 및 응답 · resources
import { http } from './http'

export async function getResources(params, { demo, signal }) {
  const { data } = await http.get('/resources', { params, signal })
  if (!Array.isArray(data?.content) || !Number.isInteger(data.totalPages)) {
    throw new Error('Unexpected resources list response')
  }
  return data
}

export async function getResource(id, { demo, signal }) {
  const { data } = await http.get(`/resources/${encodeURIComponent(id)}`, { signal })
  if (typeof data?.title !== 'string' || typeof data?.content !== 'string') {
    throw new Error('Unexpected resource detail response')
  }
  return data
}

export async function downloadResourceAttachment(id, demo) {
  const { data } = await http.get(`/attachments/${encodeURIComponent(id)}/download`, {
    responseType: 'blob',
    headers: { Accept: '*/*' },
  })
  return data
}

import { http } from './http'

export async function getResources(params, { demo, signal }) {
  if (import.meta.env.DEV && demo) {
    const { listMockResources } = await import('../mocks/resources')
    signal.throwIfAborted()
    return listMockResources(params)
  }

  const { data } = await http.get('/resources', { params, signal })
  if (!Array.isArray(data?.content) || !Number.isInteger(data.totalPages)) {
    throw new Error('Unexpected resources list response')
  }
  return data
}

export async function getResource(id, { demo, signal }) {
  if (import.meta.env.DEV && demo) {
    const { getMockResource } = await import('../mocks/resources')
    signal.throwIfAborted()
    return getMockResource(id)
  }

  const { data } = await http.get(`/resources/${encodeURIComponent(id)}`, { signal })
  if (typeof data?.title !== 'string' || typeof data?.content !== 'string') {
    throw new Error('Unexpected resource detail response')
  }
  return data
}

export async function downloadResourceAttachment(id, demo) {
  if (import.meta.env.DEV && demo) {
    const { getMockAttachment } = await import('../mocks/resources')
    return getMockAttachment(id)
  }

  const { data } = await http.get(`/attachments/${encodeURIComponent(id)}/download`, {
    responseType: 'blob',
    headers: { Accept: '*/*' },
  })
  return data
}

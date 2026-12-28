// 1. 화면 · operationBatch
/** Run bounded requests and retain per-item failures even when HTTP succeeds. */
export async function executeOperationBatch(ids, send, onProgress = () => {}) {
  const results = []
  for (let i = 0; i < ids.length; i += 100) {
    const chunk = ids.slice(i, i + 100)
    const response = await send(chunk)
    const received = Array.isArray(response?.results) ? response.results : []
    const byId = new Map(received.map(row => [String(row.id), row]))
    for (const id of chunk) {
      results.push(byId.get(String(id)) ?? { id, status: 'FAILED', message: '처리 결과가 없습니다.' })
    }
    onProgress(results.slice())
    if (results.some(row => row.status !== 'DONE')) break
  }
  return results
}

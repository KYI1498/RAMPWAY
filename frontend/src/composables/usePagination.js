import { onBeforeUnmount, ref } from 'vue'

export function usePagination(fetchPage, initialSize = 10) {
  const content = ref([])
  const page = ref(0)
  const size = ref(initialSize)
  const totalElements = ref(0)
  const totalPages = ref(0)
  const first = ref(true)
  const last = ref(true)

  const isLoading = ref(false)
  const error = ref(null)
  let controller

  async function load(params = {}) {
    // 검색 조건이나 페이지가 바뀌면 이전 요청을 취소해 최신 결과만 반영한다.
    controller?.abort()
    const request = new AbortController()
    controller = request
    isLoading.value = true
    error.value = null
    try {
      const result = await fetchPage(
        { page: page.value, size: size.value, ...params },
        request.signal,
      )
      if (request.signal.aborted) return
      content.value = result.content
      page.value = result.page
      size.value = result.size
      totalElements.value = result.totalElements
      totalPages.value = result.totalPages
      first.value = result.first
      last.value = result.last
    } catch (reason) {
      if (!request.signal.aborted && reason?.name !== 'CanceledError' && reason?.name !== 'AbortError') {
        error.value = reason ?? new Error('Page request failed')
      }
    } finally {
      if (!request.signal.aborted) {
        isLoading.value = false
      }
    }
  }

  function changePage(nextPage, params) {
    page.value = nextPage
    return load(params)
  }

  function resetAndLoad(params) {
    page.value = 0
    return load(params)
  }

  onBeforeUnmount(() => controller?.abort())

  return {
    content,
    page,
    size,
    totalElements,
    totalPages,
    first,
    last,
    isLoading,
    error,
    load,
    changePage,
    resetAndLoad,
  }
}

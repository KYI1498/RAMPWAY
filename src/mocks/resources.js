const files = [
  ['GUIDE', '여객 승선 안내문'],
  ['GUIDE', '차량 선적 안내문'],
  ['FORM', '단체 승선 신청서'],
  ['FORM', '차량 선적 신청서'],
  ['OTHER', '항구 이용 자료'],
].map(([category, title], index) => {
  const id = index + 1
  const text = `RAMPWAY 개발용 예시 자료\n\n${title}\n이 파일은 다운로드 기능 확인용 예시입니다.\n`
  return {
    id,
    category,
    title,
    content: '첨부된 개발용 예시 자료를 확인해 주세요.',
    publishedAt: '2026-12-11T09:00:00+09:00',
    authorName: 'RAMPWAY',
    viewCount: 0,
    downloadCount: 0,
    attachments: [{
      id,
      originalName: `${title}.txt`,
      fileSize: new TextEncoder().encode(text).length,
      text,
    }],
  }
})

export function listMockResources({ page, size, category, keyword, searchField }) {
  const term = keyword.toLowerCase()
  const matches = files.filter(item => {
    if (category && item.category !== category) return false
    const text = searchField === 'TITLE' ? item.title
      : searchField === 'CONTENT' ? item.content
        : `${item.title} ${item.content}`
    return text.toLowerCase().includes(term)
  }).sort((a, b) => b.id - a.id)
  const totalPages = Math.ceil(matches.length / size)
  const content = matches.slice(page * size, (page + 1) * size).map(({ attachments, ...item }) => ({
    ...item,
    hasAttachments: attachments.length > 0,
  }))

  return { content, page, size, totalPages, totalElements: matches.length, first: page === 0, last: page >= totalPages - 1 }
}

export function getMockResource(id) {
  const resource = files.find(item => String(item.id) === id)
  if (!resource) return null

  resource.viewCount += 1
  return { ...resource }
}

export function getMockAttachment(id) {
  const resource = files.find(item => item.attachments.some(file => file.id === id))
  if (!resource) return null

  resource.downloadCount += 1
  const file = resource.attachments.find(item => item.id === id)
  return new Blob([file.text], { type: 'text/plain;charset=utf-8' })
}

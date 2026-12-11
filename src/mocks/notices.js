const records = [
  [1, 'VOYAGE', '운항 일정 확인 및 이용 안내', '운항 시간표 화면에서 항로별 출항 시간을 확인할 수 있습니다.', '2026-12-08', true],
  [2, 'GENERAL', '시스템 점검 안내', '시스템 점검 공지의 상세 내용을 확인하는 개발용 데이터입니다.', '2026-12-04', false],
  [3, 'GENERAL', '이용 안내 및 유의사항', '승선 전에 예매 내역과 출항 시간을 확인해 주세요.', '2026-12-01', false],
  [4, 'VOYAGE', '기상 상황에 따른 운항 변경 안내', '운항 변경 공지의 상세 화면을 확인하는 개발용 데이터입니다.', '2026-12-09', true],
  [5, 'VEHICLE', '차량 선적 및 승선 절차 안내', '차량 선적에 관한 공지 예시입니다.', '2026-12-09', false],
  [6, 'BOOKING', '온라인 승선권 예매 이용 안내', '온라인 예매 및 결제에 관한 공지 예시입니다.', '2026-12-09', false],
  [7, 'REFUND', '승선권 취소 및 환불 안내', '취소 및 환불 내역 화면에 관한 공지 예시입니다.', '2026-12-09', false],
  [8, 'GENERAL', '고객센터 이용 안내', '고객센터 이용에 관한 공지 예시입니다.', '2026-12-09', false],
  [9, 'GENERAL', '홈페이지 서비스 이용 안내', '홈페이지 사용에 관한 공지 예시입니다.', '2026-12-09', false],
].map(([id, category, title, content, date, isPinned]) => ({
  id,
  category,
  title,
  content,
  isPinned,
  publishedAt: `${date}T09:00:00+09:00`,
  authorName: 'RAMPWAY',
  viewCount: 0,
}))

export function listMockNotices({ page, size, category, keyword, searchField }) {
  const term = keyword.toLowerCase()
  const matches = records.filter((notice) => {
    if (category && notice.category !== category) return false

    const fields = searchField === 'TITLE' ? notice.title
      : searchField === 'CONTENT' ? notice.content
        : `${notice.title} ${notice.content}`
    return fields.toLowerCase().includes(term)
  }).sort((a, b) => Number(b.isPinned) - Number(a.isPinned)
    || b.publishedAt.localeCompare(a.publishedAt) || b.id - a.id)
  const totalPages = Math.ceil(matches.length / size)
  return {
    content: matches.slice(page * size, (page + 1) * size),
    page, size, totalElements: matches.length, totalPages,
    first: page === 0, last: page >= totalPages - 1,
  }
}

export function getMockNotice(id) {
  const notice = records.find((record) => String(record.id) === id)
  if (!notice) return null

  notice.viewCount += 1
  return { ...notice }
}

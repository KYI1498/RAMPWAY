const questions = [
  ['BOOKING', '승선권은 언제부터 예매할 수 있나요?', '예매 가능 기간은 운항 일정에 따라 확인해 주세요.'],
  ['BOOKING', '비회원도 승선권을 예매할 수 있나요?', '비회원 예매는 가입 없이 이메일 인증을 거쳐 진행하는 방식입니다.'],
  ['VEHICLE', '차량을 함께 선적하려면 어떻게 하나요?', '예매할 때 차량 선적 가능 여부를 확인하고 현장에서 안내를 따라 주세요.'],
  ['VEHICLE', '예약한 차량 번호를 변경할 수 있나요?', '변경 가능 여부는 예약 상세 또는 고객마당 1:1 문의에서 확인해 주세요.'],
  ['VOYAGE', '승선 당일에는 언제까지 도착해야 하나요?', '항구별 승선 접수 시간은 해당 운항 안내를 확인해 주세요.'],
  ['VOYAGE', '기상 악화로 운항이 취소되면 어떻게 하나요?', '운항 변경과 결항 안내는 공지사항에서 확인해 주세요.'],
  ['REFUND', '예매 취소 및 환불은 어떻게 하나요?', '예매 상세에서 취소·환불 요청 가능 여부를 확인할 수 있습니다.'],
  ['GENERAL', '어떤 항구에 들르나요?', '운항 시간표에서 인천·자월·승봉·대이작·소이작의 기항 순서를 확인할 수 있습니다.'],
].map(([category, question, answer], index) => ({
  id: index + 1,
  category,
  question,
  answer,
  displayOrder: index + 1,
}))

const inquiries = new Map()

export function listMockFaqs({ page, size, category, keyword, searchField }) {
  const term = keyword.toLowerCase()
  const matches = questions.filter((item) => {
    if (category && item.category !== category) return false

    const text = searchField === 'TITLE' ? item.question
      : searchField === 'CONTENT' ? item.answer
        : `${item.question} ${item.answer}`
    return text.toLowerCase().includes(term)
  })
  const totalPages = Math.ceil(matches.length / size)

  return {
    content: matches.slice(page * size, (page + 1) * size),
    page,
    size,
    totalPages,
    totalElements: matches.length,
    first: page === 0,
    last: page >= totalPages - 1,
  }
}

export function listMockInquiries(loginId) {
  return [...(inquiries.get(loginId) ?? [])]
}

export function createMockInquiry(loginId, fields) {
  const entry = {
    ...fields,
    id: crypto.randomUUID(),
    createdAt: new Date().toISOString(),
    status: 'received',
  }
  inquiries.set(loginId, [entry, ...listMockInquiries(loginId)])
  return entry
}

export const adminPages = {
  reservations: {
    title: '예약 목록',
    search: '예약번호 또는 이름으로 검색',
    columns: [
      ['id', '예약번호'], ['kind', '예약 구분'], ['route', '항로'],
      ['date', '출항일'], ['status', '예약 상태'], ['payment', '결제 상태'], ['refund', '환불 상태'],
    ],
    rows: [
      { id: 'RW-20261214-0189', name: '김민준', kind: '회원', route: '인천 → 자월', date: '2026.12.16 10:30', status: '예약 확정', payment: '결제 완료', refund: '해당 없음', amount: '48,000원', passengers: '성인 2명' },
      { id: 'RW-20261214-0188', name: '이서연', kind: '비회원', route: '인천 → 승봉', date: '2026.12.16 13:40', status: '취소 요청', payment: '결제 완료', refund: '해당 없음', amount: '36,000원', passengers: '성인 1명' },
      { id: 'RW-20261214-0187', name: '박지훈', kind: '회원', route: '인천 → 대이작', date: '2026.12.17 09:10', status: '취소 완료', payment: '결제 완료', refund: '처리 대기', amount: '54,000원', fee: '6,000원', refundAmount: '48,000원', passengers: '성인 2명' },
      { id: 'RW-20261213-0182', name: '최유진', kind: '비회원', route: '소이작 → 인천', date: '2026.12.18 08:30', status: '취소 완료', payment: '환불 완료', refund: '환불 완료', amount: '24,000원', fee: '0원', refundAmount: '24,000원', passengers: '성인 1명' },
    ],
  },
  inquiries: {
    title: '문의 목록',
    search: '문의 제목으로 검색',
    columns: [['title', '문의 제목'], ['category', '분류'], ['date', '접수일'], ['status', '처리 상태']],
    rows: [
      { id: 'Q-001', title: '차량 선적 예약 문의', category: '차량 선적', date: '2026.12.14', status: '답변 대기', body: '차량을 선적해서 이용하려고 하는데, 예약은 언제부터 가능하며 진행 방법이 어떻게 되나요?' },
      { id: 'Q-002', title: '예약 내역 확인 요청', category: '예약·변경', date: '2026.12.14', status: '답변 대기', body: '비회원 예약 내역을 어디에서 확인할 수 있나요?' },
      { id: 'Q-003', title: '예약 취소 수수료 안내', category: '취소·환불', date: '2026.12.13', status: '답변 완료', body: '취소 수수료를 확인하고 싶어요.', answer: '예약 상세의 취소 안내에서 해당 예약의 수수료를 확인할 수 있어요.' },
    ],
  },
  notices: {
    title: '공지 목록',
    action: '공지 작성',
    search: '제목으로 검색하세요.',
    columns: [['title', '제목'], ['status', '게시 상태'], ['pinned', '상단 고정'], ['date', '게시일'], ['views', '조회수']],
    rows: [
      { id: 'N-001', title: '동절기(12~2월) 운항 시간 변경 안내', status: '게시 중', pinned: '고정', date: '2026.12.10', views: '1,842' },
      { id: 'N-002', title: '연말·연시 특별 수송 기간 운영 안내', status: '게시 중', pinned: '—', date: '2026.12.05', views: '830' },
      { id: 'N-003', title: '신정 고객센터 운영 안내', status: '초안', pinned: '—', date: '—', views: '0' },
    ],
  },
  faq: {
    title: 'FAQ 목록',
    action: 'FAQ 등록',
    search: '질문을 입력하세요.',
    columns: [['order', '정렬 순서'], ['category', '분류'], ['title', '질문'], ['status', '공개 상태'], ['date', '수정일']],
    rows: [
      { id: 'F-001', order: 1, category: '예약·변경', title: '예약 취소는 언제까지 가능한가요?', status: '공개', date: '2026.12.08' },
      { id: 'F-002', order: 2, category: '차량 선적', title: '차량도 함께 선적할 수 있나요?', status: '공개', date: '2026.12.05' },
      { id: 'F-003', order: 3, category: '운임·할인', title: '운임 할인은 어떻게 적용되나요?', status: '공개', date: '2026.12.01' },
    ],
  },
  resources: {
    title: '자료 목록',
    action: '자료 등록',
    search: '제목을 입력하세요.',
    columns: [['title', '제목'], ['attachment', '첨부파일'], ['status', '게시 상태'], ['date', '게시일'], ['downloads', '다운로드']],
    rows: [
      { id: 'R-001', title: '차량 선적 안내', attachment: '차량 선적 안내.pdf', status: '게시 중', date: '2026.12.10', downloads: 84 },
      { id: 'R-002', title: '단체 예약 신청서', attachment: '단체 예약 신청서.pdf', status: '게시 중', date: '2026.12.05', downloads: 32 },
    ],
  },
  members: {
    title: '회원 목록',
    search: '회원번호 또는 이름을 입력하세요.',
    columns: [['id', '회원번호'], ['name', '이름'], ['date', '가입일'], ['status', '회원 상태'], ['bookings', '예약 건수'], ['inquiries', '문의 건수']],
    rows: [
      { id: 'M000001', name: '김민준', date: '2026.01.15', status: '정상', bookings: 1, inquiries: 1, email: 'min***@example.test', phone: '010-****-5678' },
      { id: 'M000002', name: '이서연', date: '2026.02.03', status: '정상', bookings: 0, inquiries: 0, email: 'seo***@example.test', phone: '010-****-7890' },
      { id: 'M000003', name: '박지훈', date: '2026.03.11', status: '정상', bookings: 1, inquiries: 1, email: 'ji***@example.test', phone: '010-****-4567' },
      { id: 'M000004', name: '최유진', date: '2026.04.05', status: '정지', bookings: 0, inquiries: 0, email: 'you***@example.test', phone: '010-****-3210' },
    ],
  },
}

export const sampleMemberHistory = {
  M000001: { reservations: ['RW-20261214-0189'], inquiries: ['Q-001'] },
  M000003: { reservations: ['RW-20261214-0187'], inquiries: ['Q-003'] },
}

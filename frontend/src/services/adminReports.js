// 1. 서버 요청 및 응답 · adminReports
import { adminRequest } from './adminData'

// 보고서별 CSV 열과 화면 제목을 같은 계약으로 관리한다.
export const reportDefinitions = {
  sales: { label: '매출 통계', columns: [['date', '날짜'], ['salesAmount', '매출'], ['refundAmount', '환불'], ['netAmount', '순매출']] },
  'admin-activity': { label: '관리자 처리 실적', columns: [['adminId', '관리자 ID'], ['loginId', '아이디'], ['answers', '답변'], ['answerEdits', '답변 수정'], ['residentReviews', '도서민 심사'], ['completedRefunds', '환불 완료'], ['placementApprovals', '배치 승인']] },
  'island-operations': { label: '섬별 운항 이력', columns: [['voyageId', '항차 ID'], ['vesselId', '선박 ID'], ['portName', '항구'], ['scheduledArrivalAt', '예정 입항'], ['actualArrivalAt', '실제 입항'], ['actualDepartureAt', '실제 출항'], ['status', '상태']] },
  'placement-history': { label: '배치·승인 이력', columns: [['planId', '배치 ID'], ['voyageStopId', '기항지 ID'], ['vesselId', '선박 ID'], ['portId', '항구 ID'], ['version', '버전'], ['status', '상태'], ['approvedBy', '승인자'], ['approvedAt', '승인 시각']] },
}

export function getAdminReport(kind, params) {
  if (!Object.hasOwn(reportDefinitions, kind)) throw new Error('보고서 종류를 확인해 주세요.')
  return adminRequest('get', '/reports/' + kind, { params })
}

// 과도한 브라우저 메모리 사용을 막고 기간을 좁혀 다시 내보낼 수 있게 한다.
export async function getReportCsvRows(kind, filters) {
  const first = await getAdminReport(kind, { ...filters, page: 0, size: 100 })
  if (!Array.isArray(first?.content)) throw new Error('보고서 응답을 확인해 주세요.')
  if (first.totalElements > 10000) throw new Error('CSV는 최대 10,000건입니다. 조회 기간을 줄여 주세요.')
  const rows = [...first.content]
  for (let page = 1; page < first.totalPages; page++) {
    const result = await getAdminReport(kind, { ...filters, page, size: 100 })
    rows.push(...result.content)
  }
  return rows
}

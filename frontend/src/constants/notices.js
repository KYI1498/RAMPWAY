export const NOTICE_CATEGORIES = ['GENERAL', 'BOOKING', 'VOYAGE', 'VEHICLE', 'REFUND']

export function noticeRoute(id) {
  const openDetail = id != null
  return {
    name: openDetail ? 'notice-details' : 'notices',
    params: openDetail ? { id } : {},
  }
}

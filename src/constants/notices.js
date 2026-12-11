export const NOTICE_CATEGORIES = ['GENERAL', 'BOOKING', 'VOYAGE', 'VEHICLE', 'REFUND']

export function noticeRoute(id) {
  const demo = import.meta.env.DEV
  const openDetail = demo && id != null
  return {
    name: openDetail ? 'notice-details' : 'notices',
    params: openDetail ? { id } : {},
    query: demo ? { demo: '1' } : {},
  }
}

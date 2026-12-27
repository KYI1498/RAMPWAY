// 1. 공통 상수 · navigation
import { DESTINATIONS } from './destinations'
import { noticeRoute } from './notices'
import { bookingLookupRoute, bookingRoute } from './booking'

export const faqRoute = {
  name: 'faq',
}

const destinations = {
  book: bookingRoute,
  lookup: bookingLookupRoute,
  timetable: { name: 'voyage-timetable' },
  regulations: { name: 'voyage-regulations' },
  fares: { name: 'voyage-fares' },
  sailingDetails: { name: 'voyage-guide' },
  liveGuidance: { name: 'display-select' },
  notices: noticeRoute(),
  faq: faqRoute,
  contact: { name: 'inquiries' },
  resources: {
    name: 'resources',
  },
}

const menuGroups = [
  { id: 'ticket', items: ['book', 'lookup'] },
  { id: 'schedule', items: ['timetable', 'sailingDetails', 'liveGuidance', 'fares', 'regulations'] },
  { id: 'destinations', items: DESTINATIONS.map(({ key }) => key) },
  { id: 'community', items: ['notices', 'faq', 'contact', 'resources'] },
].map(({ id, items }) => ({
  id,
  items: items.map((itemId) => {
    if (id === 'destinations') {
      return {
        id: itemId,
        labelKey: `island.${itemId}`,
        to: { name: 'island-details', params: { destination: itemId } },
      }
    }

    return {
      id: itemId,
      labelKey: itemId === 'liveGuidance' ? 'guidance.title' : `submenu.${itemId}`,
      to: destinations[itemId],
    }
  }),
}))

export const NAVIGATION = menuGroups

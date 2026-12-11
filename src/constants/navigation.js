import { DESTINATIONS } from './destinations'
import { noticeRoute } from './notices'
import { bookingLookupRoute, bookingRoute } from './booking'

export const faqRoute = {
  name: 'faq',
  query: import.meta.env.DEV ? { demo: '1' } : {},
}

const destinations = {
  book: bookingRoute,
  lookup: bookingLookupRoute,
  timetable: { name: 'voyage-timetable' },
  status: { name: 'voyage-status' },
  fares: { name: 'voyage-fares' },
  sailingDetails: {
    name: 'voyage-details',
    query: import.meta.env.DEV ? { demo: '1' } : {},
  },
  notices: noticeRoute(),
  faq: faqRoute,
  contact: { name: 'inquiries' },
  resources: {
    name: 'resources',
    query: import.meta.env.DEV ? { demo: '1' } : {},
  },
}

export const NAVIGATION = [
  { id: 'ticket', items: ['book', 'lookup'] },
  { id: 'schedule', items: ['timetable', 'sailingDetails', 'fares', 'status'] },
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

    return { id: itemId, labelKey: `submenu.${itemId}`, to: destinations[itemId] }
  }),
}))

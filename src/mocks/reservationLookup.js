const reservations = new Map()
const sessions = new Map()
export const demoCode = '123456'

export function saveGuestBooking(number, email, entries) {
  reservations.set(number, { email: email.toLowerCase(), entries })
}

saveGuestBooking('RW-GUEST-001', 'guest@example.test', [{
  id: 'RW-GUEST-001',
  from: 'incheon',
  to: 'jawol',
  date: '2026-12-18 07:50',
  amount: 6800,
}])

export function startGuestLookup(number, email) {
  const token = crypto.randomUUID()
  const reservation = reservations.get(number.toUpperCase())
  sessions.set(token, {
    reservation: reservation?.email === email.toLowerCase() ? reservation : null,
    expires: Date.now() + 300000,
    attempts: 0,
    verified: false,
  })
  return token
}

export function verifyGuestLookup(token, code) {
  const session = sessions.get(token)
  if (!session || session.verified || session.expires <= Date.now() || session.attempts >= 5) return false

  session.attempts += 1
  if (!session.reservation || code !== demoCode) return false

  session.verified = true
  session.expires = Date.now() + 1200000
  return true
}

export function endGuestLookup(token) {
  sessions.delete(token)
}

export function readGuestLookup(token) {
  const session = sessions.get(token)
  if (!session?.verified || session.expires <= Date.now()) return null
  return session.reservation.entries.map(entry => ({ ...entry }))
}

export function cancelGuestBooking(token, id) {
  const booking = readGuestLookup(token)?.find(item => item.id === id && !item.status)
  if (!booking) return null

  sessions.get(token).reservation.entries.find(item => item.id === id).status = 'refundRequested'
  return readGuestLookup(token)
}

import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { getMemberDemo } from '../services/member'

export const useMemberStore = defineStore('member', () => {
  const notifications = ref([])
  const bookings = ref([])
  const refunds = ref([])
  const vehicles = ref([])
  let loading

  function load() {
    loading ??= Promise.resolve(getMemberDemo()).then((demo) => {
      if (!demo) return null

      bookings.value = structuredClone(demo.data.mockBookings)
      refunds.value = structuredClone(demo.data.mockRefunds)
      vehicles.value = structuredClone(demo.data.mockVehicles)
      notifications.value = structuredClone(demo.data.mockNotifications)
      return demo.auth
    })
    return loading
  }
  const unread = computed(() => notifications.value.filter(item => !item.read).length)

  function markAllRead() {
    notifications.value.forEach(item => { item.read = true })
  }

  function saveVehicle(vehicle) {
    const plate = vehicle.plate.replace(/\s+/g, '').toUpperCase()
    const model = vehicle.model.trim()
    if (!plate || !model) return false
    if (vehicles.value.some(item => item.plate === plate && item.id !== vehicle.id)) return false

    const entry = { id: vehicle.id || crypto.randomUUID(), model, plate }
    vehicles.value = [...vehicles.value.filter(item => item.id !== entry.id), entry]
    return true
  }

  function removeVehicle(id) {
    vehicles.value = vehicles.value.filter(item => item.id !== id)
  }

  function cancelBooking(id) {
    const booking = bookings.value.find(item => item.id === id)
    if (!booking) return

    refunds.value = [{
      ...booking,
      departureDate: booking.date,
      date: new Intl.DateTimeFormat('sv-SE', {
        timeZone: 'Asia/Seoul',
        dateStyle: 'short',
        timeStyle: 'short',
      }).format(),
      status: 'refundRequested',
    }, ...refunds.value]
    bookings.value = bookings.value.filter(item => item.id !== id)
  }

  return { notifications, bookings, refunds, vehicles, unread, load, markAllRead, saveVehicle, removeVehicle, cancelBooking }
})

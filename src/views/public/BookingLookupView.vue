<script setup>
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import UiTable from '../../components/ui/UiTable.vue'
import { getReservationLookupDemo } from '../../services/reservationLookup'
import { useAuthStore } from '../../stores/auth'
import { useMemberStore } from '../../stores/member'

const { t, locale } = useI18n()
const route = useRoute()
const auth = useAuthStore()
const member = useMemberStore()
const demo = computed(() => import.meta.env.DEV && route.query.demo === '1')
const mode = ref(auth.loginId ? 'member' : 'guest')
const number = ref('')
const email = ref('')
const code = ref('')
const token = ref('')
const status = ref('')
const guestRows = ref([])
const selectedId = ref('')
const detailHeading = ref(null)
const confirmation = ref(null)
const pending = ref(false)
let lookup
let expiryTimer
let disposed = false

const memberRows = computed(() => [
  ...member.bookings,
  ...member.refunds.filter(item => item.departureDate).map(item => ({
    ...item,
    date: item.departureDate,
  })),
])
const rows = computed(() => mode.value === 'member' ? memberRows.value : guestRows.value)
const selected = computed(() => rows.value.find(item => item.id === selectedId.value))
const columns = computed(() => [
  { key: 'id', label: t('mypage.bookingNumber') },
  { key: 'route', label: t('mypage.route') },
  { key: 'date', label: t('mypage.departure') },
  { key: 'status', label: t('mypage.status') },
  { key: 'detail', label: t('bookingLookup.details') },
])

function resetGuest() {
  window.clearTimeout(expiryTimer)
  if (token.value) lookup?.endGuestLookup(token.value)
  token.value = ''
  code.value = ''
  guestRows.value = []
  selectedId.value = ''
  status.value = ''
}

watch([() => auth.loginId, demo], () => {
  resetGuest()
  if (demo.value && auth.loginId && mode.value === 'member') void member.load()
}, { immediate: true })

function selectMode(option) {
  if (mode.value === option) return

  resetGuest()
  mode.value = option
  if (demo.value && auth.loginId && option === 'member') void member.load()
}

async function showDetails(id) {
  selectedId.value = id
  await nextTick()
  detailHeading.value?.focus({ preventScroll: true })
  detailHeading.value?.scrollIntoView({ block: 'nearest' })
}

watch([number, email], resetGuest)
onBeforeUnmount(() => {
  disposed = true
  resetGuest()
})

async function sendCode() {
  const bookingNumber = number.value.trim()
  const bookingEmail = email.value.trim()
  if (!bookingNumber || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(bookingEmail)) {
    status.value = 'invalidGuest'
    return
  }

  resetGuest()
  pending.value = true
  try {
    lookup = await getReservationLookupDemo(demo.value)
    if (disposed || !lookup || !demo.value || mode.value !== 'guest'
      || number.value.trim() !== bookingNumber || email.value.trim() !== bookingEmail) return

    token.value = lookup.startGuestLookup(bookingNumber, bookingEmail)
    status.value = 'codeSent'
  } catch {
    status.value = 'error'
  } finally {
    pending.value = false
  }
}

function verify() {
  if (!lookup?.verifyGuestLookup(token.value, code.value.trim())) {
    status.value = 'invalidCode'
    return
  }

  guestRows.value = lookup.readGuestLookup(token.value) ?? []
  status.value = ''
  expiryTimer = window.setTimeout(() => {
    confirmation.value?.close()
    resetGuest()
    status.value = 'expired'
  }, 20 * 60 * 1000)
}

function routeLabel(entry) {
  return `${t(`island.${entry.from}`)} → ${t(`island.${entry.to}`)}`
}

function cancelSelected() {
  const booking = selected.value
  if (!booking || booking.status) return

  confirmation.value.close()
  if (mode.value === 'member' && auth.loginId) {
    member.cancelBooking(booking.id)
  } else {
    const updated = lookup?.cancelGuestBooking(token.value, booking.id)
    if (!updated) {
      resetGuest()
      status.value = 'invalidCode'
      return
    }
    guestRows.value = updated
  }
  status.value = 'cancelled'
}
</script>

<template>
  <section class="booking-page">
    <div class="shell booking-layout">
      <header class="booking-heading">
        <h1>{{ t('bookingLookup.title') }}</h1>
        <p v-if="demo" class="notices-muted">{{ t('bookingLookup.demo') }}</p>
      </header>
      <div class="notices-categories">
        <button
          v-for="option in ['member', 'guest']"
          :key="option"
          type="button"
          :aria-pressed="mode === option"
          @click="selectMode(option)"
        >
          {{ t(`bookingLookup.${option}`) }}
        </button>
      </div>
      <section v-if="!demo" class="booking-card">
        <p>{{ t('booking.integrationPending') }}</p>
      </section>
      <section v-else-if="mode === 'member' && !auth.loginId" class="booking-card">
        <p>{{ t('bookingLookup.memberLogin') }}</p>
        <RouterLink
          class="auth-primary mypage-action"
          :to="{ name: 'login', query: { returnTo: 'booking-lookup' } }"
        >
          {{ t('nav.login') }}
        </RouterLink>
      </section>
      <section v-else-if="mode === 'guest' && !guestRows.length" class="booking-card booking-guest-card">
        <h2>{{ t('bookingLookup.guestLookup') }}</h2>
        <p class="notices-muted">{{ t('bookingLookup.testGuest') }}</p>
        <form class="booking-layout" @submit.prevent="token ? verify() : sendCode()">
          <label class="auth-field">
            {{ t('mypage.bookingNumber') }}
            <input v-model="number" autocomplete="off" maxlength="50" required />
          </label>
          <label class="auth-field">
            {{ t('bookingLookup.bookingEmail') }}
            <input v-model="email" type="email" autocomplete="email" maxlength="255" required />
          </label>
          <button class="auth-outline mypage-action" type="button" :disabled="pending" @click="sendCode">
            {{ t('bookingLookup.sendCode') }}
          </button>
          <template v-if="token">
            <label class="auth-field">
              {{ t('bookingLookup.code') }}
              <input v-model="code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" required />
            </label>
            <button class="auth-primary" type="submit">{{ t('action.lookup') }}</button>
          </template>
        </form>
      </section>
      <section v-else class="booking-card booking-lookup-table">
        <UiTable :columns="columns" :rows="rows" :empty-text="t('mypage.empty')">
          <template #cell-route="{ row }">{{ routeLabel(row) }}</template>
          <template #cell-status="{ row }">{{ t(`mypage.${row.status ?? 'paid'}`) }}</template>
          <template #cell-detail="{ row }">
            <button
              class="auth-outline"
              type="button"
              :aria-expanded="selectedId === row.id"
              @click="showDetails(row.id)"
            >
              {{ t('bookingLookup.details') }}
            </button>
          </template>
        </UiTable>
        <button v-if="mode === 'guest'" class="auth-outline mypage-action" type="button" @click="resetGuest">
          {{ t('bookingLookup.lookupAgain') }}
        </button>
      </section>

      <section v-if="selected" class="booking-card">
        <h2 ref="detailHeading" class="booking-detail-heading" tabindex="-1">
          {{ t('bookingLookup.details') }}
        </h2>
        <dl class="booking-lookup-summary">
          <div><dt>{{ t('mypage.bookingNumber') }}</dt><dd>{{ selected.id }}</dd></div>
          <div><dt>{{ t('mypage.route') }}</dt><dd>{{ routeLabel(selected) }}</dd></div>
          <div><dt>{{ t('mypage.departure') }}</dt><dd>{{ selected.date }}</dd></div>
          <div>
            <dt>{{ t('booking.total') }}</dt>
            <dd>{{ new Intl.NumberFormat(locale, { style: 'currency', currency: 'KRW' }).format(selected.amount) }}</dd>
          </div>
        </dl>
        <div v-if="!selected.status" class="booking-actions">
          <button class="auth-outline" type="button" @click="confirmation.showModal()">
            {{ t('bookingLookup.cancel') }}
          </button>
        </div>
      </section>
      <p v-if="status" role="status" class="booking-status">{{ t(`bookingLookup.${status}`) }}</p>
    </div>

    <dialog ref="confirmation" class="mypage-dialog booking-lookup-dialog" aria-labelledby="lookup-cancel-title">
      <template v-if="selected">
        <header class="mypage-row">
          <h2 id="lookup-cancel-title">{{ t('bookingLookup.cancel') }}</h2>
          <button type="button" :aria-label="t('bookingLookup.close')" @click="confirmation.close()">
            <v-icon icon="mdi-close" aria-hidden="true" />
          </button>
        </header>
        <p>{{ t('mypage.cancelBookingConfirm') }}</p>
        <dl class="booking-lookup-summary">
          <div><dt>{{ t('mypage.bookingNumber') }}</dt><dd>{{ selected.id }}</dd></div>
          <div><dt>{{ t('mypage.route') }}</dt><dd>{{ routeLabel(selected) }}</dd></div>
          <div><dt>{{ t('mypage.departure') }}</dt><dd>{{ selected.date }}</dd></div>
        </dl>
        <div class="booking-lookup-dialog-actions">
          <button class="auth-outline" type="button" autofocus @click="confirmation.close()">{{ t('auth.back') }}</button>
          <button class="auth-primary mypage-danger" type="button" @click="cancelSelected">{{ t('bookingLookup.request') }}</button>
        </div>
      </template>
    </dialog>
  </section>
</template>

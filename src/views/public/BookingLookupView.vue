<script setup>
import { useButtonText } from '../../composables/useButtonText'
import { computed, nextTick, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import UiTable from '../../components/ui/UiTable.vue'
import { mockBookings, mockRefunds } from '../../mocks/member'
import { mockGuestBookings } from '../../mocks/reservationLookup'

const { t, locale } = useI18n()
const route = useRoute()
const demo = computed(() => import.meta.env.DEV && route.query.demo === '1')
const mode = ref('member')
const selectedId = ref('')
const detailHeading = ref(null)
const confirmation = ref(null)
const status = ref('')

const memberRows = [
  ...mockBookings,
  ...mockRefunds.filter(item => item.departureDate).map(item => ({
    ...item,
    date: item.departureDate,
  })),
]
const rows = computed(() => mode.value === 'member' ? memberRows : mockGuestBookings)
const selected = computed(() => demo.value && rows.value.find(item => item.id === selectedId.value))
const columns = computed(() => [
  { key: 'id', label: t('mypage.bookingNumber') },
  { key: 'route', label: t('mypage.route') },
  { key: 'date', label: t('mypage.departure') },
  { key: 'status', label: t('mypage.status') },
  { key: 'detail', label: t('bookingLookup.details') },
])

watch([mode, demo], () => {
  confirmation.value?.close()
  selectedId.value = ''
  status.value = ''
})

async function showDetails(id) {
  selectedId.value = id
  await nextTick()
  detailHeading.value?.focus({ preventScroll: true })
  detailHeading.value?.scrollIntoView({ block: 'nearest' })
}

function routeLabel(entry) {
  return `${t(`island.${entry.from}`)} → ${t(`island.${entry.to}`)}`
}

function cancelSelected() {
  confirmation.value?.close()
  status.value = 'pending'
}
const buttonText = useButtonText()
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
          @click="mode = option"
        >
          {{ t(`bookingLookup.${option}`) }}
        </button>
      </div>
      <section v-if="!demo" class="booking-card">
        <p>{{ t('booking.integrationPending') }}</p>
      </section>
      <section v-if="mode === 'guest'" class="booking-card booking-guest-card">
        <h2>{{ t('bookingLookup.guestLookup') }}</h2>
        <p v-if="demo">{{ t('booking.integrationPending') }}</p>
        <fieldset class="booking-layout booking-review-fields" disabled>
          <label class="auth-field">
            {{ t('mypage.bookingNumber') }}
            <input />
          </label>
          <label class="auth-field">
            {{ t('bookingLookup.bookingEmail') }}
            <input type="email" />
          </label>
          <button class="auth-outline mypage-action" type="button">
            {{ buttonText('sendCode', 'bookingLookup.sendCode') }}
          </button>
        </fieldset>
      </section>
      <section v-if="demo" class="booking-card booking-lookup-table">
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
              {{ buttonText('viewDetails', 'bookingLookup.details') }}
            </button>
          </template>
        </UiTable>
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
            {{ buttonText('cancel', 'bookingLookup.cancel') }}
          </button>
        </div>
      </section>
      <p v-if="status" role="status" class="booking-status">{{ t('booking.integrationPending') }}</p>
    </div>

    <dialog ref="confirmation" class="mypage-dialog booking-lookup-dialog" aria-labelledby="lookup-cancel-title">
      <template v-if="selected">
        <header class="mypage-row">
          <h2 id="lookup-cancel-title">{{ t('bookingLookup.cancel') }}</h2>
          <button type="button" :aria-label="buttonText('close', 'bookingLookup.close')" @click="confirmation.close()">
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
          <button class="auth-outline" type="button" autofocus @click="confirmation.close()">{{ buttonText('back', 'auth.back') }}</button>
          <button class="auth-primary mypage-danger" type="button" @click="cancelSelected">{{ buttonText('requestCancellation', 'bookingLookup.request') }}</button>
        </div>
      </template>
    </dialog>
  </section>
</template>

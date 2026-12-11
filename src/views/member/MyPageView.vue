<script setup>
import { computed, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '../../stores/auth'
import { useMemberStore } from '../../stores/member'
import InquiryHistory from '../../components/domain/support/InquiryHistory.vue'

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const member = useMemberStore()

const sections = [
  'home',
  'bookings',
  'refunds',
  'vehicles',
  'notifications',
  'inquiries',
  'profile',
  'password',
]
const section = computed(() => (sections.includes(route.query.section) ? route.query.section : 'home'))
const isDevelopment = import.meta.env.DEV
const unreadOnly = ref(false)
const withdrawDialog = ref(null)
const bookingDialog = ref(null)
const feedback = ref('')
const profile = reactive({ name: '', email: '', phone: '', birthDate: '', gender: '' })
const vehicleForm = ref(null)
const selectedBooking = ref('')
const pendingRemoval = ref('')
const demo = shallowRef(null)

onMounted(async () => {
  demo.value = await member.load()
  if (demo.value) Object.assign(profile, demo.value.getMockProfile())
})

const notifications = computed(() =>
  unreadOnly.value ? member.notifications.filter(item => !item.read) : member.notifications,
)
const booking = computed(() => member.bookings[0])
const vehicle = computed(() => member.vehicles[0])

watch(section, () => {
  feedback.value = ''
  vehicleForm.value = null
  selectedBooking.value = ''
  pendingRemoval.value = ''
})

function page(target) {
  return { name: 'my-page', query: target === 'home' ? {} : { section: target } }
}

function logout() {
  auth.endSession()
  return router.replace({ name: 'login' })
}

function saveProfile() {
  const name = profile.name.trim()
  if (!name) {
    feedback.value = 'invalidProfile'
    return
  }

  Object.assign(profile, demo.value.updateMockProfile({
    ...profile,
    name,
    email: profile.email.trim().toLowerCase(),
  }))
  feedback.value = 'saved'
}

function saveVehicle() {
  if (!member.saveVehicle(vehicleForm.value)) {
    feedback.value = 'invalidVehicle'
    return
  }

  vehicleForm.value = null
  feedback.value = 'saved'
}

function changePassword(event) {
  const form = new FormData(event.currentTarget)
  const password = form.get('newPassword')
  if (password !== form.get('confirmation')) {
    feedback.value = 'mismatch'
    return
  }

  if (!demo.value.changeMockPassword(form.get('currentPassword'), password)) {
    feedback.value = 'invalidPassword'
    return
  }

  event.currentTarget.reset()
  feedback.value = 'passwordSaved'
}

function withdraw() {
  withdrawDialog.value.close()
  demo.value.withdrawMockMember()
  return logout()
}

function cancelBooking() {
  member.cancelBooking(selectedBooking.value)
  bookingDialog.value.close()
  return router.push(page('refunds'))
}
</script>

<template>
  <section class="mypage">
    <div class="shell">
      <header class="mypage-heading">
        <h1>{{ t('auth.myPage') }}</h1>
        <p>{{ t('mypage.description') }}</p>
        <p v-if="isDevelopment">{{ t('auth.demoMember') }}</p>
      </header>

      <div class="mypage-layout">
        <nav class="mypage-card mypage-nav" :aria-label="t('auth.myPage')">
          <ul>
            <li v-for="item in sections" :key="item">
              <RouterLink :to="page(item)" :aria-current="section === item ? 'page' : 'false'">
                {{ t(item === 'inquiries' ? 'supportPages.history' : `mypage.${item}`) }}
              </RouterLink>
            </li>
          </ul>
        </nav>

        <div v-if="demo" class="mypage-content">
          <template v-if="section === 'home'">
            <section class="mypage-card">
              <h2>{{ t('auth.welcome', { name: auth.loginId }) }}</h2>
            </section>

            <div class="mypage-stats">
              <RouterLink
                v-for="(count, item) in 
                { bookings: member.bookings.length, vehicles: member.vehicles.length, notifications: member.unread }"
                :key="item"
                class="mypage-card"
                :to="page(item)"
              >
                {{ t(`mypage.${item}`) }}
                <strong>{{ count }}</strong>
              </RouterLink>
            </div>

            <section v-if="booking" class="mypage-card mypage-row">
              <div>
                <h2>{{ t('mypage.upcoming') }}</h2>
                <p>{{ t(`island.${booking.from}`) }} → {{ t(`island.${booking.to}`) }}</p>
                <p>{{ booking.date }}</p>
              </div>
              <RouterLink class="auth-primary mypage-action" :to="page('bookings')">{{ t('mypage.bookings') }}</RouterLink>
            </section>

            <section class="mypage-card mypage-row">
              <div>
                <h2>{{ t('mypage.vehicles') }}</h2>
                <p>{{ vehicle?.model ?? t('mypage.empty') }}</p>
              </div>
              <RouterLink class="auth-outline mypage-action" :to="page('vehicles')">{{ t('mypage.manage') }}</RouterLink>
            </section>
          </template>

          <section v-else :key="section" class="mypage-card">
            <h2>{{ t(section === 'inquiries' ? 'supportPages.history' : `mypage.${section}`) }}</h2>

            <div v-if="section === 'bookings' || section === 'refunds'" class="mypage-table">
              <p v-if="!member[section].length">{{ t('mypage.empty') }}</p>
              <table v-else>
                <thead>
                  <tr>
                    <th scope="col">{{ t('mypage.bookingNumber') }}</th>
                    <th scope="col">{{ t('mypage.route') }}</th>
                    <th scope="col">{{ t(section === 'bookings' ? 'mypage.departure' : 'mypage.refundDate') }}</th>
                    <th scope="col">{{ t('mypage.status') }}</th>
                    <th scope="col">{{ t('mypage.amount') }}</th>
                  </tr>
                </thead>
                <tbody>
                  <template v-for="entry in member[section]" :key="entry.id">
                    <tr>
                      <td>
                        <button
                          class="auth-outline"
                          type="button"
                          :aria-expanded="selectedBooking === entry.id"
                          @click="selectedBooking = selectedBooking === entry.id ? '' : entry.id"
                        >
                          {{ entry.id }}
                        </button>
                      </td>
                      <td>{{ t(`island.${entry.from}`) }} → {{ t(`island.${entry.to}`) }}</td>
                      <td>{{ entry.date }}</td>
                      <td>{{ t(section === 'bookings' ? 'mypage.paid' : `mypage.${entry.status ?? 'refunded'}`) }}</td>
                      <td>{{ entry.amount.toLocaleString() }} KRW</td>
                    </tr>
                    <tr v-if="selectedBooking === entry.id">
                      <td colspan="5">
                        <div class="mypage-row">
                          <span>{{ t('mypage.demoDetail') }} · {{ entry.id }} · {{ entry.date }}</span>
                          <button v-if="section === 'bookings'" type="button" class="auth-outline" @click="bookingDialog.showModal()">
                            {{ t('mypage.cancelBooking') }}
                          </button>
                        </div>
                      </td>
                    </tr>
                  </template>
                </tbody>
              </table>
            </div>

            <template v-else-if="section === 'vehicles'">
              <button type="button" class="auth-primary mypage-action" @click="vehicleForm = { model: '', plate: '' }">
                {{ t('mypage.addVehicle') }}
              </button>

              <ul class="mypage-notices">
                <li v-for="entry in member.vehicles" :key="entry.id">
                  <div class="mypage-row">
                    <p>{{ entry.model }} · {{ entry.plate }}</p>
                    <div class="mypage-row">
                      <button type="button" class="auth-outline" @click="vehicleForm = { ...entry }">{{ t('mypage.edit') }}</button>
                      <button
                        v-if="pendingRemoval !== entry.id"
                        type="button"
                        class="auth-outline"
                        @click="pendingRemoval = entry.id"
                      >
                        {{ t('mypage.remove') }}
                      </button>
                      <button
                        v-else
                        type="button"
                        class="auth-primary mypage-action mypage-danger"
                        @click="member.removeVehicle(entry.id); pendingRemoval = ''; vehicleForm = null"
                      >
                        {{ t('mypage.confirmRemove') }}
                      </button>
                    </div>
                  </div>
                </li>
              </ul>

              <p v-if="!member.vehicles.length">{{ t('mypage.empty') }}</p>

              <form v-if="vehicleForm" class="mypage-form" @submit.prevent="saveVehicle">
                <label class="auth-field">
                  {{ t('mypage.vehicleModel') }}
                  <input v-model="vehicleForm.model" required maxlength="80" />
                </label>
                <label class="auth-field">
                  {{ t('mypage.plate') }}
                  <input v-model="vehicleForm.plate" required maxlength="20" />
                </label>
                <div class="mypage-row">
                  <button type="button" class="auth-outline" @click="vehicleForm = null">{{ t('auth.back') }}</button>
                  <button type="submit" class="auth-primary mypage-action">{{ t('mypage.save') }}</button>
                </div>
              </form>
            </template>

            <template v-else-if="section === 'notifications'">
              <div class="mypage-row">
                <label class="auth-check">
                  <input v-model="unreadOnly" type="checkbox" />
                  {{ t('mypage.unreadOnly') }}
                </label>
                <button type="button" class="auth-outline" @click="member.markAllRead()">{{ t('mypage.markRead') }}</button>
              </div>

              <ul v-if="notifications.length" class="mypage-notices">
                <li v-for="item in notifications" :key="item.id" :class="{ 'mypage-unread': !item.read }">
                  <strong>{{ t(`mypage.${item.title}`) }}</strong>
                  <span>{{ item.date }}</span>
                </li>
              </ul>
              <p v-else>{{ t('mypage.empty') }}</p>
            </template>

            <template v-else-if="section === 'inquiries'">
              <RouterLink class="auth-outline mypage-action" :to="{ name: 'inquiries' }">
                {{ t('supportPages.write') }}
              </RouterLink>
              <InquiryHistory />
            </template>

            <template v-else-if="section === 'profile'">
              <form class="mypage-form" @submit.prevent="saveProfile">
                <label class="auth-field">
                  {{ t('auth.loginId') }}
                  <input :value="auth.loginId" readonly />
                </label>
                <label class="auth-field">
                  {{ t('auth.name') }}
                  <input v-model="profile.name" required />
                </label>
                <label class="auth-field">
                  {{ t('auth.email') }}
                  <input v-model="profile.email" type="email" required />
                </label>
                <label class="auth-field">
                  {{ t('auth.phone') }}
                  <input v-model="profile.phone" type="tel" />
                </label>
                <label class="auth-field">
                  {{ t('auth.birthDate') }}
                  <input v-model="profile.birthDate" type="date" />
                </label>
                <label class="auth-field">
                  {{ t('auth.gender') }}
                  <select v-model="profile.gender">
                    <option value="">{{ t('auth.select') }}</option>
                    <option value="female">{{ t('auth.female') }}</option>
                    <option value="male">{{ t('auth.male') }}</option>
                  </select>
                </label>
                <button class="auth-primary mypage-action" type="submit">{{ t('mypage.save') }}</button>
              </form>

              <button class="mypage-withdraw-link" type="button" @click="withdrawDialog.showModal()">
                {{ t('mypage.withdraw') }}
              </button>
            </template>

            <form v-else-if="section === 'password'" class="mypage-form" @submit.prevent="changePassword">
              <label class="auth-field">
                {{ t('mypage.currentPassword') }}
                <input name="currentPassword" type="password" autocomplete="current-password" required />
              </label>
              <label class="auth-field">
                {{ t('auth.newPassword') }}
                <input name="newPassword" type="password" autocomplete="new-password" minlength="8" required />
              </label>
              <label class="auth-field">
                {{ t('auth.confirmation') }}
                <input name="confirmation" type="password" autocomplete="new-password" minlength="8" required />
              </label>
              <button class="auth-primary mypage-action" type="submit">{{ t('mypage.password') }}</button>
            </form>

            <p v-if="feedback" class="auth-feedback" role="status">
              {{ t(feedback === 'mismatch' ? 'auth.mismatch' : `mypage.${feedback}`) }}
            </p>
          </section>
        </div>

        <p v-else-if="!isDevelopment" class="auth-feedback">{{ t('mypage.pending') }}</p>
      </div>
    </div>

    <dialog ref="withdrawDialog" class="mypage-dialog" aria-labelledby="withdraw-title">
      <h2 id="withdraw-title">{{ t('mypage.withdraw') }}</h2>
      <p>{{ t('mypage.withdrawQuestion') }}</p>
      <div class="mypage-row">
        <button class="auth-outline" type="button" autofocus @click="withdrawDialog.close()">{{ t('auth.back') }}</button>
        <button class="auth-primary mypage-action mypage-danger" type="button" @click="withdraw">{{ t('mypage.withdraw') }}</button>
      </div>
    </dialog>

    <dialog ref="bookingDialog" class="mypage-dialog" aria-labelledby="booking-cancel-title">
      <h2 id="booking-cancel-title">{{ t('mypage.cancelBooking') }}</h2>
      <p>{{ t('mypage.cancelBookingConfirm') }}</p>
      <div class="mypage-row">
        <button class="auth-outline" type="button" autofocus @click="bookingDialog.close()">{{ t('auth.back') }}</button>
        <button class="auth-primary mypage-action mypage-danger" type="button" @click="cancelBooking">
          {{ t('mypage.cancelBooking') }}</button>
      </div>
    </dialog>
  </section>
</template>
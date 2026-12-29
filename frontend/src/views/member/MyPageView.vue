<script setup>
// 1. 화면 · MyPageView
import { useButtonText } from '../../composables/useButtonText'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { useMemberStore } from '../../stores/member'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import { useAuthStore } from '../../stores/auth'
import { apiErrorMessage } from '../../services/http'
import { formatDisplayDate } from '../../utils/displayDate'
import { listVehicleModels } from '../../services/catalogs'
import { usePagination } from '../../composables/usePagination'
import { listMyReservations, getReservation, cancelReservation } from '../../services/reservations'
import {
  changeMyPassword, createMyVehicle, deleteMyVehicle, getMyProfile, listMyVehicles, listMyRefunds,
  listMyNotifications, listMyConsents, markAllNotificationsRead, markNotificationRead,
  updateMyProfile, updateMyVehicle, withdrawMyAccount, requestMyEmailChange, confirmMyEmailChange,
} from '../../services/member'
import InquiryHistory from '../../components/domain/support/InquiryHistory.vue'
import ResidentVerification from '../../components/domain/member/ResidentVerification.vue'

const { t, locale } = useI18n()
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
  'residentVerification',
  'profile',
  'password',
]
const section = computed(() => (sections.includes(route.query.section) ? route.query.section : 'home'))
const unreadOnly = ref(false)
const withdrawDialog = ref(null)
const bookingDialog = ref(null)
const feedback = ref('')
const passwordChangedDialog = ref(null)
const profile = reactive({ loginId: '', name: '', email: '', phone: '', birthDate: '', gender: '' })
// 인증번호를 보낸 주소와 아직 입력 중인 주소를 구분한다.
const newEmail = ref('')
const emailChallenge = ref(null)
const vehicleForm = ref(null)
const selectedBooking = ref('')
const pendingRemoval = ref('')

const pending = ref(false)
const actionError = ref(null)
const profileError = ref(null)
const liveDetail = ref(null)
const live = computed(() => Boolean(auth.loginId))
const token = () => auth.ensureMemberAccessToken()
const bookingPager = usePagination(async ({ page }, signal) => listMyReservations(await token(), page, signal))
const refundPager = usePagination(async (params, signal) => listMyRefunds(await token(), params, signal))
const vehiclePager = usePagination(async ({ page }, signal) => listMyVehicles(await token(), page, signal))
const consentPager = usePagination(async ({ page }, signal) => listMyConsents(await token(), page, signal))
const modelPager = usePagination(({ page }, signal) => listVehicleModels(page, signal))
const notificationPager = usePagination(async (params, signal) => {
  const result = await listMyNotifications(await token(), params, signal)
  if (!signal.aborted && !pending.value) member.setUnread(result.unreadCount)
  return result
})
const currentPager = computed(() => ({
  bookings: bookingPager, refunds: refundPager, vehicles: vehiclePager, notifications: notificationPager,
})[section.value])
const bookings = computed(() => live.value ? bookingPager.content.value : member.bookings)
const vehicles = computed(() => live.value ? vehiclePager.content.value : member.vehicles)
const notifications = computed(() => live.value
  ? notificationPager.content.value
  : member.notifications.filter(item => !unreadOnly.value || !item.read))
const booking = computed(() => live.value
  ? bookings.value.find(entry => entry.reservationStatus === 'CONFIRMED' && Date.parse(entry.boarding?.scheduledAt) > Date.now())
  : bookings.value[0])
const vehicle = computed(() => vehicles.value[0])
const readDate = value => formatDisplayDate(value, locale.value, { dateStyle: 'medium', timeStyle: 'short' })
const routeName = item => live.value
  ? [item.boarding?.portName, item.alighting?.portName].filter(Boolean).join(' → ')
  : t('island.' + item.from) + ' → ' + t('island.' + item.to)
const travelDate = item => live.value ? readDate(item.boarding?.scheduledAt) : item.date

watch(live, async (isLive, _, onCleanup) => {
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  profileError.value = null
  try {
    if (isLive) {
      const data = await getMyProfile(await token(), controller.signal)
      if (!controller.signal.aborted) Object.assign(profile, data)
    }
  } catch (reason) {
    if (!controller.signal.aborted) profileError.value = reason
  }
}, { immediate: true })

watch([section, live], ([tab, isLive]) => {
  feedback.value = ''
  actionError.value = null
  vehicleForm.value = null
  newEmail.value = ''
  emailChallenge.value = null
  selectedBooking.value = ''
  pendingRemoval.value = ''
  if (!isLive) return
  if (tab === 'refunds') void refundPager.resetAndLoad()
  if (tab === 'home') {
    void bookingPager.resetAndLoad()
    void vehiclePager.resetAndLoad()
  } else {
    if (tab === 'profile') void consentPager.resetAndLoad()
    void currentPager.value?.resetAndLoad(tab === 'notifications' ? { unreadOnly: unreadOnly.value } : {})
  }
}, { immediate: true })

watch(unreadOnly, value => {
  if (live.value && section.value === 'notifications') void notificationPager.resetAndLoad({ unreadOnly: value })
})

watch(selectedBooking, async (id, _, onCleanup) => {
  liveDetail.value = null
  if (!live.value || !id) return
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  try {
    const data = await getReservation(await token(), id, controller.signal)
    if (!controller.signal.aborted) liveDetail.value = data
  } catch (reason) {
    if (!controller.signal.aborted) actionError.value = reason
  }
})

// 2. 차량 열기
function openVehicle(entry) {
  vehicleForm.value = { ...entry }
  if (live.value && !modelPager.content.value.length) void modelPager.resetAndLoad()
}

// 3. 페이지 변경
async function changePage(index) {
  selectedBooking.value = ''
  await currentPager.value.changePage(index, section.value === 'notifications' ? { unreadOnly: unreadOnly.value } : {})
}

async function update(action, success) {
  if (pending.value) return
  if (!live.value) {
    showPending()
    return
  }
  pending.value = true
  feedback.value = ''
  actionError.value = null
  try {
    await action()
    feedback.value = success
  } catch (reason) {
    actionError.value = reason
  } finally {
    pending.value = false
  }
}

function saveProfile() {
  const { name, phone, birthDate, gender } = profile
  return update(async () => {
    Object.assign(profile, await updateMyProfile(await token(), { name, phone, birthDate: birthDate || null, gender }))
  }, 'profileSaved')
}

// 현재 비밀번호를 확인해 코드를 발송하고 비밀번호 입력란을 비운다.
function sendEmailChangeCode(event) {
  const form = event.currentTarget
  const password = form.elements.currentPassword
  const email = newEmail.value
  return update(async () => {
    emailChallenge.value = await requestMyEmailChange(await token(), { email, currentPassword: password.value })
  }, 'emailChangeCodeSent').finally(() => { password.value = '' })
}

// 서버가 인증을 완료한 주소만 프로필에 반영한다.
function confirmEmailChange(event) {
  const data = new FormData(event.currentTarget)
  const challengeId = emailChallenge.value.challengeId
  return update(async () => {
    Object.assign(profile, await confirmMyEmailChange(await token(), { challengeId, code: data.get('code') }))
    emailChallenge.value = null
    newEmail.value = ''
  }, 'profileSaved')
}

// 4. 비밀번호 저장
function savePassword(event) {
  const data = new FormData(event.currentTarget)
  if (data.get('newPassword') !== data.get('confirmation')) {
    actionError.value = new Error('mismatch')
    feedback.value = 'mismatch'
    return
  }
  const form = event.currentTarget
  return update(async () => {
    await changeMyPassword(await token(), { currentPassword: data.get('currentPassword'), newPassword: data.get('newPassword') })
    form.reset()
    // 비밀번호가 변경돼도 현재 탭은 로그인 상태를 유지한다.
    passwordChangedDialog.value?.showModal()
  })
}

// 5. 차량 저장
function saveVehicle() {
  const entry = vehicleForm.value
  return update(async () => {
    const data = { plateNumber: entry.plateNumber, vehicleModelId: entry.vehicleModelId }
    if (entry.id) await updateMyVehicle(await token(), entry.id, data)
    else await createMyVehicle(await token(), data)
    vehicleForm.value = null
    await vehiclePager.resetAndLoad()
  }, 'profileSaved')
}

// 6. 차량 제거
function removeVehicle(id) {
  return update(async () => {
    await deleteMyVehicle(await token(), id)
    pendingRemoval.value = ''
    await vehiclePager.resetAndLoad()
  }, 'profileSaved')
}

function markRead(id) {
  return update(async () => {
    const data = id ? await markNotificationRead(await token(), id) : await markAllNotificationsRead(await token())
    member.setUnread(data.unreadCount)
    await notificationPager.resetAndLoad({ unreadOnly: unreadOnly.value })
  })
}

// 7. 예약 취소
function cancelBooking() {
  bookingDialog.value?.close()
  if (live.value && !liveDetail.value) return
  if (liveDetail.value?.roundTripRootId) {
    return router.push({ name: 'booking-lookup', query: { reservationId: liveDetail.value.id } })
  }
  return update(async () => {
    try {
      liveDetail.value = await cancelReservation(await token(), selectedBooking.value)
    } catch (error) {
      if (error.response?.data?.code === 'ROUND_TRIP_CHANGE_UNAVAILABLE') {
        await router.push({ name: 'booking-lookup', query: { reservationId: selectedBooking.value } })
        return
      }
      throw error
    }
    await bookingPager.changePage(bookingPager.page.value)
  })
}

function withdraw() {
  withdrawDialog.value?.close()
  return update(async () => {
    await withdrawMyAccount(await token())
    await auth.endSession()
    await router.replace({ name: 'login' })
  })
}

function page(target) {
  const query = {}
  if (target !== 'home') query.section = target
  return { name: 'my-page', query }
}

function showPending(dialog) {
  dialog?.close()
  feedback.value = 'pending'
}
const buttonText = useButtonText()
</script>

<template>
  <section class="mypage">
    <div class="shell">
      <header class="mypage-heading">
        <p v-if="profileError" role="alert">{{ apiErrorMessage(profileError, t('supportPages.error')) }}</p>
        <h1>{{ t('auth.myPage') }}</h1>
        <p>{{ t('mypage.description') }}</p>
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

        <div v-if="live" class="mypage-content">
          <template v-if="section === 'home'">
            <section class="mypage-card">
              <h2>{{ t('auth.welcome', { name: profile.loginId }) }}</h2>
            </section>

            <div class="mypage-stats">
              <RouterLink
                v-for="(count, item) in
                { bookings: (live ? bookingPager.totalElements.value : bookings.length), vehicles: (live ? vehiclePager.totalElements.value : vehicles.length), notifications: member.unread }"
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
                <p>{{ routeName(booking) }}</p>
                <p>{{ travelDate(booking) }}</p>
              </div>
              <RouterLink class="auth-primary mypage-action" :to="page('bookings')">{{ buttonText('myBookings', 'mypage.bookings') }}</RouterLink>
            </section>

            <section class="mypage-card mypage-row">
              <div>
                <h2>{{ t('mypage.vehicles') }}</h2>
                <p>{{ vehicle?.modelName ?? vehicle?.model ?? t('mypage.empty') }}</p>
              </div>
              <RouterLink class="auth-outline mypage-action" :to="page('vehicles')">{{ buttonText('manageVehicles', 'mypage.manage') }}</RouterLink>
            </section>
          </template>

          <section v-else :key="section" class="mypage-card">
            <h2>{{ t(section === 'inquiries' ? 'supportPages.history' : `mypage.${section}`) }}</h2>

            <div v-if="section === 'bookings' || (section === 'refunds' && !live)" class="mypage-table">
              <p v-if="!(section === 'bookings' ? bookings : member.refunds).length">{{ t('mypage.empty') }}</p>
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
                  <template v-for="entry in section === 'bookings' ? bookings : member.refunds" :key="entry.id">
                    <tr>
                      <td>
                        <button
                          class="auth-outline"
                          type="button"
                          :aria-expanded="selectedBooking === entry.id"
                          @click="selectedBooking = selectedBooking === entry.id ? '' : entry.id"
                        >
                          {{ entry.reservationNumber ?? entry.id }}
                        </button>
                      </td>
                      <td>{{ routeName(entry) }}</td>
                      <td>{{ travelDate(entry) }}</td>
                      <td>{{ live ? entry.reservationStatus : t(section === 'bookings' ? 'mypage.paid' : `mypage.${entry.status ?? 'refunded'}`) }}</td>
                      <td>{{ (entry.totalAmount ?? entry.amount).toLocaleString(locale) }} KRW</td>
                    </tr>
                    <tr v-if="selectedBooking === entry.id">
                      <td colspan="5">
                        <div class="mypage-row">
                          <span v-if="liveDetail">
                            {{ t('bookingLookup.paymentStatus') }}: {{ liveDetail.paymentStatus ?? '—' }} ·
                            {{ t('bookingLookup.refundStatus') }}: {{ liveDetail.refundStatus ?? '—' }}
                          </span>
                          <span v-else-if="!actionError">{{ t('supportPages.loading') }}</span>
                          <RouterLink v-if="liveDetail" class="auth-outline"
                            :to="{ name: 'booking-lookup', query: { reservationId: liveDetail.id } }">
                            {{ t('reservationChanges.manageMember') }}
                          </RouterLink>
                          <RouterLink v-if="liveDetail" class="auth-outline"
                            :to="{ name: 'personal-boarding', params: { reservationId: liveDetail.id } }">
                            {{ t('personalBoarding.open') }}
                          </RouterLink>
                          <button v-if="section === 'bookings' && (!live || (liveDetail && ['PENDING','CONFIRMED','PARTIALLY_CANCELLED'].includes(liveDetail.reservationStatus)))" type="button" class="auth-outline" @click="bookingDialog.showModal()">
                            {{ buttonText('cancelBooking', 'mypage.cancelBooking') }}
                          </button>
                        </div>
                        <ul v-if="liveDetail?.refunds?.length">
                          <li v-for="refund in liveDetail.refunds" :key="refund.id">
                            {{ readDate(refund.requestedAt) }} · {{ refund.refundStatus }} · {{ refund.refundAmount.toLocaleString(locale) }} KRW
                          </li>
                        </ul>
                      </td>
                    </tr>
                  </template>
                </tbody>
              </table>
            </div>

            <template v-else-if="section === 'refunds'">
              <p v-if="refundPager.isLoading.value" role="status">{{ t('supportPages.loading') }}</p>
              <p v-else-if="!refundPager.error.value && !refundPager.content.value.length">{{ t('mypage.empty') }}</p>
              <ul v-else-if="!refundPager.error.value" class="mypage-notices">
                <li v-for="refund in refundPager.content.value" :key="refund.refundId">
                  <strong>{{ refund.orderNumber }} · {{ refund.reservationNumbers.join(' / ') }}</strong>
                  <span>{{ refund.refundStatus }} · {{ readDate(refund.requestedAt) }}</span>
                  <span>{{ t('bookingLookup.refundAmount') }} · {{ new Intl.NumberFormat(locale, { style: 'currency', currency: 'KRW' }).format(refund.refundAmount) }}</span>
                </li>
              </ul>
            </template>

            <template v-else-if="section === 'vehicles'">
              <button type="button" class="auth-primary mypage-action" @click="openVehicle({ model: '', plate: '', plateNumber: '', vehicleModelId: null })">
                {{ buttonText('addVehicle', 'mypage.addVehicle') }}
              </button>

              <ul class="mypage-notices">
                <li v-for="entry in vehicles" :key="entry.id">
                  <div class="mypage-row">
                    <p>{{ live ? entry.modelName : entry.model }} · {{ live ? entry.plateNumber : entry.plate }}</p>
                    <div class="mypage-row">
                      <button type="button" class="auth-outline" @click="openVehicle(entry)">{{ buttonText('edit', 'mypage.edit') }}</button>
                      <button
                        v-if="pendingRemoval !== entry.id"
                        type="button"
                        class="auth-outline"
                        @click="pendingRemoval = entry.id"
                      >
                        {{ buttonText('remove', 'mypage.remove') }}
                      </button>
                      <button
                        v-else
                        type="button"
                        class="auth-primary mypage-action mypage-danger"
                        @click="removeVehicle(entry.id)"
                      >
                        {{ buttonText('confirmRemove', 'mypage.confirmRemove') }}
                      </button>
                    </div>
                  </div>
                </li>
              </ul>

              <p v-if="!vehicles.length">{{ t('mypage.empty') }}</p>

              <form v-if="vehicleForm" class="mypage-form" @submit.prevent="saveVehicle()">
                <label class="auth-field">
                  {{ t('mypage.vehicleModel') }}
                  <select v-if="live" v-model="vehicleForm.vehicleModelId" required>
                    <option v-if="vehicleForm.vehicleModelId && !modelPager.content.value.some(model => model.id === vehicleForm.vehicleModelId)" :value="vehicleForm.vehicleModelId">{{ vehicleForm.modelName }}</option>
                    <option v-for="model in modelPager.content.value" :key="model.id" :value="model.id">{{ model.manufacturer }} {{ model.modelName }} {{ model.modelYear }}</option>
                  </select>
                  <input v-else v-model="vehicleForm.model" required maxlength="80" />
                </label>
                <label class="auth-field">
                  {{ t('mypage.plate') }}
                  <input v-if="live" v-model="vehicleForm.plateNumber" required maxlength="30" />
                  <input v-else v-model="vehicleForm.plate" required maxlength="20" />
                </label>
                <PaginationBar v-if="live && modelPager.totalPages.value > 1" :page="modelPager.page.value" :total-pages="modelPager.totalPages.value" :first="modelPager.first.value" :last="modelPager.last.value" @change-page="modelPager.changePage" />
                <p v-if="modelPager.error.value" role="alert">{{ apiErrorMessage(modelPager.error.value, t('supportPages.error')) }}</p>
                <div class="mypage-row">
                  <button type="button" class="auth-outline" @click="vehicleForm = null">{{ buttonText('back', 'auth.back') }}</button>
                  <button type="submit" :disabled="pending" class="auth-primary mypage-action">{{ buttonText('save', 'mypage.save') }}</button>
                </div>
              </form>
            </template>

            <template v-else-if="section === 'notifications'">
              <div class="mypage-row">
                <label class="auth-check">
                  <input v-model="unreadOnly" type="checkbox" />
                  {{ t('mypage.unreadOnly') }}
                </label>
                <button type="button" class="auth-outline" :disabled="pending || !live || member.unread === 0" @click="markRead()">{{ buttonText('markRead', 'mypage.markRead') }}</button>
              </div>

              <ul v-if="notifications.length" class="mypage-notices">
                <li v-for="item in notifications" :key="item.id" :class="{ 'mypage-unread': live ? !item.readAt : !item.read }">
                  <strong>{{ live ? item.title : t(`mypage.${item.title}`) }}</strong>
                  <span>{{ live ? readDate(item.createdAt) : item.date }}</span>
                  <button v-if="live && !item.readAt" type="button" class="auth-outline" :disabled="pending" @click="markRead(item.id)">{{ t('mypage.readOne') }}</button>
                </li>
              </ul>
              <p v-else>{{ t('mypage.empty') }}</p>
            </template>

            <template v-else-if="section === 'inquiries'">
              <RouterLink class="auth-outline mypage-action" :to="{ name: 'inquiries' }">
                {{ buttonText('writeInquiry', 'supportPages.write') }}
              </RouterLink>
              <InquiryHistory />
            </template>

            <ResidentVerification v-else-if="section === 'residentVerification' && live" :key="auth.loginId" />

            <template v-else-if="section === 'profile'">
              <form class="mypage-form" @submit.prevent="saveProfile">
                <label class="auth-field">
                  {{ t('auth.loginId') }}
                  <input :value="profile.loginId" readonly />
                </label>
                <label class="auth-field">
                  {{ t('auth.name') }}
                  <input v-model="profile.name" required />
                </label>
                <label class="auth-field">
                  {{ t('auth.email') }}
                  <input :value="profile.email" type="email" readonly />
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
                <button class="auth-primary mypage-action" type="submit" :disabled="pending">{{ buttonText('save', 'mypage.save') }}</button>
              </form>

              <!-- 이메일 변경은 프로필 저장과 별개로 새 주소에 보낸 코드를 확인한다. -->
              <template v-if="live && profile.emailChangeAllowed">
                <form class="mypage-form" @submit.prevent="sendEmailChangeCode">
                  <label class="auth-field">
                    {{ t('mypage.newEmail') }}
                    <input v-model="newEmail" type="email" autocomplete="email" maxlength="255" required
                      :disabled="pending" @input="emailChallenge = null" />
                  </label>
                  <label class="auth-field">
                    {{ t('mypage.currentPassword') }}
                    <input name="currentPassword" type="password" autocomplete="current-password" maxlength="72" required :disabled="pending" />
                  </label>
                  <button class="auth-primary mypage-action" type="submit" :disabled="pending">{{ buttonText('sendCode', 'auth.signupSendCode') }}</button>
                </form>
                <form v-if="emailChallenge" class="mypage-form" @submit.prevent="confirmEmailChange">
                  <label class="auth-field">
                    {{ t('auth.signupCode') }}
                    <input name="code" type="text" inputmode="numeric" autocomplete="one-time-code" pattern="[0-9]{6}" maxlength="6" required />
                  </label>
                  <button class="auth-primary mypage-action" type="submit" :disabled="pending">{{ t('auth.signupVerify') }}</button>
                </form>
              </template>

              <div v-if="live" class="mypage-form">
                <h3>{{ t('auth.memberTerms') }}</h3>
                <div class="auth-actions">
                  <RouterLink class="auth-outline" to="/terms">{{ t('footer.terms') }}</RouterLink>
                  <RouterLink class="auth-outline" to="/privacy">{{ t('footer.privacy') }}</RouterLink>
                </div>
                <p v-if="consentPager.isLoading.value">{{ t('supportPages.loading') }}</p>
                <p v-else-if="consentPager.error.value" role="alert">{{ apiErrorMessage(consentPager.error.value, t('supportPages.error')) }}</p>
                <ul v-else>
                  <li v-for="(consent, index) in consentPager.content.value" :key="index">
                    {{ t(consent.documentType === 'TERMS' ? 'auth.terms' : 'auth.privacyPurpose') }}
                    · {{ consent.documentVersion }} · {{ readDate(consent.agreedAt) }}
                  </li>
                </ul>
                <PaginationBar v-if="consentPager.totalPages.value > 1" :page="consentPager.page.value" :total-pages="consentPager.totalPages.value" :first="consentPager.first.value" :last="consentPager.last.value" @change-page="consentPager.changePage" />
              </div>

              <button class="mypage-withdraw-link" type="button" @click="withdrawDialog.showModal()">
                {{ buttonText('withdraw', 'mypage.withdraw') }}
              </button>
            </template>

            <form v-else-if="section === 'password'" class="mypage-form" @submit.prevent="savePassword">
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
              <button class="auth-primary mypage-action" type="submit" :disabled="pending">{{ buttonText('changePassword', 'mypage.password') }}</button>
            </form>

            <p v-if="currentPager?.isLoading.value">{{ t('supportPages.loading') }}</p>
            <p v-if="currentPager?.error.value" role="alert">{{ apiErrorMessage(currentPager.error.value, t('supportPages.error')) }}</p>
            <PaginationBar v-if="currentPager?.totalPages.value > 1" :page="currentPager.page.value" :total-pages="currentPager.totalPages.value" :first="currentPager.first.value" :last="currentPager.last.value" @change-page="changePage" />
            <p v-if="feedback || actionError" class="auth-feedback" role="status">
              {{ apiErrorMessage(actionError, feedback === 'mismatch' ? t('auth.mismatch') : feedback ? t(`mypage.${feedback}`) : t('supportPages.error')) }}
            </p>
          </section>
        </div>

        <p v-else class="auth-feedback">{{ t('mypage.pending') }}</p>
      </div>
    </div>

    <dialog ref="passwordChangedDialog" class="mypage-dialog" aria-labelledby="password-changed-title">
      <h2 id="password-changed-title">{{ t('mypage.passwordChanged') }}</h2>
      <form method="dialog">
        <button class="auth-primary" autofocus>{{ buttonText('close', 'auth.back') }}</button>
      </form>
    </dialog>

    <dialog ref="withdrawDialog" class="mypage-dialog" aria-labelledby="withdraw-title">
      <h2 id="withdraw-title">{{ t('mypage.withdraw') }}</h2>
      <p>{{ t(live ? 'mypage.withdrawConfirm' : 'mypage.withdrawQuestion') }}</p>
      <div class="mypage-row">
        <button class="auth-outline" type="button" autofocus @click="withdrawDialog.close()">{{ buttonText('back', 'auth.back') }}</button>
        <button class="auth-primary mypage-action mypage-danger" type="button" @click="withdraw">{{ buttonText('withdraw', 'mypage.withdraw') }}</button>
      </div>
    </dialog>

    <dialog ref="bookingDialog" class="mypage-dialog" aria-labelledby="booking-cancel-title">
      <h2 id="booking-cancel-title">{{ t('mypage.cancelBooking') }}</h2>
      <p>{{ t('mypage.cancelBookingConfirm') }}</p>
      <div class="mypage-row">
        <button class="auth-outline" type="button" autofocus @click="bookingDialog.close()">{{ buttonText('back', 'auth.back') }}</button>
        <button class="auth-primary mypage-action mypage-danger" type="button" @click="cancelBooking">
          {{ buttonText('cancelBooking', 'mypage.cancelBooking') }}</button>
      </div>
    </dialog>
  </section>
</template>

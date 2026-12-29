<script setup>
// 1. 운항 검색, 예약자 입력, 예약 및 결제 화면
import { apiErrorMessage } from '../../services/http'
import { useButtonText } from '../../composables/useButtonText'
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import { DESTINATIONS } from '../../constants/destinations'
import { VEHICLE_CLASSES } from '../../constants/fares'
import {
  BookingSubmissionError, checkBookingPlacement, lookupBookingVehicle, quoteBooking, requestBookingEmailCode, searchBookingTrips,
  submitBookingReservation, submitRoundTripReservation, verifyBookingEmailCode,
} from '../../services/booking'
import { getVoyageAvailability } from '../../services/catalogs'
import { getMyProfile } from '../../services/member'
import { bookingLookupRoute } from '../../constants/booking'
import {
  CheckoutError, checkoutReturnUrl, openTossCheckout, saveCheckout, startBookingPayment,
} from '../../services/bookingPayment'
import { useAuthStore } from '../../stores/auth'
import { bookingCapacityState, formatPhoneNumber, tripKey } from './bookingPresentation.js'

const { t, locale } = useI18n()
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
// 종전 화면의 1대 제한을 백엔드 예약 DTO/일괄 판정 계약의 10대와 맞춘다(무제한 아님).
// 2대 이상은 booking.js의 batch 판정으로 연결한다. 공간·중량 및 차량별 운전자 검사는 유지한다.
const bookingVehicleLimit = 10
const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul', dateStyle: 'short' }).format()
const portKeys = DESTINATIONS.map(({ key }) => key)
const portCodeKeys = {
  ic: 'incheon', jw: 'jawol', sb: 'seungbong', dj: 'daeijak', sj: 'soijak',
}
const prefilledRoute = portKeys.includes(route.query.from)
  && portKeys.includes(route.query.to)
  && route.query.from !== route.query.to
const requestedDate = route.query.date
const validDate = typeof requestedDate === 'string'
  && /^\d{4}-\d{2}-\d{2}$/.test(requestedDate)
  && requestedDate >= today
  && new Date(`${requestedDate}T00:00:00Z`).toJSON()?.slice(0, 10) === requestedDate
const step = ref(0)
const steps = ['trip', 'details', 'payment']
const filters = reactive({
  mode: 'oneWay',
  from: prefilledRoute ? route.query.from : 'incheon',
  to: prefilledRoute ? route.query.to : 'jawol',
  date: validDate ? requestedDate : today,
  returnDate: validDate ? requestedDate : today,
  passengerCount: 1,
  vehicleCount: 0,
})
const booker = reactive({ name: '', phone: '', email: '' })
const guestEmail = reactive({ challenge: null, code: '', token: null, busy: false, status: '', error: null })
const results = ref([])
const capacityByTrip = ref({})
const legRequests = ref([])
const legPages = ref([])
const selections = ref([])
const passengers = ref([])
const vehicles = ref([])
const representativePassengerIndex = ref(0)
const lookupTimers = new Map()
const quote = ref(null)
const created = ref(null)
const paymentPending = ref(false)
let paymentRequestKey
const reservationUncertain = ref(false)
const status = ref('')
const requestError = ref(null)
const pending = ref(false)
const waitDialog = ref(null)
const waitStage = ref('')
const verificationSteps = ref([])
const verificationComplete = ref(false)
let reviewedPreviews = []
let reviewStartedAt = 0
let activeReview
let verificationResolve
const placementDialog = ref(null)
const placementNotice = ref('')
const surchargeLegs = ref([])
const ports = computed(() => DESTINATIONS.map(({ key }) => ({ value: key, label: portName(key) })))
const passengerTypes = computed(() => [
  ['general', 'adult'],
  ['general', 'student'],
  ['general', 'discounted'],
  ['general', 'child'],
  ['residents', 'adult'],
  ['residents', 'discount'],
  ['incheon', 'standard'],
  ['incheon', 'child'],
].map(([group, fare], value) => ({
  value,
  label: `${t(`fare.${group}`)} · ${t(`fare.${fare}`)}`,
})))
const vehicleRates = computed(() => ['generalEmpty', 'generalLoaded', 'residentEmpty', 'residentLoaded'].map(
  (key, value) => ({ value, label: t(`fare.${key}`) }),
))
const trips = computed(() => results.value.map((leg, index) =>
  leg.find(trip => trip.id === selections.value[index]),
))
const canContinue = computed(() => trips.value.length > 0 && trips.value.every(trip => trip && isTripAvailable(trip)))

// 회원 상세 입력 시 마이페이지 프로필에서 예약자와 첫 여객의 빈 칸을 채운다.
// 추가 여객과 차량 정보, 사용자가 직접 입력한 값은 변경하지 않는다.
let profileDefaults = null
watch([step, () => auth.loginId], async ([currentStep, loginId], [, oldLoginId], onCleanup) => {
  if (oldLoginId && oldLoginId !== loginId && profileDefaults) {
    if (booker.name === profileDefaults.name) booker.name = ''
    if (booker.phone === profileDefaults.phone) booker.phone = ''
    if (passengers.value[0]?.name === profileDefaults.name) passengers.value[0].name = ''
    if (passengers.value[0]?.birthDate === profileDefaults.birthDate) passengers.value[0].birthDate = ''
    profileDefaults = null
  }
  if (currentStep !== 1 || !loginId) return
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  try {
    const token = await auth.ensureMemberAccessToken()
    if (controller.signal.aborted) return
    const profile = await getMyProfile(token, controller.signal)
    if (controller.signal.aborted || auth.loginId !== loginId) return
    profileDefaults = { name: profile.name ?? '', phone: formatPhoneNumber(profile.phone ?? ''), birthDate: profile.birthDate ?? '' }
    const isUnfilledName = value => !value?.trim() || value === '일반 회원'
    if (isUnfilledName(booker.name)) booker.name = profile.name ?? ''
    if (!booker.phone.trim()) booker.phone = profileDefaults.phone
    const first = passengers.value[0]
    if (first) {
      if (isUnfilledName(first.name)) first.name = profile.name ?? ''
      if (!first.birthDate) first.birthDate = profile.birthDate ?? ''
    }
  } catch {
    // 프로필 조회가 실패하면 기존 수동 입력 흐름을 유지한다.
  }
})

function portName(port) {
  const value = String(port ?? '').trim().toLowerCase()
  const key = portKeys.includes(value) ? value : portCodeKeys[value.split('.').at(-1)]
  return key ? t(`island.${key}`) : String(port ?? '—')
}

function updateBookerPhone(event) {
  booker.phone = formatPhoneNumber(event.target.value)
}

function tripCapacity(trip) {
  return capacityByTrip.value[tripKey(trip)]
}

function isTripAvailable(trip) {
  return tripCapacity(trip)?.state === 'available'
}

function tripAvailabilityText(trip) {
  const capacity = tripCapacity(trip)
  if (!capacity || capacity.state === 'loading') return t('booking.capacityChecking')
  if (capacity.state === 'error') return t('booking.capacityUnknown')
  // 예약 마감과 수용량 부족은 사용자가 취할 수 있는 조치가 달라 구분한다.
  if (capacity.reason === 'BOARDING_CLOSED') return t('booking.bookingClosed')
  if (capacity.reason === 'VOYAGE_NOT_BOOKABLE') return t('booking.voyageNotBookable')
  if (capacity.state === 'unavailable') return t('booking.capacitySelectionUnavailable')
  return t('booking.capacityAvailable')
}

// 1. 조회한 운항 구간별로 백엔드 수용량을 확인한다.
async function refreshTripCapacities(legs, current) {
  const tripsToCheck = legs.flatMap(leg => leg.content ?? [])
  capacityByTrip.value = Object.fromEntries(tripsToCheck.map(trip => [tripKey(trip), { state: 'loading' }]))
  const results = await Promise.all(tripsToCheck.map(async trip => {
    try {
      const capacity = await getVoyageAvailability(trip.id, trip.boardingStopId, trip.alightingStopId)
      return [tripKey(trip), bookingCapacityState(capacity, filters.passengerCount, filters.vehicleCount)]
    } catch {
      return [tripKey(trip), { state: 'error' }]
    }
  }))
  if (legRequests.value !== current) return
  capacityByTrip.value = Object.fromEntries(results)
}

function currency(amount) {
  return new Intl.NumberFormat(locale.value, { style: 'currency', currency: 'KRW' }).format(amount)
}

function tripTime(value) {
  if (!value) return value
  return new Intl.DateTimeFormat(locale.value, { timeZone: 'Asia/Seoul', timeStyle: 'short' }).format(new Date(value))
}

function fareClassLabel(match) {
  const code = match.fareClassCode
  const id = match.fareClassId ?? Number(/^V(\d+)$/i.exec(code)?.[1])
  const fareClass = VEHICLE_CLASSES.find(item => item.id === id)
  return fareClass ? t(fareClass.detail) : code
}

function invalidateTrips() {
  results.value = []
  capacityByTrip.value = {}
  legRequests.value = []
  legPages.value = []
  selections.value = []
  status.value = ''
  requestError.value = null
  surchargeLegs.value = []
}

// 2. 편도와 왕복의 검색 조건을 구성해 운항 API를 호출한다.
async function searchTrips() {
  if (pending.value) return
  invalidateTrips()
  if (filters.from === filters.to || (filters.mode === 'roundTrip' && filters.returnDate < filters.date)) {
    status.value = 'invalidRoute'
    return
  }

  const requests = [{
    from: filters.from,
    to: filters.to,
    date: filters.date,
  }]
  // 복편은 같은 날짜를 쓰더라도 출발지와 도착지를 바꿔 별도로 조회한다.
  if (filters.mode === 'roundTrip') {
    requests.push({ from: filters.to, to: filters.from, date: filters.returnDate })
  }

  pending.value = true
  legRequests.value = requests
  const current = legRequests.value
  try {
    const legs = await Promise.all(requests.map(request => searchBookingTrips(request)))
    if (legRequests.value !== current) return
    if (legs.some(leg => !leg.content.length)) {
      status.value = 'noTrips'
    } else {
      legPages.value = legs
      results.value = legs.map(leg => leg.content)
      await refreshTripCapacities(legs, current)
    }
  } catch (reason) {
    if (legRequests.value !== current) return
    requestError.value = reason
    status.value = 'error'
  } finally {
    pending.value = false
  }
}

// 각 편의 검색 조건을 유지한 채 해당 편만 서버에서 다음 페이지를 읽는다.
async function changeTripPage(index, page) {
  if (pending.value) return
  const current = legRequests.value
  pending.value = true
  requestError.value = null
  status.value = ''
  try {
    const result = await searchBookingTrips(current[index], page)
    if (legRequests.value !== current) return
    if (!result.content.length) {
      status.value = 'noTrips'
      return
    }
    legPages.value[index] = result
    results.value[index] = result.content
    selections.value[index] = undefined
    await refreshTripCapacities(legPages.value, current)
  } catch (error) {
    if (legRequests.value !== current) return
    requestError.value = error
    status.value = 'error'
  } finally {
    pending.value = false
  }
}

onMounted(() => {
  if (prefilledRoute && validDate) void searchTrips()
})

function moveTo(next) {
  status.value = ''
  requestError.value = null
  step.value = next
}

// 2. 상세 열기
function openDetails() {
  if (trips.value.length === 2) {
    const [outbound, returning] = trips.value
    if (outbound.date === returning.date && outbound.arrival >= returning.departure) {
      status.value = 'invalidReturn'
      return
    }
  }

  passengers.value = Array.from({ length: filters.passengerCount }, (_, index) =>
    passengers.value[index] ?? { name: '', birthDate: '', type: 0 },
  )
  vehicles.value = Array.from({ length: filters.vehicleCount }, (_, index) =>
    vehicles.value[index] ?? { plate: '', driver: 0, rate: 0, match: null, fare: null, status: '' },
  )
  for (const vehicle of vehicles.value) {
    clearVehicle(vehicle)
    if (vehicle.driver >= passengers.value.length) vehicle.driver = 0
  }
  moveTo(1)
  for (const vehicle of vehicles.value) void lookupVehicle(vehicle)
}

function addPassenger() {
  if (passengers.value.length >= 10) return
  passengers.value.push({ name: '', birthDate: '', type: 0 })
  filters.passengerCount = passengers.value.length
  quote.value = null
  status.value = ''
}

// 3. 여객 제거
function removePassenger(index) {
  if (passengers.value.length <= 1) return
  passengers.value.splice(index, 1)
  if (representativePassengerIndex.value === index) representativePassengerIndex.value = 0
  else if (representativePassengerIndex.value > index) representativePassengerIndex.value -= 1
  for (const vehicle of vehicles.value) {
    if (vehicle.driver === index) vehicle.driver = representativePassengerIndex.value
    else if (vehicle.driver > index) vehicle.driver -= 1
  }
  filters.passengerCount = passengers.value.length
  quote.value = null
  status.value = ''
}

function addVehicle() {
  const maxVehicles = bookingVehicleLimit
  if (vehicles.value.length >= maxVehicles) return
  vehicles.value.push({ plate: '', driver: representativePassengerIndex.value, rate: 0, match: null, fare: null, status: '' })
  filters.vehicleCount = vehicles.value.length
  quote.value = null
  status.value = ''
}

// 4. 차량 제거
function removeVehicle(index) {
  if (!vehicles.value[index]) return
  clearVehicle(vehicles.value[index])
  vehicles.value.splice(index, 1)
  filters.vehicleCount = vehicles.value.length
  quote.value = null
  status.value = ''
}

// 5. 차량 초기화
function clearVehicle(vehicle) {
  clearTimeout(lookupTimers.get(vehicle))
  lookupTimers.delete(vehicle)
  vehicle.request = null
  vehicle.match = null
  vehicle.fare = null
  vehicle.status = ''
  vehicle.error = null
  quote.value = null
}

// 이메일이나 로그인 상태가 바뀌면 이전 인증과 차량 조회 결과를 폐기한다.
watch([() => booker.email, () => auth.loginId], () => {
  Object.assign(guestEmail, { challenge: null, code: '', token: null, status: '', error: null })
  for (const vehicle of vehicles.value) clearVehicle(vehicle)
}, { flush: 'sync' })
watch(() => booker.phone, value => {
  const formatted = formatPhoneNumber(value)
  if (formatted !== value) booker.phone = formatted
}, { flush: 'sync' })

// 3. 비회원 이메일 인증번호를 요청한다.
async function sendGuestCode() {
  if (guestEmail.busy) return
  const email = booker.email.trim().toLowerCase()
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
    guestEmail.status = 'invalidEmail'
    guestEmail.error = null
    return
  }
  guestEmail.busy = true
  guestEmail.error = null
  guestEmail.status = ''
  const current = guestEmail.challenge
  try {
    // 인증번호가 만료되어도 같은 이메일이면 현재 재발송 횟수를 이어 간다.
    const activeId = current?.challengeId ?? null
    const challenge = await requestBookingEmailCode(email, activeId)
    if (booker.email.trim().toLowerCase() !== email || auth.loginId || guestEmail.challenge !== current) return
    if (activeId && challenge.challengeId === activeId) return
    guestEmail.challenge = { ...challenge, email }
    guestEmail.code = ''
    guestEmail.status = 'codeSent'
  } catch (error) {
    if (booker.email.trim().toLowerCase() !== email || auth.loginId || guestEmail.challenge !== current) return
    guestEmail.error = error
    guestEmail.status = 'error'
  } finally {
    guestEmail.busy = false
  }
}

// 4. 인증 응답의 토큰과 이메일을 확인한 뒤 차량 조회를 이어 간다.
async function verifyGuestCode() {
  if (guestEmail.busy) return
  const challenge = guestEmail.challenge
  if (!challenge || !/^\d{6}$/.test(guestEmail.code)) {
    guestEmail.status = 'invalidCode'
    guestEmail.error = null
    return
  }
  guestEmail.busy = true
  guestEmail.error = null
  try {
    const token = await verifyBookingEmailCode(challenge.challengeId, guestEmail.code)
    if (guestEmail.challenge !== challenge || auth.loginId) return
    if (!token.accessToken || token.session?.purpose !== 'CREATE' || token.session.email !== challenge.email) {
      throw new Error('Unexpected booking verification response')
    }
    guestEmail.token = token
    guestEmail.status = 'verified'
    // 인증 전에 번호판을 입력했다면 같은 번호판을 새 CREATE 토큰으로 다시 확인한다.
    for (const vehicle of vehicles.value) {
      if (vehicle.plate.trim()) void lookupVehicle(vehicle)
    }
  } catch (error) {
    if (guestEmail.challenge !== challenge || auth.loginId) return
    guestEmail.error = error
    guestEmail.status = 'invalidCode'
  } finally {
    guestEmail.busy = false
  }
}

function lookupAccessToken() {
  if (auth.loginId) return auth.memberAccessToken()
  const token = guestEmail.token
  if (token && Date.parse(token.session.expiresAt) > Date.now()) return token.accessToken
  guestEmail.token = null
  if (guestEmail.status === 'verified') guestEmail.status = ''
  return null
}

function scheduleVehicleLookup(vehicle) {
  clearVehicle(vehicle)
  const plate = vehicle.plate.replace(/[\s-]+/g, '')
  if (!/^\d{2,3}[가-힣]\d{4}$/.test(plate)) return

  lookupTimers.set(vehicle, setTimeout(() => lookupVehicle(vehicle), 350))
}

onBeforeUnmount(() => {
  for (const timer of lookupTimers.values()) clearTimeout(timer)
  lookupTimers.clear()
})

// 5. 번호판을 조회하고 이전 요청의 응답은 무시한다.
async function lookupVehicle(vehicle) {
  clearVehicle(vehicle)
  const plate = vehicle.plate.replace(/[\s-]+/g, '').toUpperCase()
  vehicle.plate = plate
  if (!plate) return

  const accessToken = lookupAccessToken()
  if (!accessToken) {
    if (auth.loginId) {
      void auth.endSession()
      vehicle.status = 'loginAgain'
    } else {
      vehicle.status = 'verifyEmail'
    }
    return
  }

  // 번호판 재입력이나 재조회 시 이전 요청이 새 차량 정보를 덮어쓰지 않게 한다.
  const request = Symbol()
  vehicle.request = request
  vehicle.status = 'loading'
  try {
    const match = await lookupBookingVehicle(plate, accessToken)
    if (vehicle.request !== request || vehicle.plate !== plate) return
    if (!match) {
      vehicle.status = 'vehicleMissing'
      return
    }

    vehicle.match = match
    await priceVehicle(vehicle)
  } catch (reason) {
    if (vehicle.request === request && vehicle.plate === plate) {
      vehicle.error = reason
      if (reason?.response?.status === 401) {
        if (auth.loginId) {
          void auth.endSession()
          vehicle.status = 'loginAgain'
        } else {
          guestEmail.token = null
          guestEmail.status = ''
          vehicle.status = 'verifyEmail'
        }
        vehicle.error = null
      } else {
        vehicle.status = 'error'
      }
    }
  }
}

// 6. 조회된 차량과 운항 구간으로 백엔드 운임을 계산한다.
async function priceVehicle(vehicle) {
  if (!vehicle.match) return

  const request = Symbol()
  vehicle.request = request
  vehicle.fare = null
  vehicle.error = null
  vehicle.status = 'loading'
  try {
    const result = await quoteBooking({
      trips: trips.value,
      passengerTypes: [],
      vehicles: [{ ...vehicle.match, rate: vehicle.rate }],
    })
    if (vehicle.request !== request) return
    vehicle.fare = result?.vehicles ?? null
    vehicle.status = result ? '' : 'fareUnavailable'
  } catch (reason) {
    if (vehicle.request === request) {
      vehicle.error = reason
      vehicle.status = 'error'
    }
  }
}

// 배치 불가 또는 확인 실패 시 결제 단계 진입을 막고 차량 조회 단계로 돌아간다.
async function showPlacementNotice(status) {
  placementNotice.value = status === 'previewUnavailable' ? 'previewUnavailable' : 'vehiclePaymentUnavailable'
  quote.value = null
  moveTo(1)
  await nextTick()
  placementDialog.value?.showModal()
}

// 서버 응답을 기다리는 동안 안내창을 열고 중복 입력을 차단한다.
async function showBookingWait(stage) {
  waitStage.value = stage
  await nextTick()
  if (waitDialog.value && !waitDialog.value.open) waitDialog.value.showModal()
}

function closeBookingWait() {
  waitDialog.value?.close()
  waitStage.value = ''
  verificationSteps.value = []
  verificationComplete.value = false
}

// 실제 API 응답을 받은 단계만 통과로 표시한다.
function updateVerification(key, state) {
  const item = verificationSteps.value.find(step => step.key === key)
  if (item) item.state = state
}

function acknowledgeVerification() {
  verificationResolve?.()
  verificationResolve = null
}

// 안내를 닫으면 차량 번호 입력란으로 돌아간다.
function focusVehicleLookup() {
  const input = document.getElementById('booking-vehicle-lookup')?.querySelector('input')
  input?.focus()
}

async function reviewBooking() {
  if (pending.value || !canContinue.value) return

  if (vehicles.value.some(vehicle => !vehicle.match || vehicle.fare === null)) {
    status.value = 'vehiclesRequired'
    return
  }
  if (new Set(vehicles.value.map(vehicle => vehicle.plate)).size !== vehicles.value.length) {
    status.value = 'duplicateVehicle'
    return
  }

  pending.value = true
  const review = Symbol()
  activeReview = review
  reviewedPreviews = []
  try {
    verificationSteps.value = [
      { key: 'route', state: 'active' },
      ...(vehicles.value.length ? [
        { key: 'capacity', state: 'pending' },
        { key: 'policy', state: 'pending' },
        { key: 'preview', state: 'pending' },
      ] : []),
      { key: 'fare', state: 'pending' },
    ]
    await showBookingWait('reviewingFare')
    updateVerification('route', 'passed')
    updateVerification('fare', 'active')
    // 운임 조회와 차량 검증을 함께 시작해 AI 대기 중에도 운임 결과를 표시한다.
    const fareRequest = quoteBooking({
      trips: trips.value.map(trip => ({ ...trip, surcharge: surchargeLegs.value.includes(trip.id) })),
      passengerTypes: passengers.value.map(passenger => passenger.type),
      vehicles: vehicles.value.map(vehicle => ({ ...vehicle.match, rate: vehicle.rate })),
    }).then(result => {
      if (result && activeReview === review) updateVerification('fare', 'passed')
      return result
    })
    const placementRequest = (async () => {
      if (!vehicles.value.length) return []
      const token = auth.loginId ? await auth.ensureMemberAccessToken() : lookupAccessToken()
      return checkBookingPlacement(trips.value.map(trip => ({
        voyageId: trip.id, boardingStopId: trip.boardingStopId, alightingStopId: trip.alightingStopId,
      })), vehicles.value.map(vehicle => ({
        vehicleModelId: vehicle.match.vehicleModelId, plateNumber: vehicle.plate,
        // batch 판정과 최종 예약 입력이 같아야 한다. 운전자/할인 변경 시 다시 리뷰해야 한다.
        driverPassengerIndex: vehicle.driver, rate: vehicle.rate,
      })), passengers.value.length, token, (key, state) => {
        if (activeReview === review) updateVerification(key, state)
      })
    })()
    reviewStartedAt = Date.now()
    const [fare, previews] = await Promise.all([fareRequest, placementRequest])
    quote.value = fare
    reviewedPreviews = previews
    if (!quote.value) {
      status.value = 'fareUnavailable'
      return
    }
    updateVerification('fare', 'passed')
    // 확인 결과를 읽은 뒤 결제 확인 화면으로 이동한다.
    verificationComplete.value = true
    await new Promise(resolve => { verificationResolve = resolve })
    moveTo(2)
  } catch (reason) {
    if (reason instanceof BookingSubmissionError) {
      closeBookingWait()
      await showPlacementNotice(reason.status)
      return
    }
    requestError.value = reason
    status.value = 'error'
  } finally {
    if (activeReview === review) activeReview = null
    closeBookingWait()
    pending.value = false
  }
}

// 견적 확인 버튼을 누른 시점의 입력을 예약 API의 편도 요청 DTO에 맞춰 전달한다.
// 7. 인증 및 운임 확인 후 예약 API 응답을 결제 단계에 전달한다.
async function createReservation() {
  if (pending.value || created.value || reservationUncertain.value || !quote.value) return
  status.value = ''
  requestError.value = null
  const isMember = Boolean(auth.loginId)
  const guestToken = isMember ? null : lookupAccessToken()
  if (!isMember && !guestToken) {
    moveTo(1)
    status.value = 'verifyEmail'
    return
  }
  const request = trip => ({
    leg: { voyageId: trip.id, boardingStopId: trip.boardingStopId, alightingStopId: trip.alightingStopId },
    // 오래된 판정은 다시 요청하고, 최근 판정도 서버에서 최종 검증한다.
    previewId: Date.now() - reviewStartedAt < 8 * 60 * 1000
      ? reviewedPreviews.find(item => item.voyageId === trip.id
        && item.boardingStopId === trip.boardingStopId
        && item.alightingStopId === trip.alightingStopId)?.previewId : undefined,
    booker: {
      name: passengers.value[representativePassengerIndex.value]?.name.trim() || booker.name,
      phoneNumber: booker.phone,
      email: booker.email || null,
    },
    passengers: passengers.value.map(passenger => ({
      name: passenger.name, birthDate: passenger.birthDate, passengerType: passenger.type,
    })),
    vehicles: vehicles.value.map(vehicle => ({
      plateNumber: vehicle.plate,
      vehicleModelId: vehicle.match.vehicleModelId,
      driverPassengerIndex: vehicle.driver,
      rate: vehicle.rate,
    })),
  })
  const [outbound, inbound] = trips.value.map(request)

  pending.value = true
  try {
    await showBookingWait('reserving')
    const token = isMember ? await auth.ensureMemberAccessToken() : guestToken
    created.value = inbound
      ? await submitRoundTripReservation({ outbound, inbound }, token)
      : await submitBookingReservation(outbound, token)
    // 성공 응답의 MANAGE 토큰을 결제에 사용하며, 이미 소비된 CREATE 토큰은 폐기한다.
    guestEmail.token = null
    // 견적 금액이 변경되면 새 금액을 표시하고 사용자가 확인한 뒤 결제창을 연다.
    if (created.value.totalAmount === quote.value?.total) void beginPayment()
  } catch (error) {
    if (error instanceof BookingSubmissionError) {
      if (['placementUnavailable', 'capacityUnavailable', 'previewUnavailable'].includes(error.status)) {
        closeBookingWait()
        await showPlacementNotice(error.status)
        return
      }
      status.value = error.status
      reservationUncertain.value = error.status === 'reservationUncertain'
    } else if (error.response?.status === 401) {
      const needsLogin = Boolean(auth.loginId)
      if (needsLogin) void auth.endSession()
      guestEmail.token = null
      guestEmail.status = ''
      moveTo(1)
      status.value = needsLogin ? 'loginAgain' : 'verifyEmail'
      requestError.value = error
    } else {
      requestError.value = error
      status.value = ['VEHICLE_PREVIEW_INVALID', 'VEHICLE_PREVIEW_UNAVAILABLE'].includes(error.response?.data?.code)
        ? 'vehicleReservationUnavailable' : 'error'
    }
  } finally {
    closeBookingWait()
    pending.value = false
  }
}

// 8. 생성된 예약의 결제 요청을 시작한다.
async function beginPayment() {
  if (!created.value || paymentPending.value) return
  status.value = ''
  requestError.value = null
  const guest = created.value.guestToken
  const token = guest
    ? (guest.session?.purpose === 'MANAGE' && guest.session?.reservationId === created.value.id
        && Date.parse(guest.session.expiresAt) > Date.now() ? guest.accessToken : null)
    : auth.memberAccessToken()
  if (!token) {
    status.value = 'paymentContextMissing'
    return
  }
  paymentPending.value = true
  try {
    // 결제창 로드 실패 후 다시 눌러도 서버에서 기존 주문을 재사용한다.
    paymentRequestKey ??= crypto.randomUUID()
    const order = await startBookingPayment(created.value, token, paymentRequestKey)
    // 신규 예약의 인증 종류를 보관해 토스 복귀 시 비회원 토큰이 회원 토큰으로 바뀌지 않게 한다.
    const context = saveCheckout(created.value, order, token, guest ? 'guest' : 'member')
    await openTossCheckout(context, (outcome, id) => checkoutReturnUrl(router, outcome, id))
  } catch (error) {
    requestError.value = error
    status.value = error instanceof CheckoutError ? error.status : 'paymentNotOpened'
  } finally {
    paymentPending.value = false
  }
}

const buttonText = useButtonText()
</script>

<template>
  <section class="booking-page">
    <div class="shell booking-layout">
      <header class="booking-heading">
        <div>
          <h1>{{ t('action.booking') }}</h1>
        </div>
        <ol class="auth-steps">
          <li
            v-for="(item, index) in steps"
            :key="item"
            :aria-current="index === step ? 'step' : undefined"
          >
            <span>{{ index + 1 }}</span>
            {{ t(`booking.${item}`) }}
          </li>
        </ol>
      </header>

      <template v-if="step === 0">
        <form class="booking-card" @submit.prevent="searchTrips">
          <div class="notices-categories">
            <button
              v-for="mode in ['oneWay', 'roundTrip']"
              :key="mode"
              type="button"
              :disabled="pending"
              :aria-pressed="mode === filters.mode"
              @click="filters.mode = mode; invalidateTrips()"
            >
              {{ t(`booking.${mode}`) }}
            </button>
          </div>
          <fieldset class="booking-fields booking-search-fields" :disabled="pending">
            <label class="auth-field">
              {{ t('booking.from') }}
              <select v-model="filters.from" @change="invalidateTrips">
                <option v-for="port in ports" :key="port.value" :value="port.value">{{ port.label }}</option>
              </select>
            </label>
            <label class="auth-field">
              {{ t('booking.to') }}
              <select v-model="filters.to" @change="invalidateTrips">
                <option v-for="port in ports" :key="port.value" :value="port.value">{{ port.label }}</option>
              </select>
            </label>
            <label class="auth-field">
              {{ t('booking.outboundDate') }}
              <input v-model="filters.date" type="date" :min="today" required @change="invalidateTrips" />
            </label>
            <label v-if="filters.mode === 'roundTrip'" class="auth-field">
              {{ t('booking.returnDate') }}
              <input v-model="filters.returnDate" type="date" :min="filters.date" required @change="invalidateTrips" />
            </label>
            <label class="auth-field">
              {{ t('booking.passengerCount') }}
              <input v-model.number="filters.passengerCount" type="number" min="1" max="10" required @input="invalidateTrips" />
            </label>
            <label class="auth-field">
              {{ t('booking.vehicleCount') }}
              <input v-model.number="filters.vehicleCount" type="number" min="0" :max="bookingVehicleLimit" required @input="invalidateTrips" />
            </label>
            <button class="auth-primary" type="submit">{{ buttonText('searchBookings', 'booking.search') }}</button>
          </fieldset>
        </form>
        <section v-for="(leg, index) in results" :key="index" class="booking-card">
          <h2>
            {{ t(index ? 'booking.return' : 'booking.outbound') }}
            · {{ portName(leg[0].from) }} → {{ portName(leg[0].to) }}
          </h2>
          <div class="mypage-table">
            <table>
              <thead>
                <tr>
                  <th scope="col">{{ t('booking.select') }}</th>
                  <th scope="col">{{ t('booking.vessel') }}</th>
                  <th scope="col">{{ t('booking.departure') }}</th>
                  <th scope="col">{{ t('booking.arrival') }}</th>
                  <th scope="col">{{ t('booking.availability') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="trip in leg" :key="trip.id"
                  :class="{ 'booking-selected': selections[index] === trip.id, 'booking-unavailable': !isTripAvailable(trip) }">
                  <td>
                    <input
                      v-model="selections[index]"
                      type="radio"
                      :value="trip.id"
                      :name="`trip-${index}`"
                      :disabled="pending || !isTripAvailable(trip)"
                      :aria-label="`${trip.vesselName ?? ''} ${trip.departure} → ${trip.arrival}`"
                    />
                  </td>
                  <td>{{ trip.vesselName || '—' }}</td>
                  <td>
                    {{ tripTime(trip.departure) }}
                    <RouterLink :to="{ name: 'voyage-details', query: { id: trip.id, from: trip.from, to: trip.to } }">
                      {{ buttonText('viewDetails', 'bookingLookup.details') }}
                    </RouterLink>
                  </td>
                  <td>{{ tripTime(trip.arrival) }}</td>
                  <td>
                    <span class="booking-capacity-state" :class="`is-${tripCapacity(trip)?.state ?? 'loading'}`">
                      {{ tripAvailabilityText(trip) }}
                    </span>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
          <PaginationBar v-if="legPages[index]?.totalPages > 1"
            :page="legPages[index].page" :total-pages="legPages[index].totalPages"
            :first="legPages[index].first" :last="legPages[index].last"
            @change-page="changeTripPage(index, $event)" />
        </section>
        <div v-if="results.length" class="booking-actions">
          <button class="auth-primary booking-button" type="button" :disabled="pending || !canContinue" @click="openDetails">
            {{ buttonText('bookingDetails', 'booking.details') }}
          </button>
        </div>
      </template>

      <form v-else-if="step === 1" @submit.prevent="reviewBooking">
        <fieldset class="booking-layout booking-review-fields" :disabled="pending">
          <section class="booking-card">
            <h2>{{ t('booking.booker') }}</h2>
            <p class="auth-feedback">
              <RouterLink to="/privacy" target="_blank">{{ t('footer.privacy') }}</RouterLink>
            </p>
            <div class="booking-fields">
              <label class="auth-field">
                {{ t('auth.name') }}
                <input v-model.trim="booker.name" autocomplete="name" maxlength="50" required />
              </label>
              <label class="auth-field">
                {{ t('auth.phone') }}
                <input v-model.trim="booker.phone" type="tel" autocomplete="tel" maxlength="13" required
                  @input="updateBookerPhone" />
              </label>
            </div>
            <div v-if="!auth.loginId" class="booking-fields booking-email-fields">
              <label class="auth-field">
                {{ t('auth.email') }}
                <input v-model.trim="booker.email" type="email" autocomplete="email" required
                  :readonly="Boolean(guestEmail.token)" />
              </label>
              <label class="auth-field">
                {{ t('booking.code') }}
                <input v-model.trim="guestEmail.code" inputmode="numeric" autocomplete="one-time-code"
                  maxlength="6" :readonly="Boolean(guestEmail.token)" @input="guestEmail.code = guestEmail.code.replace(/\D/g, '').slice(0, 6)"
                  @keydown.enter.prevent="verifyGuestCode" />
              </label>
              <div class="booking-email-actions">
                <button type="button" class="auth-outline" :disabled="guestEmail.busy || !booker.email || Boolean(guestEmail.token)"
                  @click="sendGuestCode">
                  {{ buttonText('sendCode', 'booking.sendCode') }}
                </button>
                <button v-if="guestEmail.challenge && !guestEmail.token" type="button" class="auth-primary"
                  :disabled="guestEmail.busy || guestEmail.code.length !== 6" @click="verifyGuestCode">
                  {{ t('booking.verifyCode') }}
                </button>
              </div>
              <p v-if="guestEmail.status && guestEmail.status !== 'verified'" class="booking-email-feedback" role="status">
                {{ apiErrorMessage(guestEmail.error, t(`booking.${guestEmail.status}`)) }}
              </p>
            </div>
          </section>
          <section v-for="(passenger, index) in passengers" :key="index" class="booking-card booking-person-card">
            <div class="booking-card-heading">
              <h2>{{ t('booking.passenger', { number: index + 1 }) }}</h2>
              <button v-if="passengers.length > 1" class="auth-outline" type="button" @click="removePassenger(index)">
                {{ t('booking.removePassenger') }}
              </button>
            </div>
            <label class="booking-representative">
              <input v-model.number="representativePassengerIndex" type="radio" name="booking-representative" :value="index" />
              {{ t('booking.representative') }}
            </label>
            <div class="booking-fields">
              <label class="auth-field">
                {{ t('auth.name') }}
                <input v-model.trim="passenger.name" maxlength="50" required />
              </label>
              <label class="auth-field">
                {{ t('booking.birthDate') }}
                <input v-model="passenger.birthDate" type="date" :max="today" required />
              </label>
              <div class="auth-field">
                {{ t('booking.passengerFare') }}
                <UiDropdown
                  v-model="passenger.type"
                  :label="passengerTypes[passenger.type].label"
                  :options="passengerTypes"
                />
              </div>
            </div>
          </section>
          <div class="booking-collection-actions">
            <button class="auth-outline" type="button" :disabled="passengers.length >= 10" @click="addPassenger">
              {{ t('booking.addPassenger') }}
            </button>
          </div>
          <section v-for="(vehicle, index) in vehicles" :id="index === 0 ? 'booking-vehicle-lookup' : undefined"
            :key="index" class="booking-card booking-person-card">
            <div class="booking-card-heading">
              <h2>{{ t('booking.vehicle', { number: index + 1 }) }}</h2>
              <button class="auth-outline" type="button" @click="removeVehicle(index)">
                {{ t('booking.removeVehicle') }}
              </button>
            </div>
            <div class="booking-fields booking-vehicle-fields">
              <label class="auth-field">
                {{ t('mypage.plate') }}
                <input
                  v-model="vehicle.plate"
                  maxlength="20"
                  required
                  @input="scheduleVehicleLookup(vehicle)"
                  @keydown.enter.prevent="lookupVehicle(vehicle)"
                />
              </label>
              <button class="auth-outline" type="button" @click="lookupVehicle(vehicle)">
                {{ buttonText('lookupVehicle', 'booking.lookupVehicle') }}
              </button>
              <label class="auth-field">
                {{ t('booking.driver') }}
                <select v-model.number="vehicle.driver">
                  <option v-for="(passenger, number) in passengers" :key="number" :value="number">
                    {{ passenger.name || t('booking.passenger', { number: number + 1 }) }}
                  </option>
                </select>
              </label>
              <div v-if="vehicle.match" class="auth-field">
                {{ t('booking.vehicleFare') }}
                <UiDropdown
                  :model-value="vehicle.rate"
                  :label="vehicleRates[vehicle.rate].label"
                  :options="vehicleRates"
                  @update:model-value="vehicle.rate = $event; priceVehicle(vehicle)"
                />
              </div>
            </div>
            <p v-if="vehicle.status" role="status">{{ apiErrorMessage(vehicle.error, t(`booking.${vehicle.status}`)) }}</p>
            <p v-if="vehicle.match" class="booking-vehicle-result" role="status">
              {{ vehicle.match.model }} · {{ fareClassLabel(vehicle.match) }}
              <strong v-if="vehicle.fare !== null">{{ currency(vehicle.fare) }}</strong>
            </p>
          </section>
          <div class="booking-collection-actions">
            <button class="auth-outline" type="button" :disabled="vehicles.length >= bookingVehicleLimit" @click="addVehicle">
              {{ t('booking.addVehicle') }}
            </button>
            <small>{{ t('booking.vehicleLimit', { count: bookingVehicleLimit }) }}</small>
          </div>
          <div class="booking-actions">
            <button class="auth-outline" type="button" @click="moveTo(0)">{{ buttonText('back', 'auth.back') }}</button>
            <button class="auth-primary booking-button" type="submit">
              {{ buttonText('payment', 'booking.payment') }}
            </button>
          </div>
        </fieldset>
      </form>

      <section v-else-if="created" class="booking-card">
        <h2>{{ t('booking.reservationCreated') }}</h2>
        <p>{{ t('booking.createdNumber', { number: created.reservationNumber }) }}</p>
        <p>{{ t('booking.total') }} · {{ currency(created.totalAmount) }}</p>
        <p v-if="quote && created.totalAmount !== quote.total" class="notices-muted">{{ t('booking.quoteChanged') }}</p>
        <button class="auth-primary booking-button" type="button" :disabled="paymentPending" @click="beginPayment">
          {{ paymentPending ? t('booking.paymentOpening') : buttonText('payment', 'booking.payment') }}
        </button>
        <RouterLink class="auth-outline mypage-action" :to="bookingLookupRoute">
          {{ buttonText('lookupBooking', 'action.lookup') }}
        </RouterLink>
      </section>

      <template v-else-if="quote">
        <section class="booking-card">
          <h2>{{ t('booking.payment') }}</h2>
          <ul class="booking-summary">
            <li v-for="trip in trips" :key="trip.id">
              {{ portName(trip.from) }} → {{ portName(trip.to) }} · {{ trip.date }} {{ tripTime(trip.departure) }}
            </li>
          </ul>
          <dl class="booking-totals">
            <div>
              <dt>{{ t('booking.passengerFare') }}</dt>
              <dd>{{ currency(quote.passengers) }}</dd>
            </div>
            <div>
              <dt>{{ t('booking.vehicleFare') }}</dt>
              <dd>{{ currency(quote.vehicles) }}</dd>
            </div>
            <div>
              <dt>{{ t('booking.total') }}</dt>
              <dd>{{ currency(quote.total) }}</dd>
            </div>
          </dl>
          <div class="booking-actions">
            <button class="auth-outline" type="button" :disabled="pending || reservationUncertain" @click="moveTo(1)">
              {{ buttonText('back', 'auth.back') }}
            </button>
            <button class="auth-primary booking-button" type="button"
              :disabled="pending || reservationUncertain" @click="createReservation">
              {{ t(pending ? 'booking.reserving' : 'booking.payNow') }}
            </button>
          </div>
        </section>
      </template>
      <p v-if="status" class="booking-status" role="status">{{ apiErrorMessage(requestError, t(`booking.${status}`)) }}</p>
    </div>
    <dialog ref="waitDialog" class="booking-wait-dialog" aria-labelledby="booking-wait-title"
      aria-describedby="booking-wait-help" @cancel.prevent>
      <!-- 요청이 끝나면 자동으로 닫혀 다음 단계나 오류 안내를 보여준다. -->
      <span v-if="!verificationComplete" class="booking-wait-spinner" aria-hidden="true"></span>
      <h2 id="booking-wait-title" role="status" aria-live="polite">
        {{ verificationComplete ? t('booking.verificationComplete') : waitStage === 'reviewingFare' && verificationSteps.length
          ? t('booking.verificationTitle') : waitStage ? t(`booking.${waitStage}`) : '' }}
      </h2>
      <ol v-if="verificationSteps.length" class="booking-verification-list">
        <li v-for="item in verificationSteps" :key="item.key" :data-state="item.state">
          <span aria-hidden="true">{{ item.state === 'passed' ? '✓' : item.state === 'active' ? '◌' : '·' }}</span>
          <span>{{ t(`booking.verify_${item.key}`) }}</span>
          <small>{{ t(`booking.verifyState_${item.state}`) }}</small>
        </li>
      </ol>
      <p id="booking-wait-help">{{ verificationComplete ? t('booking.verificationHelp') : t('booking.waitHelp') }}</p>
      <button v-if="verificationComplete" class="auth-primary booking-verification-confirm" type="button"
        @click="acknowledgeVerification">{{ t('booking.verificationContinue') }}</button>
    </dialog>
    <dialog ref="placementDialog" class="mypage-dialog" aria-labelledby="placement-notice-title" @close="focusVehicleLookup">
      <h2 id="placement-notice-title">{{ t('booking.payment') }}</h2>
      <p>{{ placementNotice ? t(`booking.${placementNotice}`) : '' }}</p>
      <form method="dialog">
        <!-- 버튼 카탈로그가 없을 때도 등록된 다국어 확인 문구를 사용한다. -->
        <button class="auth-primary" type="submit">{{ buttonText('confirm', 'errors.confirm') }}</button>
      </form>
    </dialog>
  </section>
</template>

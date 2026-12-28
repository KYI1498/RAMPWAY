<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { getIncheonRecognitionVoyages } from '../../services/adminPlateLogs'
import { listVehicleModels, listVesselFares } from '../../services/catalogs'
import { getVoyageDetails } from '../../services/voyageDetails'
import { createFieldOnsite, quoteFieldOnsite, listFieldOnsite } from '../../services/fieldOnsiteReservations'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import { adminError } from '../../services/adminData'

const route = useRoute()
const date = ref(/^\d{4}-\d{2}-\d{2}$/.test(String(route.query.date ?? '')) ? String(route.query.date)
  : new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date()))
const voyages = ref([])
const voyageId = ref('')
const voyage = ref(null)
const leaveId = ref('')
const models = ref([])
const modelId = ref('')
const plate = ref(String(route.query.plate ?? ''))
const weight = ref('')
const name = ref('')
const phone = ref('')
const email = ref('')
const birth = ref('')
const passengerType = ref('ADULT')
const fares = ref([])
const passengerFare = ref('')
const vehicleFare = ref('')
const quote = ref(null)
const busy = ref(false)
const error = ref('')
const result = ref(null)
const registrations = ref({ content: [], page: 0, totalPages: 0, totalElements: 0 })
const listError = ref('')
let requestKey = ''
let initial = true

async function loadRegistrations(page = 0) {
  listError.value = ''
  try { registrations.value = await listFieldOnsite(page) }
  catch (e) { listError.value = adminError(e) }
}

void loadRegistrations()

const boarding = computed(() => voyages.value.find(row => String(row.voyageId) === String(voyageId.value)))
const destinations = computed(() => {
  const start = voyage.value?.stops?.find(stop => Number(stop.id) === Number(boarding.value?.stopId))
  return start ? voyage.value.stops.filter(stop => stop.stopOrder > start.stopOrder && stop.alightingAllowed) : []
})
const model = computed(() => models.value.find(item => String(item.id) === String(modelId.value)))
const passengerFares = computed(() => fares.value.filter(f => f.fareType === 'PASSENGER' && f.category === passengerType.value))
const vehicleFares = computed(() => fares.value.filter(f => f.fareType === 'VEHICLE' && f.category === model.value?.vehicleType))

async function allPages(fetchPage) {
  const first = await fetchPage(0)
  const rows = [...(first.content ?? [])]
  for (let page = 1; page < first.totalPages; page++) rows.push(...((await fetchPage(page)).content ?? []))
  return rows
}

watch(date, async (value, _, cleanup) => {
  const controller = new AbortController()
  cleanup(() => controller.abort())
  voyages.value = []
  voyageId.value = ''
  try {
    const rows = await getIncheonRecognitionVoyages(value, controller.signal)
    if (controller.signal.aborted) return
    voyages.value = rows
    voyageId.value = String(rows.find(row => initial && String(row.voyageId) === String(route.query.voyageId))?.voyageId ?? rows[0]?.voyageId ?? '')
    initial = false
  } catch (e) { if (!controller.signal.aborted) error.value = adminError(e) }
}, { immediate: true })

watch(voyageId, async (id, _, cleanup) => {
  const controller = new AbortController()
  cleanup(() => controller.abort())
  voyage.value = null
  leaveId.value = ''
  if (!id) return
  try {
    const data = await getVoyageDetails({ id, signal: controller.signal })
    if (!controller.signal.aborted) voyage.value = data
  } catch (e) { if (!controller.signal.aborted) error.value = adminError(e) }
})

void allPages(page => listVehicleModels(page)).then(rows => { models.value = rows }).catch(e => { error.value = adminError(e) })

watch(() => [voyage.value?.vesselId, boarding.value?.stopId, leaveId.value], async (_, __, cleanup) => {
  const controller = new AbortController()
  cleanup(() => controller.abort())
  fares.value = []
  passengerFare.value = ''
  vehicleFare.value = ''
  const from = voyage.value?.stops?.find(stop => stop.id === boarding.value?.stopId)
  const to = destinations.value.find(stop => String(stop.id) === String(leaveId.value))
  if (!from || !to) return
  try {
    const rows = await allPages(page => listVesselFares({ vesselId: voyage.value.vesselId,
      departurePortId: from.portId, arrivalPortId: to.portId, date: date.value, page }, controller.signal))
    if (!controller.signal.aborted) fares.value = rows
  } catch (e) { if (!controller.signal.aborted) error.value = adminError(e) }
})

watch(() => [plate.value, modelId.value, weight.value, name.value, phone.value, email.value,
  birth.value, passengerType.value, passengerFare.value, vehicleFare.value, voyageId.value, leaveId.value], () => {
  quote.value = null
  result.value = null
  requestKey = ''
}, { flush: 'sync' })
watch(model, value => {
  weight.value = value?.curbWeightKg ?? ''
  vehicleFare.value = ''
})
watch(passengerType, () => { passengerFare.value = '' })

function payload() {
  return { voyageId: Number(voyageId.value), boardingStopId: Number(boarding.value?.stopId),
    disembarkingStopId: Number(leaveId.value), bookerName: name.value.trim(), bookerPhone: phone.value.trim(),
    bookerEmail: email.value.trim(), passengers: [{ name: name.value.trim(), birthDate: birth.value,
      passengerType: passengerType.value, fareId: Number(passengerFare.value) }],
    vehicles: [{ plateNumber: plate.value.trim(), vehicleModelId: Number(modelId.value), registeredVehicleId: null,
      driverPassengerIndex: 0, fareId: Number(vehicleFare.value), declaredWeightKg: Number(weight.value) }] }
}

async function check() {
  busy.value = true
  error.value = ''
  quote.value = null
  try {
    quote.value = await quoteFieldOnsite(payload())
    requestKey = crypto.randomUUID()
  } catch (e) { error.value = adminError(e) }
  finally { busy.value = false }
}

async function submit() {
  if (!quote.value || !requestKey || busy.value) return
  busy.value = true
  error.value = ''
  try {
    result.value = await createFieldOnsite({ ...payload(), expectedTotalAmount: quote.value.totalAmount }, requestKey)
    quote.value = null
    void loadRegistrations()
  } catch (e) { error.value = adminError(e) }
  finally { busy.value = false }
}
</script>

<template>
  <section class="admin-panel onsite-form">
    <h2>현장 등록 차량</h2>
    <p>담당 인천 기항지에서 미예약 차량의 신규 예약을 접수합니다. 번호판과 운임을 확인해 주세요.</p>
    <form class="onsite-registration-form" @submit.prevent="check">
      <!-- 운항 정보를 먼저 선택하면 하선 기항지와 운임이 연결된다. -->
      <fieldset class="onsite-form-group">
        <legend><span>01</span> 운항 정보</legend>
        <div class="onsite-fields">
      <label>운항일 <input v-model="date" type="date" required :disabled="busy"></label>
      <label>담당 항차
        <select v-model="voyageId" required :disabled="busy">
          <option value="">항차 선택</option>
          <option v-for="row in voyages" :key="row.voyageId" :value="String(row.voyageId)">{{ row.voyageNumber }} · {{ row.vesselName }}</option>
        </select>
      </label>
      <label>하선 기항지
        <select v-model="leaveId" required :disabled="busy">
          <option value="">기항지 선택</option>
          <option v-for="stop in destinations" :key="stop.id" :value="String(stop.id)">{{ stop.portName }}</option>
        </select>
      </label>
        </div>
      </fieldset>
      <!-- 차량 정보와 신고 중량을 한 영역에서 확인한다. -->
      <fieldset class="onsite-form-group">
        <legend><span>02</span> 차량 정보</legend>
        <div class="onsite-fields">
      <label>차량번호 <input v-model.trim="plate" required maxlength="30" :disabled="busy"></label>
      <label>차량 모델
        <select v-model="modelId" required :disabled="busy">
          <option value="">모델 선택</option>
          <option v-for="item in models" :key="item.id" :value="String(item.id)">{{ item.manufacturer }} {{ item.modelName }}</option>
        </select>
      </label>
      <label>신고 중량 (kg) <input v-model="weight" type="number" min="0.001" step="0.001" required :disabled="busy"></label>
        </div>
      </fieldset>
      <!-- 예약자와 운임 정보를 함께 확인한 뒤 견적을 요청한다. -->
      <fieldset class="onsite-form-group">
        <legend><span>03</span> 예약자·운임</legend>
        <div class="onsite-fields">
      <label>예약자·운전자 이름 <input v-model.trim="name" required maxlength="50" :disabled="busy"></label>
      <label>연락처 <input v-model.trim="phone" type="tel" required maxlength="20" :disabled="busy"></label>
      <label>이메일 <input v-model.trim="email" type="email" required maxlength="255" :disabled="busy"></label>
      <label>생년월일 <input v-model="birth" type="date" required :disabled="busy"></label>
      <label>여객 구분
        <select v-model="passengerType" :disabled="busy">
          <option value="ADULT">일반 성인</option><option value="SENIOR">경로</option>
          <option value="CHILD">소아</option><option value="INFANT">유아</option>
        </select>
      </label>
      <label>여객 운임
        <select v-model="passengerFare" required :disabled="busy">
          <option value="">운임 선택</option>
          <option v-for="fare in passengerFares" :key="fare.id" :value="String(fare.id)">{{ fare.amount.toLocaleString('ko-KR') }}원</option>
        </select>
      </label>
      <label>차량 운임
        <select v-model="vehicleFare" required :disabled="busy">
          <option value="">운임 선택</option>
          <option v-for="fare in vehicleFares" :key="fare.id" :value="String(fare.id)">{{ fare.amount.toLocaleString('ko-KR') }}원</option>
        </select>
      </label>
        </div>
      </fieldset>
      <div class="onsite-form-actions">
        <button type="submit" class="admin-action" :disabled="busy || !boarding || !!result">{{ busy ? '확인 중' : '수용량·운임 확인' }}</button>
      </div>
    </form>
    <p v-if="error" role="alert">{{ error }}</p>
    <div v-if="quote" class="admin-row-actions">
      <strong>총 {{ quote.totalAmount.toLocaleString('ko-KR') }}원</strong>
      <button type="button" class="admin-action" :disabled="busy" @click="submit">현장 등록</button>
    </div>
    <p v-if="result" role="status">등록 완료 · {{ result.reservationNumber }} · {{ result.status === 'PENDING' ? '결제 대기' : result.status }}</p>
    <button v-if="result" type="button" class="admin-outline" @click="result = null; plate = ''; name = ''; phone = ''; email = ''; birth = ''">새 차량 등록</button>
  </section>
  <section class="admin-panel onsite-form">
    <h2>담당 기항지 현장 등록 내역 · {{ registrations.totalElements }}건</h2>
    <p v-if="listError" role="alert">{{ listError }}</p>
    <p v-else-if="!registrations.content.length">현장 등록 내역이 없습니다.</p>
    <div v-else class="admin-table-scroll">
      <table>
        <thead><tr><th>예약번호</th><th>예약자</th><th>상태</th><th>등록일</th></tr></thead>
        <tbody><tr v-for="row in registrations.content" :key="row.id">
          <td>{{ row.reservationNumber }}</td><td>{{ row.bookerName }}</td><td>{{ row.status }}</td><td>{{ row.createdAt?.slice(0, 10) }}</td>
        </tr></tbody>
      </table>
    </div>
    <PaginationBar v-if="registrations.totalPages > 1" :page="registrations.page" :total-pages="registrations.totalPages"
      :first="registrations.page === 0" :last="registrations.page + 1 >= registrations.totalPages" @change-page="loadRegistrations" />
  </section>
</template>

<style scoped src="../../styles/pages/admin/field-onsite-reservation.css"></style>

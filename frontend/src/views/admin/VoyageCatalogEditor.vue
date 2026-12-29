<script setup>
// 1. 선박과 기항지 순서를 선택해 항차를 등록한다.
import { onMounted, ref } from 'vue'
import { adminError, adminList, adminRequest } from '../../services/adminData'

const ships = ref([]), ports = ref([]), busy = ref(false), error = ref(''), message = ref('')
const savedId = ref(null)
const form = ref({ vesselId: '', voyageNumber: '', operationDate: '' })
const makeStop = () => ({ portId: '', arrival: '', departure: '', boardingAllowed: true, alightingAllowed: true })
const stops = ref([makeStop(), makeStop()])
const instant = value => value ? new Date(value + '+09:00').toISOString() : null
function reset() {
  savedId.value = null
  form.value = { vesselId: '', voyageNumber: '', operationDate: '' }
  stops.value = [makeStop(), makeStop()]
  error.value = ''; message.value = ''
}
onMounted(async () => {
  try {
    const [v, p] = await Promise.all([adminList('/vessels'), adminList('/ports')])
    ships.value = v; ports.value = p
  } catch (e) { error.value = adminError(e) }
})
async function submit() {
  if (busy.value) return
  error.value = ''; message.value = ''
  try {
    const first = stops.value[0], last = stops.value.at(-1)
    if (!first.departure || !last.arrival || stops.value.some(s => !s.portId))
      throw new Error('첫 기항지 출항, 마지막 기항지 도착 및 모든 기항지를 입력해 주세요.')
    let previous = null
    for (const s of stops.value) {
      for (const time of [s.arrival, s.departure].filter(Boolean)) {
        if (previous && time < previous) throw new Error('기항지 시각을 운항 순서대로 입력해 주세요.')
        previous = time
      }
    }
    if (first.departure.slice(0, 10) !== form.value.operationDate)
      throw new Error('운항 날짜와 첫 출항 날짜를 맞춰 주세요.')
    busy.value = true
    if (!savedId.value) {
      const result = await adminRequest('post', '/voyages', { data: {
        vesselId: Number(form.value.vesselId), voyageNumber: form.value.voyageNumber.trim(),
        operationDate: form.value.operationDate, scheduledDepartureAt: instant(first.departure),
        scheduledArrivalAt: instant(last.arrival),
      } })
      savedId.value = result.id
    } else {
      // 기항지 등록 재시도 중 시각이 바뀌면 항차 시각도 함께 맞춘다.
      await adminRequest('patch', '/voyages/' + savedId.value, { data: {
        scheduledDepartureAt: instant(first.departure), scheduledArrivalAt: instant(last.arrival),
      } })
    }
    // 2. 항차가 저장된 뒤 기항지와 인접 구간을 한 번에 구성한다.
    await adminRequest('put', '/voyages/' + savedId.value + '/stops', { data: stops.value.map(s => ({
      portId: Number(s.portId), boardingAllowed: s.boardingAllowed, alightingAllowed: s.alightingAllowed,
      scheduledArrivalAt: instant(s.arrival), scheduledDepartureAt: instant(s.departure),
    })) })
    message.value = '항차와 기항지·구간 등록이 완료되었습니다. 항차 ID ' + savedId.value
  } catch (e) {
    error.value = adminError(e) + (savedId.value ? ' 항차는 생성되었습니다. 기항지 등록을 다시 시도해 주세요.' : '')
  } finally { busy.value = false }
}
</script>

<template>
  <section class="admin-panel catalog-editor">
    <h2>노선·운항 일정 등록</h2>
    <p>항차의 기항지 순서와 시각으로 노선 및 인접 운항 구간을 구성합니다. 시각은 한국 시간입니다.</p>
    <p v-if="error" role="alert">{{ error }}</p><p v-if="message" role="status">{{ message }}</p>
    <form @submit.prevent="submit">
      <fieldset :disabled="busy || !!savedId" class="catalog-fields">
        <label>선박 <select v-model="form.vesselId" class="rw-select" required><option disabled value="">선택</option>
          <option v-for="v in ships" :key="v.id" :value="v.id">{{ v.name }}</option></select></label>
        <label>항차명 <input v-model.trim="form.voyageNumber" class="rw-select" required maxlength="50"></label>
        <label>운항 날짜 <input v-model="form.operationDate" class="rw-select" type="date" required></label>
      </fieldset>
      <div v-for="(s, i) in stops" :key="i" class="catalog-stop">
        <strong>{{ i + 1 }}번째 기항지</strong>
        <label>항구 <select v-model="s.portId" class="rw-select" required><option disabled value="">선택</option>
          <option v-for="p in ports" :key="p.id" :value="p.id">{{ p.name }}</option></select></label>
        <label>도착 <input v-model="s.arrival" type="datetime-local" class="rw-select" :required="i === stops.length - 1"></label>
        <label>출항 <input v-model="s.departure" type="datetime-local" class="rw-select" :required="i === 0"></label>
        <label><input v-model="s.boardingAllowed" type="checkbox"> 승선 허용</label>
        <label><input v-model="s.alightingAllowed" type="checkbox"> 하선 허용</label>
        <button v-if="stops.length > 2 && !savedId" type="button" class="admin-outline" @click="stops.splice(i, 1)">삭제</button>
      </div>
      <div class="catalog-actions">
        <button v-if="!savedId" type="button" class="admin-outline" @click="stops.push(makeStop())">기항지 추가</button>
        <button v-if="!message" class="admin-action" :disabled="busy">{{ busy ? '등록 중' : '등록하기' }}</button>
        <button v-if="savedId" type="button" class="admin-outline" @click="reset">새 항차 작성</button>
      </div>
    </form>
  </section>
</template>

<style scoped>
.catalog-editor { display: grid; gap: 1rem; }
.catalog-fields, .catalog-stop, .catalog-actions { display: flex; flex-wrap: wrap; gap: .75rem; align-items: end; }
.catalog-fields { border: 0; padding: 0; }
.catalog-stop { border: 1px solid var(--border-color, #d4dfeb); border-radius: .7rem; padding: 1rem; margin: .8rem 0; }
.catalog-stop strong { flex-basis: 100%; }
label { display: grid; gap: .3rem; }
</style>

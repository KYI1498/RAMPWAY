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
    <header class="catalog-heading">
      <h2>운항 일정 입력</h2>
      <p>선박과 항차를 선택하고 기항지별 도착·출항 시각을 입력해 주세요. 모든 시각은 한국 시간입니다.</p>
    </header>
    <p v-if="error" class="catalog-error" role="alert">{{ error }}</p>
    <p v-if="message" class="catalog-success" role="status">{{ message }}</p>
    <form @submit.prevent="submit">
      <fieldset :disabled="busy || !!savedId" class="catalog-fields">
        <legend>기본 정보</legend>
        <label>선박 <select v-model="form.vesselId" class="rw-select" required><option disabled value="">선택</option>
          <option v-for="v in ships" :key="v.id" :value="v.id">{{ v.name }}</option></select></label>
        <label>항차명 <input v-model.trim="form.voyageNumber" class="rw-select" required maxlength="50"></label>
        <label>운항 날짜 <input v-model="form.operationDate" class="rw-select" type="date" required></label>
      </fieldset>
      <div v-for="(s, i) in stops" :key="i" class="catalog-stop">
        <div class="stop-heading">
          <span class="stop-number">{{ i + 1 }}</span>
          <strong>{{ i === 0 ? '출발 기항지' : i === stops.length - 1 ? '마지막 기항지' : '경유 기항지' }}</strong>
        </div>
        <div class="stop-fields">
        <label>항구 <select v-model="s.portId" class="rw-select" required><option disabled value="">선택</option>
          <option v-for="p in ports" :key="p.id" :value="p.id">{{ p.name }}</option></select></label>
        <label>도착 <input v-model="s.arrival" type="datetime-local" class="rw-select" :required="i === stops.length - 1"></label>
        <label>출항 <input v-model="s.departure" type="datetime-local" class="rw-select" :required="i === 0"></label>
        <div class="stop-options">
          <label><input v-model="s.boardingAllowed" type="checkbox"> 승선 허용</label>
          <label><input v-model="s.alightingAllowed" type="checkbox"> 하선 허용</label>
        </div>
        <button v-if="stops.length > 2 && !savedId" type="button" class="admin-outline" @click="stops.splice(i, 1)">삭제</button>
        </div>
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
/* 1. 관리자 공통 색상과 간격을 사용해 입력 영역을 구분한다. */
.catalog-editor { display: grid; gap: 1rem; }
.catalog-heading h2 { margin: 0 0 .4rem; }
.catalog-heading p { margin: 0; color: rgb(var(--v-theme-on-surface)); opacity: .72; line-height: 1.6; }
.catalog-editor form { display: grid; gap: 1rem; min-width: 0; }
.catalog-fields { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: .9rem; border: 0; padding: 0; margin: 0; min-width: 0; }
.catalog-fields legend { font-weight: 700; margin-bottom: .65rem; }
.catalog-editor label { display: grid; gap: .4rem; min-width: 0; font-size: .9rem; font-weight: 600; }
.catalog-editor :is(input:not([type="checkbox"]), select) {
  width: 100%; min-width: 0; min-height: 44px; padding: .5rem .7rem;
  border: 1px solid rgb(var(--v-theme-border, 205 216 230)); border-radius: 8px;
  background: rgb(var(--v-theme-surface)); color: rgb(var(--v-theme-on-surface));
  font: inherit; font-weight: 400; box-sizing: border-box;
}
.catalog-editor :is(input, select):focus-visible { outline: 2px solid #2878ed; outline-offset: 2px; }
.catalog-stop { border: 1px solid rgb(var(--v-theme-border, 205 216 230)); border-radius: 12px; padding: 1rem; }
.stop-heading { display: flex; align-items: center; gap: .6rem; margin-bottom: .9rem; }
.stop-number { display: grid; place-items: center; width: 28px; height: 28px; border-radius: 50%; background: #1465dd; color: white; font-weight: 700; }
.stop-fields { display: grid; grid-template-columns: minmax(120px, 1fr) repeat(2, minmax(165px, 1.3fr)) auto; gap: .8rem; align-items: end; }
.stop-options { display: flex; flex-wrap: wrap; align-items: center; gap: .7rem; min-height: 44px; }
.stop-options label { display: inline-flex; align-items: center; gap: .35rem; white-space: nowrap; }
.stop-options input { width: 17px; height: 17px; accent-color: #1465dd; }
.catalog-actions { display: flex; flex-wrap: wrap; gap: .6rem; padding-top: .25rem; }
.catalog-error, .catalog-success { padding: .7rem; border-radius: 8px; }
.catalog-error { color: #b42318; background: #fff1f0; }
.catalog-success { color: #17613d; background: #e7f6ed; }
/* 2. 좁은 화면에서도 날짜 입력과 허용 옵션이 겹치지 않게 줄을 바꾼다. */
@media (max-width: 1100px) {
  .stop-fields { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 600px) {
  .catalog-fields, .stop-fields { grid-template-columns: minmax(0, 1fr); }
  .catalog-actions > button { flex: 1; }
}
</style>

<script setup>
import { ref, watch } from 'vue'
import { http } from '../../services/http'
import { adminRequest, adminList, adminError } from '../../services/adminData'
import { koreaDate, koreaTime } from './operationDateTime'

const props = defineProps({ memberId: { type: [String, Number], required: true } })
const date = ref(koreaDate())
const voyages = ref([])
const voyage = ref('')
const stops = ref([])
const selected = ref([])
const assignments = ref([])
const busy = ref(false)
const message = ref('')
let request = 0

// 선택 날짜의 실제 항차와 선택 계정의 활성 배정을 조회한다.
watch(() => [props.memberId, date.value], async () => {
  const ticket = ++request
  voyage.value = ''; voyages.value = []; stops.value = []; selected.value = []; message.value = ''
  if (!date.value) return
  busy.value = true
  try {
    const rows = []
    let page = 0, pages = 1
    while (page < pages) {
      const { data } = await http.get('/voyages/status', { params: { date: date.value, page } })
      rows.push(...data.content); pages = data.totalPages; page++
      if (ticket !== request) return
    }
    const saved = await adminList('/stop-assignments', { memberId: props.memberId, active: true })
    if (ticket !== request) return
    voyages.value = rows; assignments.value = saved
  } catch (error) {
    if (ticket === request) message.value = adminError(error, '항차와 배정 정보를 불러오지 못했습니다.')
  } finally { if (ticket === request) busy.value = false }
}, { immediate: true })

watch(voyage, async id => {
  stops.value = []; selected.value = []
  if (!id) return
  busy.value = true
  try {
    const { data } = await http.get(`/voyages/${id}`)
    if (String(voyage.value) === String(id)) stops.value = data.stops ?? []
  } catch (error) { message.value = adminError(error, '기항지를 불러오지 못했습니다.') }
  finally { busy.value = false }
})
const assigned = id => assignments.value.some(a => String(a.targetId ?? a.voyageStopId) === String(id))
async function save() {
  if (!selected.value.length || busy.value) return
  busy.value = true; message.value = ''
  try {
    for (const id of selected.value) {
      await adminRequest('post', '/stop-assignments', { data: { memberId: Number(props.memberId), voyageStopId: Number(id) } })
    }
    message.value = '선택한 기항지를 배정했습니다.'
  } catch (error) { message.value = adminError(error, '배정하지 못했습니다. 현재 배정 상태를 확인해 주세요.') }
  finally {
    try { assignments.value = await adminList('/stop-assignments', { memberId: props.memberId, active: true }) }
    catch { message.value += ' 배정 목록을 다시 조회해 주세요.' }
    selected.value = []; busy.value = false
  }
}
</script>

<template>
  <section class="stop-assignment-panel">
    <h3>현장 기항지 담당 배정</h3>
    <p>항차별로 이 계정이 처리할 기항지를 선택하세요. 배정된 기항지만 차량을 처리할 수 있습니다.</p>
    <label>운항일 <input v-model="date" type="date" :disabled="busy"></label>
    <label>항차
      <select v-model="voyage" :disabled="busy">
        <option value="">항차 선택</option>
        <option v-for="v in voyages" :key="v.voyageId" :value="String(v.voyageId)">
          {{ v.vesselName }} · {{ koreaTime(v.departureAt) }} · {{ v.voyageNumber }}
        </option>
      </select>
    </label>
    <fieldset v-if="stops.length" :disabled="busy">
      <legend>기항지</legend>
      <label v-for="s in stops" :key="s.id">
        <input v-model="selected" type="checkbox" :value="s.id" :disabled="assigned(s.id)">
        {{ s.stopOrder }}. {{ s.portName }} {{ assigned(s.id) ? '· 배정됨' : '' }}
      </label>
    </fieldset>
    <button type="button" class="admin-action" :disabled="busy || !selected.length" @click="save">선택 기항지 배정</button>
    <p v-if="message" role="status">{{ message }}</p>
  </section>
</template>

<style scoped>
.stop-assignment-panel { display: grid; gap: 12px; margin: 18px 0; }
label { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
select, input[type=date] { border: 1px solid #b8c9dc; border-radius: 7px; padding: 8px; color: inherit; background: var(--surface, #fff); max-width: 100%; }
fieldset { display: flex; flex-wrap: wrap; gap: 12px; border: 1px solid #b8c9dc; border-radius: 8px; }
</style>

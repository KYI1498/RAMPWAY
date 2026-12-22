<script setup>
import { onMounted, ref } from 'vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import { adminError } from '../../services/adminData'
import { getAdminVessel, listAdminVessels, parseOptionalDepth, saveAdminVessel } from '../../services/adminVessels'

const rows = ref([])
const selected = ref(null)
const form = ref(null)
const editing = ref(false)
const busy = ref(false)
const error = ref('')
const notice = ref('')
const page = ref(0)
const pages = ref(0)
const fields = [
  ['vesselCode', '선박 코드', 'text', true], ['name', '선박명', 'text', true],
  ['vesselType', '선박 유형', 'text', true], ['registrationNumber', '등록번호', 'text'],
  ['operatorName', '운영사', 'text'], ['lengthMm', '선체 길이 (mm)', 'integer', true],
  ['widthMm', '선체 너비 (mm)', 'integer', true], ['depthMm', '선체 깊이 (mm)', 'depth'],
  ['grossTonnage', '총톤수', 'number'], ['maxPassengers', '최대 여객 수', 'integer', true],
  ['maxVehicles', '최대 차량 수', 'integer', true], ['maxVehicleWeightKg', '최대 차량 중량 (kg)', 'number', true],
  ['maxTotalLoadKg', '최대 적재 중량 (kg)', 'number', true],
]
const emptyForm = () => Object.fromEntries([...fields.map(([key]) => [key, '']), ['status', 'ACTIVE']])
const statuses = [{ value: 'ACTIVE', label: '운항 가능' }, { value: 'MAINTENANCE', label: '정비 중' }, { value: 'INACTIVE', label: '운항 중지' }]
const statusLabel = value => statuses.find(item => item.value === value)?.label ?? value
const formatMm = value => value == null ? '미등록' : Number(value).toLocaleString('ko-KR') + ' mm'
const display = value => value == null || value === '' ? '미등록' : String(value)
async function load(next = 0) {
  busy.value = true
  error.value = ''
  try {
    const data = await listAdminVessels(next)
    rows.value = data.content ?? []
    pages.value = data.totalPages ?? 0
    page.value = next
  } catch (e) { error.value = adminError(e) }
  finally { busy.value = false }
}
async function select(id) {
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    selected.value = await getAdminVessel(id)
    editing.value = false
  } catch (e) { error.value = adminError(e) }
  finally { busy.value = false }
}
function edit(create = false) {
  if (create) selected.value = null
  form.value = create ? emptyForm() : Object.fromEntries([
    ...fields.map(([key]) => [key, selected.value?.[key] ?? '']),
    ['status', selected.value?.status ?? 'ACTIVE'],
  ])
  editing.value = true
  error.value = ''
  notice.value = ''
}
async function save() {
  if (busy.value) return
  error.value = ''
  try {
    const body = {}
    for (const [key, , type, required] of fields) {
      const raw = form.value[key]
      let value = raw === '' || raw == null ? null : raw
      if (type === 'depth') value = parseOptionalDepth(raw)
      else if (type === 'integer' || type === 'number') {
        value = value == null ? null : Number(value)
        if (value != null && (!Number.isFinite(value) || value <= 0 || (type === 'integer' && !Number.isSafeInteger(value)))) {
          throw new Error('제원과 수용량은 양수로 입력해 주세요.')
        }
      } else if (typeof value === 'string') value = value.trim() || null
      if (required && value == null) throw new Error('필수 항목을 입력해 주세요.')
      if (!selected.value || (selected.value[key] ?? null) !== value) body[key] = value
    }
    if (!selected.value || selected.value.status !== form.value.status) body.status = form.value.status
    if (!Object.keys(body).length) { editing.value = false; return }
    busy.value = true
    selected.value = await saveAdminVessel(selected.value?.id, body)
    editing.value = false
    notice.value = '선박 정보를 저장했습니다.'
    await load(page.value)
  } catch (e) { error.value = adminError(e) }
  finally { busy.value = false }
}
onMounted(() => load())
</script>

<template>
  <div class="admin-section-grid" :class="{ 'admin-with-detail': editing || selected }">
    <section class="admin-panel">
      <div class="admin-panel-heading">
        <h2>선박 목록</h2>
        <button class="admin-action" :disabled="busy" @click="edit(true)">선박 등록</button>
      </div>
      <div class="admin-table-scroll">
        <table>
          <thead><tr><th>선박 코드</th><th>선박명</th><th>선체 길이</th><th>선체 너비</th><th>선체 깊이</th><th>상태</th></tr></thead>
          <tbody>
            <tr v-for="row in rows" :key="row.id" :class="{ 'admin-selected': selected?.id === row.id }">
              <td><button class="admin-row-button" :disabled="busy" @click="select(row.id)">{{ row.vesselCode }}</button></td>
              <td>{{ row.name }}</td><td>{{ formatMm(row.lengthMm) }}</td><td>{{ formatMm(row.widthMm) }}</td>
              <td>{{ formatMm(row.depthMm) }}</td><td><span class="admin-pill" :class="row.status === 'ACTIVE' ? 'green' : 'amber'">{{ statusLabel(row.status) }}</span></td>
            </tr>
            <tr v-if="!rows.length"><td colspan="6">{{ busy ? '조회 중입니다.' : '등록된 선박이 없습니다.' }}</td></tr>
          </tbody>
        </table>
      </div>
      <PaginationBar v-if="pages > 1" :page="page" :total-pages="pages" :first="page === 0"
        :last="page + 1 >= pages" @change-page="load" />
    </section>
    <p v-if="error" class="admin-panel" role="alert">{{ error }}</p>
    <p v-if="notice" class="admin-panel" role="status">{{ notice }}</p>
    <section v-if="editing" class="admin-panel">
      <h2>{{ selected ? '선박 수정' : '선박 등록' }}</h2>
      <form @submit.prevent="save">
        <div class="vessel-form-grid">
          <label v-for="[key, label, type, required] in fields" :key="key">
            {{ label }}{{ required ? ' *' : '' }}
            <input v-model="form[key]" :type="type === 'integer' || type === 'number' ? 'number' : 'text'"
              :inputmode="type === 'depth' ? 'numeric' : undefined"
              :min="type === 'integer' || type === 'number' ? 1 : undefined"
              :step="type === 'number' ? 'any' : type === 'integer' ? 1 : undefined" :required="!!required" />
          </label>
          <label>상태
            <UiDropdown v-model="form.status" :label="statusLabel(form.status)" :options="statuses" />
          </label>
        </div>
        <div class="admin-row-actions vessel-form-actions">
          <button class="admin-action" :disabled="busy">저장</button>
          <button class="admin-outline" type="button" :disabled="busy" @click="editing = false">취소</button>
        </div>
      </form>
    </section>
    <section v-else-if="selected" class="admin-panel">
      <div class="admin-panel-heading"><h2>선박 상세 · {{ selected.name }}</h2>
        <button class="admin-outline" :disabled="busy" @click="edit()">수정</button>
      </div>
      <dl class="vessel-form-grid">
        <div v-for="[key, label] in fields" :key="key"><dt>{{ label }}</dt>
          <dd>{{ ['lengthMm', 'widthMm', 'depthMm'].includes(key) ? formatMm(selected[key]) : display(selected[key]) }}</dd></div>
      </dl>
    </section>
  </div>
</template>

<style scoped>
.vessel-form-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(220px, 100%), 1fr)); gap: 16px; }
.vessel-form-grid label { display: grid; gap: 6px; font-weight: 600; }
.vessel-form-grid input, .vessel-form-grid select { min-height: 44px; border: 1px solid var(--admin-border, #aabbd0); border-radius: 8px; padding: 8px 12px; color: inherit; background: var(--admin-surface, transparent); }
.vessel-form-grid dd { margin: 4px 0 0; font-weight: 600; }
.vessel-form-actions { margin-top: 20px; }
</style>

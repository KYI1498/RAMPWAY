<script setup>
import { onMounted, onBeforeUnmount, ref } from 'vue'
import { listBoardingStops } from '../../services/boardingCalls'
import BoardingCallPanel from './BoardingCallPanel.vue'
import { TtsService } from '../../services/ttsService'

const emit = defineEmits(['boarded'])
const stops = ref([])
const selectedStop = ref(null)
const error = ref('')
const loading = ref(false)
let mounted = true
const voiceNotice = ref('')
const voice = new TtsService({ onError: message => { voiceNotice.value = message } })

function testVoice() {
  voiceNotice.value = ''
  voice.setMuted(false)
  voice.enqueue('승선 안내 음성 테스트입니다. 안내된 차량은 승선해 주세요.')
}

async function loadStops() {
  if (loading.value) return
  loading.value = true
  error.value = ''
  try {
    const data = await listBoardingStops()
    if (!mounted) return
    stops.value = Array.isArray(data) ? data : []
    if (!stops.value.some(stop => stop.stopId === selectedStop.value)) selectedStop.value = stops.value[0]?.stopId ?? null
  } catch (e) {
    if (mounted) error.value = e.response?.status === 403 ? '담당 선박 및 관리자 권한을 확인해 주세요.'
      : e.response?.status === 404 ? '승선 호출 API가 활성화되어 있는지 확인해 주세요.'
      : e.response?.data?.detail ?? (e.response ? '승선 호출 기항지를 조회하지 못했습니다.' : '백엔드에 연결할 수 없습니다.')
  } finally { if (mounted) loading.value = false }
}
onMounted(loadStops)
onBeforeUnmount(() => { mounted = false; voice.stop() })
</script>

<template>
  <section class="boarding-workspace">
    <div class="boarding-workspace-filters">
      <label>승선 호출 항차
        <select v-model="selectedStop" class="rw-select" :disabled="loading || !stops.length">
          <option v-if="!stops.length" :value="null">{{ loading ? '조회 중' : '승선 중인 기항지 없음' }}</option>
          <option v-for="stop in stops" :key="stop.stopId" :value="stop.stopId">{{ stop.vesselName }} · 항차 {{ stop.voyageId }}</option>
        </select>
      </label>
      <button type="button" class="admin-outline" :disabled="loading" @click="loadStops">항차 새로고침</button>
      <button type="button" class="admin-outline" @click="testVoice">음성 테스트</button>
    </div>
    <p v-if="error" class="boarding-workspace-message" role="alert">{{ error }}</p>
    <p v-if="voiceNotice" class="boarding-workspace-message" role="alert">{{ voiceNotice }}</p>
    <p v-else-if="!loading && !error && !stops.length" class="boarding-workspace-message" role="status">현재 담당 선박에 승선 중인 기항지가 없습니다.</p>
    <BoardingCallPanel v-if="selectedStop" :key="selectedStop" :stop-id="selectedStop" @boarded="emit('boarded')" />
  </section>
</template>

<style scoped src="../../styles/pages/admin/boarding-call.css"></style>

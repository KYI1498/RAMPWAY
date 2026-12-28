<script setup>
// 승선 호출 전용 전광판은 기항지의 실제 호출 상태를 조회한다.
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import PublicVehicleGuidance from '../../components/guidance/PublicVehicleGuidance.vue'
import { useBoardingVoice } from '../../composables/useBoardingVoice'

const route = useRoute()
const { t } = useI18n()
const stopId = computed(() => route.params.stopId)
const demo = computed(() => route.query.demo === '1')
const root = ref(null)
const fullscreenError = ref(false)
const { voiceEnabled, voiceError, voiceState, updateCall, toggleVoice } = useBoardingVoice(() => [stopId.value, demo.value])
const logo = `${import.meta.env.BASE_URL}brand/rampway-logo.png`

async function fullscreen() {
  fullscreenError.value = false
  try {
    if (document.fullscreenElement) await document.exitFullscreen()
    else await root.value.requestFullscreen()
  } catch {
    fullscreenError.value = true
  }
}
</script>

<template>
  <main ref="root" class="boarding-display">
    <header class="boarding-display-header">
      <img :src="logo" alt="RAMPWAY">
      <h1>{{ t('portDisplay.calls') }}</h1>
      <span v-if="demo">시연용</span>
    </header>
    <PublicVehicleGuidance
      :stop-id="stopId"
      kind="boarding"
      :demo="demo"
      :show-board-link="false"
      @boarding-update="updateCall"
    />
    <footer class="boarding-display-actions">
      <RouterLink to="/display">{{ t('tracking.back') }}</RouterLink>
      <button type="button" @click="fullscreen">{{ t('portDisplay.fullscreen') }}</button>
      <button type="button" :aria-pressed="voiceEnabled" @click="toggleVoice">
        {{ voiceEnabled ? t('portDisplay.voiceOff') : t('portDisplay.voiceOn') }}
      </button>
    </footer>
    <p v-if="fullscreenError" role="alert">{{ t('portDisplay.fullscreenError') }}</p>
    <p v-if="voiceError" role="alert">{{ voiceError }}</p>
    <p v-if="voiceEnabled && voiceState" role="status">
      {{ ({ server: '서버 음성 재생', browser: '브라우저 음성 사용', fallback: '서버 음성 연결 실패' })[voiceState] }}
    </p>
  </main>
</template>

<style scoped src="../../styles/pages/display/boarding-display-view.css"></style>

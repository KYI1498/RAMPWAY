<script setup>
import { onMounted, onBeforeUnmount, ref } from 'vue'
import { useI18n } from 'vue-i18n'

defineProps({
  updated: { type: String, default: '—' },
  showVoice: { type: Boolean, default: true },
  voiceEnabled: { type: Boolean, default: false },
  voiceState: { type: String, default: '' },
  voiceError: { type: String, default: '' },
  fullscreenError: { type: Boolean, default: false },
})
defineEmits(['fullscreen', 'toggle-voice'])
const { t } = useI18n()
const isFullscreen = ref(false)
function syncFullscreen() {
  isFullscreen.value = Boolean(document.fullscreenElement)
}
onMounted(() => {
  syncFullscreen()
  document.addEventListener('fullscreenchange', syncFullscreen)
})
onBeforeUnmount(() => document.removeEventListener('fullscreenchange', syncFullscreen))
</script>

<template>
  <footer class="display-footer">
    <div class="display-footer-info">
      <span>{{ t('guidance.notice') }}</span>
      <small>{{ t('guidance.updated') }} {{ updated }}</small>
    </div>
    <div class="display-footer-actions">
      <button type="button" @click="$emit('fullscreen')">
        <svg viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="2">
          <path d="M8 3H3v5m13-5h5v5M3 16v5h5m13-5v5h-5" />
        </svg>
        {{ isFullscreen ? '전체 화면 종료' : t('portDisplay.fullscreen') }}
      </button>
      <button v-if="showVoice" type="button" :class="{ 'voice-active': voiceEnabled }"
        :aria-pressed="voiceEnabled" @click="$emit('toggle-voice')">
        <svg viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="2">
          <path d="M3 9h4l5-4v14l-5-4H3z" />
          <path v-if="voiceEnabled" d="M15 8a6 6 0 0 1 0 8m3-11a10 10 0 0 1 0 14" />
          <path v-else d="m16 9 5 6m0-6-5 6" />
        </svg>
        {{ voiceEnabled ? '음성 끄기' : '음성 켜기' }}
      </button>
    </div>
    <div v-if="(voiceEnabled && voiceState) || voiceError || fullscreenError" class="display-footer-status">
      <span v-if="voiceEnabled && voiceState" role="status">
        {{ ({ server: '서버 음성 재생', fallback: '서버 음성 연결 실패', browser: '브라우저 음성 사용' })[voiceState] }}
      </span>
      <span v-if="voiceError" role="alert">{{ voiceError }}</span>
      <span v-if="fullscreenError" role="alert">{{ t('portDisplay.fullscreenError') }}</span>
    </div>
  </footer>
</template>

<style scoped src="../../styles/pages/display/display-footer.css"></style>

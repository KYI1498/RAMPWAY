<script setup>
// 1. 화면 구성 요소 · LivePlateCrop
import { ref, watch } from 'vue'
import { getLivePlateCrop, getSessionPlateCrop } from '../../../services/adminPlateLogs'

const props = defineProps({ stop: [String, Number], camera: String, track: Number, session: String, version: [String, Number] })
const url = ref('')
const failed = ref('')
watch(() => [props.stop, props.camera, props.track, props.session, props.version], async ([stop, camera, track, session], _old, cleanup) => {
  url.value = ''
  failed.value = ''

  if (!stop || !camera || (track == null && !session)) return
  const controller = new AbortController()
  let objectUrl
  cleanup(() => {
    controller.abort()
    if (objectUrl) URL.revokeObjectURL(objectUrl)
  })
  try {
    const blob = session
      ? await getSessionPlateCrop(stop, camera, session, controller.signal)
      : await getLivePlateCrop(stop, camera, track, controller.signal)
    if (controller.signal.aborted) return
    objectUrl = URL.createObjectURL(blob)
    url.value = objectUrl
  } catch (error) {
    if (!controller.signal.aborted) {
      const status = error.response?.status
      failed.value = status === 404 ? '크롭 이미지 없음' : status === 503 ? '크롭 인증 설정 필요'
        : status === 502 ? 'AI 서버 연결 실패' : '이미지 조회 실패'
    }

  }
}, { immediate: true })
</script>

<template>
  <div class="plate-crop-thumbnail">
    <img v-if="url" :src="url" alt="현재 인식된 번호판" />
    <span v-else>{{ !stop ? '기항지 정보 없음' : failed || '이미지 조회 중' }}</span>
  </div>
</template>

<style scoped src="../../../styles/components/domain/support/live-plate-crop.css"></style>

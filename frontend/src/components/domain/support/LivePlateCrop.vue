<script setup>
import { ref, watch } from 'vue'
import { getLivePlateCrop, getSessionPlateCrop } from '../../../services/adminPlateLogs'

const props = defineProps({ stop: [String, Number], camera: String, track: Number, session: String })
const url = ref('')
const failed = ref(false)
watch(() => [props.stop, props.camera, props.track, props.session], async ([stop, camera, track, session], _old, cleanup) => {
  url.value = ''
  failed.value = false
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
  } catch {
    if (!controller.signal.aborted) failed.value = true
  }
}, { immediate: true })
</script>

<template>
  <div class="plate-crop-thumbnail">
    <img v-if="url" :src="url" alt="현재 인식된 번호판" />
    <span v-else>{{ !stop ? '기항지 선택 필요' : failed ? '이미지 조회 실패' : '이미지 조회 중' }}</span>
  </div>
</template>

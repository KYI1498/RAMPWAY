<script setup>
// 1. 화면 구성 요소 · PlateCropThumbnail
import { ref, watch } from 'vue'
import { getPlateCrop } from '../../../services/adminPlateLogs'

const props = defineProps({ id: { type: Number, required: true } })
const url = ref('')
const failed = ref(false)

watch(() => props.id, async (id, _previous, onCleanup) => {
  const controller = new AbortController()
  let objectUrl = ''
  url.value = ''
  failed.value = false
  onCleanup(() => {
    controller.abort()
    if (objectUrl) URL.revokeObjectURL(objectUrl)
  })
  try {
    const blob = await getPlateCrop(id, controller.signal)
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
    <img v-if="url" :src="url" alt="인식된 번호판 이미지" />
    <span v-else>{{ failed ? '이미지 조회 실패' : '이미지 조회 중' }}</span>
  </div>
</template>

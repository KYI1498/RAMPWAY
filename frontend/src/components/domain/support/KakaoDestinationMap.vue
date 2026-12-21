<script setup>
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { findKakaoPlace, loadKakaoMaps } from '../../../services/kakaoMaps'

const props = defineProps({
  keyword: { type: String, required: true },
})
const { t } = useI18n()
const key = import.meta.env.VITE_KAKAO_MAP_JS_KEY?.trim()
const mapElement = ref(null)
const status = ref(key ? 'loading' : 'fallback')

watch([mapElement, () => props.keyword], async ([element, keyword], _previous, onCleanup) => {
  if (!element || !key) return

  let cancelled = false
  onCleanup(() => {
    cancelled = true
    element.replaceChildren()
  })
  status.value = 'loading'

  try {
    const maps = await loadKakaoMaps(key)
    if (cancelled) return
    const center = await findKakaoPlace(maps, keyword)
    if (cancelled) return
    const map = new maps.Map(element, { center, level: 6 })
    // 지도 위에서 휠로 확대·축소하고 드래그로 위치를 이동한다.
    map.setZoomable(true)
    map.setDraggable(true)
    status.value = 'ready'
  } catch {
    if (!cancelled) status.value = 'fallback'
  }
}, { flush: 'post' })
</script>

<template>
  <div class="destination-map-slot">
    <div
      v-if="key"
      v-show="status !== 'fallback'"
      ref="mapElement"
      class="destination-kakao-map"
      :aria-label="t('destination.map')"
    ></div>
    <p v-if="status === 'loading'" role="status">{{ t('supportPages.loading') }}</p>
    <p v-if="status === 'fallback'" role="status">{{ t('destination.mapPending') }}</p>
  </div>
</template>

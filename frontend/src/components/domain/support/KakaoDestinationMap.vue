<script setup>
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { findKakaoPlace, loadKakaoMaps } from '../../../services/kakaoMaps'

const props = defineProps({
  keyword: { type: String, required: true },
})
const { t } = useI18n()
const key = import.meta.env.VITE_KAKAO_MAP_JS_KEY?.trim()
const mapElement = ref(null)
const status = ref(key ? 'loading' : 'fallback')
const externalLink = computed(() => `https://map.kakao.com/link/search/${encodeURIComponent(props.keyword)}`)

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
    map.setZoomable(false)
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
    <a :href="externalLink" target="_blank" rel="noopener noreferrer">
      {{ t('supportPages.openKakaoMap') }}
    </a>
  </div>
</template>

<script setup>
// 1. 화면 구성 요소 · CustomerDeckMap
import { computed, nextTick, onMounted, ref, useId, watch } from 'vue'
import { useI18n } from 'vue-i18n'

const props = defineProps({ deck: { type: Object, required: true } })
const { t } = useI18n()
const gridId = `deck-grid-${useId().replace(/[^a-zA-Z0-9_-]/g, '')}`
const selectedIndex = ref(-1)
const mapViewport = ref(null)
const zoom = ref(1)
const fit = ref(false)

async function centerSelection() {
  await nextTick()
  const viewport = mapViewport.value
  const active = viewport?.querySelector('.map-vehicle.active, .map-position-marker')
  if (!viewport || !active) return
  const bounds = active.getBoundingClientRect()
  const frame = viewport.getBoundingClientRect()
  viewport.scrollLeft += bounds.left + bounds.width / 2 - frame.left - frame.width / 2
  viewport.scrollTop += bounds.top + bounds.height / 2 - frame.top - frame.height / 2
}

function changeZoom(delta) {
  if (fit.value) { fit.value = false; zoom.value = 1 }
  else zoom.value = Math.min(3, Math.max(1, zoom.value + delta))
  void centerSelection()
}

function fitMap() {
  fit.value = true
  zoom.value = 1
  void centerSelection()
}

onMounted(() => { void centerSelection() })
watch(() => props.deck, deck => {
  selectedIndex.value = (deck.vehicles ?? []).findIndex(vehicle => vehicle.selected)
}, { immediate: true })
const geometry = computed(() => {
  const points = props.deck.map?.boundary
  const position = props.deck.position
  if (!Array.isArray(points) || points.length < 3 || !position ||
      !points.every(p => Number.isFinite(Number(p.x)) && Number.isFinite(Number(p.y)))) return null
  const swap = props.deck.map.longitudinalY === true
  // 관리자 3D와 동일하게 API의 y가 감소하는 쪽을 화면 오른쪽으로 투영한다.
  const display = p => swap ? [-Number(p.y), Number(p.x)] : [Number(p.x), Number(p.y)]
  const projected = points.map(display)
  const xs = projected.map(p => p[0])
  const ys = projected.map(p => p[1])
  const minX = Math.min(...xs), minY = Math.min(...ys)
  const width = Math.max(...xs) - minX, height = Math.max(...ys) - minY
  const vehicleLength = Number(props.deck.map.vehicleLengthMm)
  const vehicleWidth = Number(props.deck.map.vehicleWidthMm)
  if (width <= 0 || height <= 0 || vehicleLength <= 0 || vehicleWidth <= 0) return null
  if (!Number.isFinite(vehicleLength) || !Number.isFinite(vehicleWidth) ||
      !Number.isFinite(Number(position.xMm)) || !Number.isFinite(Number(position.yMm))) return null
  const pad = Math.max(width, height) * 0.055
  const center = display({ x: position.xMm, y: position.yMm })
  const angle = Number(position.rotationDeg) || 0
  return {
    viewBox: `${minX - pad} ${minY - pad} ${width + pad * 2} ${height + pad * 2}`,
    polygon: projected.map(p => p.join(',')).join(' '),
    vehicleTransform: `translate(${center[0]} ${center[1]}) rotate(${-angle}) scale(${vehicleLength / 100} ${vehicleWidth / 50}) translate(-50 -25)`,
    gridSize: Math.max(width, height) / 24,
    center,
    markerRadius: Math.max(vehicleLength, vehicleWidth) * 0.75,
    vehicleTransformFor: vehicle => {
      const [x, y] = display({ x: vehicle.position.xMm, y: vehicle.position.yMm })
      const rotation = Number(vehicle.position.rotationDeg) || 0
      return `translate(${x} ${y}) rotate(${-rotation}) scale(${vehicle.lengthMm / 100} ${vehicle.widthMm / 50}) translate(-50 -25)`
    },
  }
})
const mapVehicles = computed(() => (props.deck.vehicles ?? []).map((vehicle, index) => ({ ...vehicle, index }))
  .filter(v => v.position?.xMm != null && v.position?.yMm != null && v.lengthMm > 0 && v.widthMm > 0))
const selectedVehicle = computed(() => mapVehicles.value.find(v => v.index === selectedIndex.value))
function vehicleLabel(vehicle) {
  return `${vehicle.maskedPlate} · ${t('personalBoarding.loadingOrder')} ${vehicle.loadingOrder ?? '—'}`
}
</script>

<template>
  <div v-if="geometry" class="deck-map-frame">
    <div class="map-tools" :aria-label="t('personalBoarding.mapZoom')">
      <button type="button" :disabled="!fit && zoom <= 1" @click="changeZoom(-0.5)" :aria-label="t('personalBoarding.mapZoomOut')">−</button>
      <button type="button" :disabled="!fit && zoom >= 3" @click="changeZoom(0.5)" :aria-label="t('personalBoarding.mapZoomIn')">+</button>
      <button type="button" @click="fitMap">{{ t('personalBoarding.mapFit') }}</button>
    </div>
    <div ref="mapViewport" class="map-viewport" :class="{ 'map-fit': fit }" :style="{ '--map-zoom': zoom }" tabindex="0" :aria-label="t('personalBoarding.deck')">
    <svg class="customer-deck-map" :viewBox="geometry.viewBox" :role="mapVehicles.length ? 'group' : 'img'"
      :aria-label="t('personalBoarding.deck')">
      <defs>
        <pattern :id="gridId" :width="geometry.gridSize" :height="geometry.gridSize"
          patternUnits="userSpaceOnUse">
          <path :d="`M ${geometry.gridSize} 0 H 0 V ${geometry.gridSize}`"
            fill="none" stroke="#c9d9eb" stroke-width="1" vector-effect="non-scaling-stroke" />
        </pattern>
      </defs>
      <!-- 실제 갑판 경계를 그대로 사용하고 격자로 방향과 위치를 읽기 쉽게 한다. -->
      <polygon :points="geometry.polygon" fill="#eaf2fa" />
      <polygon :points="geometry.polygon" :fill="`url(#${gridId})`" stroke="#6987a8"
        stroke-width="1.5" stroke-linejoin="round" vector-effect="non-scaling-stroke" />
      <!-- 원은 위치 강조용이며 차량의 실제 점유 면적은 아래 차량 도형이다. -->
      <circle v-if="!mapVehicles.length" class="map-position-marker" :cx="geometry.center[0]" :cy="geometry.center[1]" :r="geometry.markerRadius"
        fill="#2563eb" fill-opacity=".09" stroke="#2563eb" stroke-opacity=".65"
        stroke-dasharray="4 4" stroke-width="1.5" vector-effect="non-scaling-stroke" />
      <g v-if="!mapVehicles.length" :transform="geometry.vehicleTransform">
        <rect x="1" y="1" width="98" height="48" rx="5" fill="#2563eb" stroke="#123e9b"
          stroke-width="1.5" vector-effect="non-scaling-stroke" />
        <!-- 앞유리는 차량의 전면인 로컬 +X 방향에 놓고 차량과 함께 회전한다. -->
        <path d="M 70 6 L 83 8 L 86 42 L 70 44 Z" fill="#bcd8ff" />
        <rect x="15" y="9" width="43" height="32" rx="5" fill="#fff" fill-opacity=".23" />
      </g>
      <g v-for="vehicle in mapVehicles" :key="vehicle.index" :transform="geometry.vehicleTransformFor(vehicle)"
        class="map-vehicle" :class="{ active: selectedIndex === vehicle.index }" role="button" tabindex="0"
        :aria-label="vehicleLabel(vehicle)" :aria-pressed="selectedIndex === vehicle.index"
        @click="selectedIndex = vehicle.index" @keydown.enter.prevent="selectedIndex = vehicle.index"
        @keydown.space.prevent="selectedIndex = vehicle.index">
        <title>{{ vehicleLabel(vehicle) }}</title>
        <rect class="vehicle-body" x="1" y="1" width="98" height="48" rx="5" vector-effect="non-scaling-stroke" />
        <path d="M 70 6 L 83 8 L 86 42 L 70 44 Z" fill="#bcd8ff" pointer-events="none" />
        <rect x="15" y="9" width="43" height="32" rx="5" fill="#fff" fill-opacity=".23" pointer-events="none" />
      </g>
    </svg>
    </div>
    <p v-if="mapVehicles.length" class="map-instruction">{{ t('personalBoarding.mapSelect') }}</p>
    <div v-if="selectedVehicle" class="map-selection" aria-live="polite">
      <strong>{{ selectedVehicle.maskedPlate }}</strong>
      <span>{{ t('personalBoarding.loadingOrder') }} · {{ selectedVehicle.loadingOrder ?? '—' }}</span>
      <span>{{ t('personalBoarding.plannedAlighting') }} · {{ selectedVehicle.unloadingOrder ?? '—' }}</span>
    </div>
    <div class="deck-map-legend">
      <span><i class="legend-vehicle"></i>{{ t(mapVehicles.length ? 'personalBoarding.mapSelected' : 'personalBoarding.myVehicle') }}</span>
      <span><i class="legend-deck"></i>{{ t('personalBoarding.deckArea') }}</span>
    </div>
  </div>
  <p v-else>{{ t('personalBoarding.deckUnavailable') }}</p>
</template>

<style scoped src="../../styles/components/guidance/customer-deck-map.css"></style>

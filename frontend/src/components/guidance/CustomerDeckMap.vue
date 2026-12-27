<script setup>
// 1. 화면 구성 요소 · CustomerDeckMap
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

const props = defineProps({ deck: { type: Object, required: true } })
const { t } = useI18n()
const geometry = computed(() => {
  const points = props.deck.map?.boundary
  const position = props.deck.position
  if (!Array.isArray(points) || points.length < 3 || !position ||
      !points.every(p => Number.isFinite(Number(p.x)) && Number.isFinite(Number(p.y)))) return null
  const swap = props.deck.map.longitudinalY === true
  const display = p => swap ? [Number(p.y), Number(p.x)] : [Number(p.x), Number(p.y)]
  const projected = points.map(display)
  const xs = projected.map(p => p[0])
  const ys = projected.map(p => p[1])
  const minX = Math.min(...xs), minY = Math.min(...ys)
  const width = Math.max(...xs) - minX, height = Math.max(...ys) - minY
  const vehicleLength = Number(props.deck.map.vehicleLengthMm)
  const vehicleWidth = Number(props.deck.map.vehicleWidthMm)
  if (width <= 0 || height <= 0 || vehicleLength <= 0 || vehicleWidth <= 0) return null
  const pad = Math.max(width, height) * 0.025
  return {
    viewBox: `${minX - pad} ${minY - pad} ${width + pad * 2} ${height + pad * 2}`,
    polygon: projected.map(p => p.join(',')).join(' '),
    x: Number(swap ? position.yMm : position.xMm) - vehicleLength / 2,
    y: Number(swap ? position.xMm : position.yMm) - vehicleWidth / 2,
    length: vehicleLength, width: vehicleWidth,
    labelSize: Math.min(vehicleWidth * 0.32, width / 35),
  }
})
</script>

<template>
  <svg v-if="geometry" class="customer-deck-map" :viewBox="geometry.viewBox" role="img"
    :aria-label="t('personalBoarding.deck')">
    <polygon :points="geometry.polygon" fill="#e4effb" stroke="#4775a7" stroke-width="2" vector-effect="non-scaling-stroke" />
    <rect class="selected-vehicle" :x="geometry.x" :y="geometry.y" :width="geometry.length" :height="geometry.width"
      fill="#2165e8" stroke="#103d99" stroke-width="2" vector-effect="non-scaling-stroke" />
    <text :x="geometry.x + geometry.length / 2" :y="geometry.y + geometry.width / 2"
      :font-size="geometry.labelSize" fill="white" text-anchor="middle" dominant-baseline="middle">
      {{ deck.loadingOrder ?? '' }}
    </text>
  </svg>
  <p v-else>{{ t('personalBoarding.deckUnavailable') }}</p>
</template>

<style scoped src="../../styles/components/guidance/customer-deck-map.css"></style>

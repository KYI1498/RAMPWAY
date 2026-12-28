<script setup>
// 1. 화면 · PlacementPreview2D
import { computed } from 'vue'

const props = defineProps({
  placements: { type: Array, default: () => [] },
  deck: { type: Object, default: null },
})

const deckLength = computed(() => Number(props.deck?.lengthMm) || 50200)
const deckWidth = computed(() => Number(props.deck?.widthMm) || 12800)
const visiblePlacements = computed(() => props.placements.filter((item) =>
  Number.isFinite(Number(item.xMm)) && Number.isFinite(Number(item.yMm)) &&
  Number(item.lengthMm) > 0 && Number(item.widthMm) > 0,
))

function vehicle(item) {
  const longitudinal = Number(item.yMm) / deckLength.value
  const transverse = Number(item.xMm) / deckWidth.value
  const length = Number(item.lengthMm)
  const width = Number(item.widthMm)
  const rotated = Math.abs(Number(item.rotationDeg) % 180) === 90
  const across = rotated ? length : width
  const along = rotated ? width : length
  const centerX = 160 + transverse * 600 - longitudinal * 70
  const centerY = 55 + longitudinal * 500
  const shapeWidth = across / deckWidth.value * 600
  const shapeHeight = along / deckLength.value * 500
  return {
    x: centerX - shapeWidth / 2,
    y: centerY - shapeHeight / 2,
    width: shapeWidth,
    height: shapeHeight,
  }
}
</script>

<template>
  <section class="placement-preview" aria-label="로컬 좌표 2.5D 배치 미리보기">
    <div class="preview-heading">
      <div>
        <h3>2.5D 배치 시뮬레이션</h3>
        <p>엔진 좌표 계약을 갑판 비율에 맞춰 그린 로컬 미리보기입니다.</p>
      </div>
      <strong>{{ visiblePlacements.length }}대 렌더링</strong>
    </div>
    <div class="preview-viewport">
      <svg viewBox="0 0 900 620" role="img" :aria-label="`차량 ${visiblePlacements.length}대의 2.5D 배치도`">
        <defs>
          <linearGradient id="deckFace" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stop-color="#f8fbff" />
            <stop offset="1" stop-color="#dce8f5" />
          </linearGradient>
          <filter id="vehicleShadow" x="-30%" y="-30%" width="160%" height="170%">
            <feDropShadow dx="0" dy="5" stdDeviation="4" flood-opacity=".22" />
          </filter>
        </defs>
        <path d="M160 55 L760 55 L830 555 L90 555 Z" fill="url(#deckFace)" stroke="#536b84" stroke-width="4" />
        <path d="M160 55 L460 94 L760 55 M125 305 L495 305 L795 305 M90 555 L460 516 L830 555" fill="none" stroke="#b8c8d8" stroke-width="2" stroke-dasharray="8 7" />
        <path d="M440 28 L480 28 L460 0 Z" fill="#294765" />
        <text x="460" y="24" text-anchor="middle" class="deck-label">선수</text>
        <g v-for="item in visiblePlacements" :key="item.reservationVehicleId" :transform="`translate(${vehicle(item).x} ${vehicle(item).y})`" filter="url(#vehicleShadow)">
          <rect :width="vehicle(item).width" :height="vehicle(item).height" rx="8" fill="#3978b9" stroke="#16466f" stroke-width="3" />
          <rect :x="vehicle(item).width * .18" :y="vehicle(item).height * .12" :width="vehicle(item).width * .64" :height="vehicle(item).height * .25" rx="4" fill="#cce9fb" stroke="#286394" stroke-width="1.5" />
          <text :x="vehicle(item).width / 2" :y="vehicle(item).height * .68" text-anchor="middle" class="vehicle-label">{{ item.reservationVehicleId }}</text>
          <title>차량 {{ item.reservationVehicleId }} · {{ item.weightKg }} kg · 선적 {{ item.loadingOrder }}번 · X {{ item.xMm }} mm · Y {{ item.yMm }} mm</title>
        </g>
        <text x="460" y="590" text-anchor="middle" class="deck-label">선미</text>
      </svg>
    </div>
    <p class="preview-note">미리보기 전용 · 현장 갑판 좌표의 실측·변환 검증 전에는 실제 3D 및 선박 적용을 허용하지 않습니다.</p>
    <ol class="preview-order" aria-label="선적 순서">
      <li v-for="item in [...visiblePlacements].sort((a, b) => a.loadingOrder - b.loadingOrder)" :key="`order-${item.reservationVehicleId}`">
        <span>{{ item.loadingOrder }}번 선적</span><strong>차량 {{ item.reservationVehicleId }}</strong><span>{{ item.weightKg }} kg</span>
      </li>
    </ol>
  </section>
</template>

<style scoped src="../../styles/pages/admin/placement-preview2-d.css"></style>

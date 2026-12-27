<script setup>
import { computed } from 'vue'
import { getMomentAxisPositions } from './balanceOffsets.js'

const props = defineProps({
  axis: { type: String, required: true },
  negativeDirection: { type: String, required: true },
  positiveDirection: { type: String, required: true },
  offsetM: { type: Number, required: true },
  momentKgM: { type: Number, required: true },
  minM: { type: Number, required: true },
  maxM: { type: Number, required: true },
  referenceText: { type: String, required: true },
  referenceLabel: { type: String, default: '기준점' },
  auxiliaryOffsetM: { type: Number, default: null },
  auxiliaryLabel: { type: String, default: '' },
  auxiliaryCoordinateText: { type: String, default: '' },
  reverseAxis: { type: Boolean, default: false },
})

const format = (value, digits = 2) => Number(value).toLocaleString('ko-KR', { maximumFractionDigits: digits, minimumFractionDigits: digits })
const axisPositions = computed(() => getMomentAxisPositions(props.minM, props.maxM, props.offsetM, props.reverseAxis))
const zeroPosition = computed(() => axisPositions.value.zeroPosition)
const valuePosition = computed(() => axisPositions.value.valuePosition)
const auxiliaryPosition = computed(() => {
  if (!Number.isFinite(props.auxiliaryOffsetM) || !props.auxiliaryLabel) return null
  return getMomentAxisPositions(props.minM, props.maxM, props.auxiliaryOffsetM, props.reverseAxis).valuePosition
})
const leftDirection = computed(() => props.reverseAxis ? props.positiveDirection : props.negativeDirection)
const leftRangeM = computed(() => props.reverseAxis ? props.maxM : props.minM)
const rightDirection = computed(() => props.reverseAxis ? props.negativeDirection : props.positiveDirection)
const rightRangeM = computed(() => props.reverseAxis ? props.minM : props.maxM)
const barStyle = computed(() => ({
  left: `${Math.min(zeroPosition.value, valuePosition.value)}%`,
  width: `${Math.abs(valuePosition.value - zeroPosition.value)}%`,
}))
const direction = computed(() => props.offsetM < 0 ? props.negativeDirection : props.positiveDirection)
const auxiliaryDistanceM = computed(() => props.offsetM - props.auxiliaryOffsetM)
const auxiliaryDirection = computed(() => auxiliaryDistanceM.value < 0 ? props.negativeDirection : props.positiveDirection)
</script>

<template>
  <section class="moment-offset-row" :aria-label="`${axis} 무게중심 이탈`">
    <header class="moment-offset-heading">
      <strong>{{ axis }}</strong>
      <span class="moment-offset-value">{{ direction }} {{ format(Math.abs(offsetM)) }} m</span>
    </header>
    <div class="moment-offset-track-wrap">
      <div class="moment-offset-track" role="img"
        :aria-label="`${axis}: ${referenceLabel}에서 ${direction} ${format(Math.abs(offsetM))}미터, 모멘트 ${format(momentKgM)} 킬로그램 미터${auxiliaryPosition == null ? '' : `, ${auxiliaryLabel} 눈금 포함`}`">
        <span class="moment-offset-zero" :style="{ left: `${zeroPosition}%` }" />
        <span v-if="auxiliaryPosition != null" class="moment-offset-auxiliary" :style="{ left: `${auxiliaryPosition}%` }" />
        <span class="moment-offset-bar" :style="barStyle" />
      </div>
      <div class="moment-offset-scale">
        <span>{{ leftDirection }} {{ format(Math.abs(leftRangeM)) }} m</span>
        <span class="moment-offset-zero-label" :style="{ left: `${zeroPosition}%` }">0</span>
        <span>{{ rightDirection }} {{ format(Math.abs(rightRangeM)) }} m</span>
      </div>
    </div>
    <div class="moment-offset-legend" aria-label="그래프 표시 설명">
      <span><i class="moment-offset-legend-zero" />{{ referenceLabel }}</span>
      <span v-if="auxiliaryPosition != null"><i class="moment-offset-legend-auxiliary" />{{ auxiliaryLabel }}<template v-if="auxiliaryCoordinateText"> · {{ auxiliaryCoordinateText }}</template></span>
      <span><i class="moment-offset-legend-center" />차량 무게중심</span>
    </div>
    <p v-if="auxiliaryPosition != null" class="moment-offset-distance">
      {{ referenceLabel }} 기준 {{ direction }} {{ format(Math.abs(offsetM)) }} m ·
      {{ auxiliaryLabel }} 기준 {{ auxiliaryDirection }} {{ format(Math.abs(auxiliaryDistanceM)) }} m
    </p>
    <p class="moment-offset-meta">모멘트 {{ format(momentKgM) }} kg·m · {{ referenceText }}</p>
  </section>
</template>

<style scoped>
.moment-offset-row { display: grid; gap: 7px; padding: 12px; border: 1px solid var(--admin-border, #cbd5e1); border-radius: 8px; background: var(--admin-tint, #e8eff8); min-width: 0; }
.moment-offset-heading { display: flex; flex-wrap: wrap; align-items: baseline; justify-content: space-between; gap: 4px 12px; }
.moment-offset-value { font-weight: 700; font-variant-numeric: tabular-nums; }
.moment-offset-track-wrap { min-width: 0; }
.moment-offset-track { position: relative; height: 16px; border-radius: 999px; background: color-mix(in srgb, currentColor 10%, transparent); }
.moment-offset-zero { position: absolute; z-index: 2; top: -4px; bottom: -4px; width: 2px; background: currentColor; opacity: .65; transform: translateX(-1px); }
.moment-offset-auxiliary { position: absolute; z-index: 1; top: -2px; bottom: -2px; width: 1px; border-left: 1px dashed #64748b; transform: translateX(-.5px); }
.moment-offset-bar { position: absolute; top: 3px; bottom: 3px; min-width: 2px; border-radius: 999px; background: #2563eb; }
.moment-offset-scale { position: relative; display: flex; justify-content: space-between; gap: 6px; margin-top: 5px; padding-bottom: 15px; font-size: .78rem; color: rgb(var(--v-theme-muted)); font-variant-numeric: tabular-nums; }
.moment-offset-scale > span:first-child { text-align: left; }
.moment-offset-scale > span:last-child { text-align: right; }
.moment-offset-zero-label { position: absolute; top: 16px; transform: translateX(-50%); color: currentColor; font-weight: 700; }
.moment-offset-legend { display: flex; flex-wrap: wrap; gap: 5px 14px; font-size: .78rem; color: rgb(var(--v-theme-muted)); }
.moment-offset-legend span { display: inline-flex; align-items: center; gap: 5px; }
.moment-offset-legend i { display: inline-block; flex: none; }
.moment-offset-legend-zero { width: 2px; height: 13px; background: #111827; }
.moment-offset-legend-auxiliary { width: 1px; height: 13px; border-left: 1px dashed #64748b; }
.moment-offset-legend-center { width: 14px; height: 6px; border-radius: 99px; background: #2563eb; }
.moment-offset-distance { margin: 0; font-size: .82rem; font-weight: 600; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
.moment-offset-meta { margin: 0; color: rgb(var(--v-theme-muted)); font-size: .85rem; line-height: 1.45; overflow-wrap: anywhere; }
</style>

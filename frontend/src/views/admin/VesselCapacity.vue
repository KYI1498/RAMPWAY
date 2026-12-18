<script setup>
import { computed } from 'vue'
import { scaleLinear } from 'd3-scale'

const props = defineProps({
  label: { type: String, required: true },
  count: { type: Number, required: true },
  capacity: { type: Number, required: true },
  unit: { type: String, required: true },
})
const ratio = computed(() => props.capacity > 0 ? props.count / props.capacity : 0)
const width = scaleLinear([0, 1], [0, 100]).clamp(true)
</script>

<template>
  <div class="vessel-capacity">
    <strong>{{ label }}</strong>
    <span>{{ count }} / {{ capacity }}{{ unit }} ({{ Math.round(ratio * 100) }}%)</span>
    <svg viewBox="0 0 100 4" preserveAspectRatio="none" aria-hidden="true">
      <rect width="100" height="4" rx="1" fill="#d9e4f2" />
      <rect :width="width(ratio)" height="4" rx="1" fill="#1769dc" />
    </svg>
  </div>
</template>

<style scoped>
.vessel-capacity {
  display: grid;
  grid-template-columns: 1fr auto;
  align-items: center;
  gap: 8px;
  margin-top: 16px;
}

svg {
  grid-column: 1 / -1;
  width: 100%;
  height: 12px;
}
</style>

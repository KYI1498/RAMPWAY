<script setup>
defineProps({ vehicles: { type: Array, default: () => [] } })
const emit = defineEmits(['process'])
</script>

<template>
  <details v-if="vehicles.length" class="individual-controls">
    <summary>차량별 승하선 · {{ vehicles.length }}대</summary>
    <ul>
      <li v-for="vehicle in vehicles" :key="vehicle.id">
        <span>{{ vehicle.plate }}<template v-if="vehicle.action === 'unload'">
          · {{ vehicle.unloadingOrder == null ? '하선 순서 확인 필요' : `하선 ${vehicle.unloadingOrder}번` }}
        </template></span>
        <button type="button" :disabled="!vehicle.enabled" @click="emit('process', vehicle.id)">
          {{ vehicle.action === 'load' ? '승선 처리' : '하선 처리' }}
        </button>
      </li>
    </ul>
  </details>
</template>

<style scoped>
.individual-controls { font-size: 13px; color: #123768; min-width: 0; }
summary { cursor: pointer; font-weight: 700; }
ul { list-style: none; padding: 0; margin: 6px 0 0; max-height: 240px; overflow: auto; }
li { display: flex; justify-content: space-between; align-items: center; gap: 10px; padding: 5px 0; border-bottom: 1px solid #d5e1ed; }
button { border: 1px solid #aabed5; border-radius: 6px; background: white; color: #17477c; padding: 5px 9px; cursor: pointer; }
button:disabled { opacity: .5; cursor: not-allowed; }
</style>

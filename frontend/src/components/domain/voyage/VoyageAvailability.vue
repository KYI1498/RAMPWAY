<script setup>
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { getVoyageAvailability } from '../../../services/catalogs'
import { apiErrorMessage } from '../../../services/http'

const props = defineProps({
  trip: { type: Object, required: true },
})
const { t, n } = useI18n()
const capacity = ref(null)
const loading = ref(false)
const error = ref(null)

watch(
  [
    () => props.trip.id,
    () => props.trip.boardingStopId,
    () => props.trip.alightingStopId,
  ],
  async ([id, boardingStopId, alightingStopId], _, onCleanup) => {
    capacity.value = null
    error.value = null
    loading.value = false
    if (!id || !boardingStopId || !alightingStopId) return

    // 같은 운항편도 승·하선 구간마다 잔여 수용량이 다르므로 선택이 바뀌면 이전 조회를 취소한다.
    const controller = new AbortController()
    onCleanup(() => controller.abort())
    loading.value = true
    try {
      const result = await getVoyageAvailability(id, boardingStopId, alightingStopId, controller.signal)
      if (!controller.signal.aborted) capacity.value = result
    } catch (cause) {
      if (!controller.signal.aborted) error.value = cause
    } finally {
      if (!controller.signal.aborted) loading.value = false
    }
  },
  { immediate: true },
)
</script>

<template>
  <p v-if="loading" role="status">{{ t('supportPages.loading') }}</p>
  <p v-else-if="error" role="alert">
    {{ apiErrorMessage(error, t('booking.legCapacityError')) }}
  </p>
  <p v-else-if="capacity" role="status">
    <strong>{{ t('booking.legCapacity') }}</strong>
    · {{ t('booking.legCapacityCounts', {
      passengers: capacity.remainingPassengers == null ? '—' : n(capacity.remainingPassengers),
      vehicles: capacity.remainingVehicles == null ? '—' : n(capacity.remainingVehicles),
      weight: capacity.remainingVehicleWeightKg == null ? '—' : n(capacity.remainingVehicleWeightKg),
    }) }}
  </p>
</template>

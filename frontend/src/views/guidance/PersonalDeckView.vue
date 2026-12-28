<script setup>
// 1. 화면 · PersonalDeckView
import { ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { useAuthStore } from '../../stores/auth'
import { getReservation, listReservationVehicles } from '../../services/reservations'
import VehicleGuidanceDetails from '../../components/guidance/VehicleGuidanceDetails.vue'

const route = useRoute()
const { t } = useI18n()
const auth = useAuthStore()
const vehicles = ref([])
const loading = ref(false)
const failed = ref(false)
const token = ref('')

// 고객 예약 응답의 차량 상태만 표시한다. 갑판 좌표는 이 응답에 없다.
watch([() => route.params.reservationId, () => auth.loginId], async ([id, login], _, cleanup) => {
  const controller = new AbortController()
  cleanup(() => controller.abort())
  vehicles.value = []
  token.value = ''
  failed.value = false
  loading.value = false
  if (!login || !/^\d+$/.test(String(id ?? ''))) return
  loading.value = true
  try {
    const accessToken = await auth.ensureMemberAccessToken()
    await getReservation(accessToken, id, controller.signal)
    const first = await listReservationVehicles(accessToken, id, 0, controller.signal)
    const rows = [...(Array.isArray(first) ? first : first.content ?? [])]
    for (let page = 1; page < Number(first.totalPages ?? 1); page++) {
      const result = await listReservationVehicles(accessToken, id, page, controller.signal)
      rows.push(...(result.content ?? []))
    }
    if (!controller.signal.aborted) { vehicles.value = rows; token.value = accessToken }
  } catch {
    if (!controller.signal.aborted) failed.value = true
  } finally {
    if (!controller.signal.aborted) loading.value = false
  }
}, { immediate: true })

function statusLabel(status) {
  const key = ['RESERVED', 'CHECKED_IN', 'LOADED', 'UNLOADED', 'CANCELLED', 'NO_SHOW'].includes(status)
    ? status : 'UNKNOWN'
  return t('personalBoarding.vehicleStatus.' + key)
}
</script>

<template>
  <main class="personal-deck shell">
    <RouterLink :to="{ name: 'personal-boarding', params: { reservationId: route.params.reservationId } }">
      {{ t('personalBoarding.title') }}
    </RouterLink>
    <h1>{{ t('personalBoarding.deck') }}</h1>
    <section v-if="loading || failed || vehicles.length" class="deck-notice" aria-live="polite">
      <h2>{{ t('personalBoarding.vehicles') }}</h2>
      <p v-if="loading">{{ t('personalBoarding.loading') }}</p>
      <p v-else-if="failed">{{ t('personalBoarding.error') }}</p>
      <ul v-else>
        <li v-for="vehicle in vehicles" :key="vehicle.id">
          {{ vehicle.plateNumber }} · {{ statusLabel(vehicle.status) }}
          <VehicleGuidanceDetails :token="token" :reservation-id="route.params.reservationId" :vehicle-id="vehicle.id"
            :plate-number="vehicle.plateNumber" />
        </li>
      </ul>
    </section>
  </main>
</template>

<style scoped src="../../styles/pages/guidance/personal-deck-view.css"></style>

<script setup>
// 1. 화면 구성 요소 · VehicleGuidanceDetails
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { getVehicleCallStatus, getVehicleDeckPosition } from '../../services/reservations'
import CustomerDeckMap from './CustomerDeckMap.vue'

const props = defineProps({
  token: { type: String, default: '' },
  reservationId: { type: [String, Number], required: true },
  vehicleId: { type: [String, Number], required: true },
  plateNumber: { type: String, default: '' },
})
const { t } = useI18n()
const deck = ref(null)
const call = ref(null)
const unavailable = ref(false)
const change = ref(null)
watch(() => [props.token, props.reservationId, props.vehicleId], ([token, reservation, vehicle], _, cleanup) => {
  const controller = new AbortController()
  let timer
  let previous = null
  cleanup(() => { controller.abort(); clearTimeout(timer) })
  deck.value = null
  call.value = null
  unavailable.value = false
  change.value = null
  if (!token) return
  async function refresh() {
    try {
      const [position, status] = await Promise.all([
        getVehicleDeckPosition(token, reservation, vehicle, controller.signal),
        getVehicleCallStatus(token, reservation, vehicle, controller.signal),
      ])
      if (controller.signal.aborted) return
      if (position.status === 'APPROVED' && position.position) {
        const snapshot = {
          deckName: position.deckName, loadingOrder: position.loadingOrder,
          x: position.position.xMm, y: position.position.yMm,
        }
        const prior = previous ?? (position.previous?.position ? {
          deckName: position.previous.deckName, loadingOrder: position.previous.loadingOrder,
          x: position.previous.position.xMm, y: position.previous.position.yMm,
        } : null)
        if (prior && JSON.stringify(prior) !== JSON.stringify(snapshot)) {
          change.value = { before: prior, after: snapshot }
        }
        previous = snapshot
      }
      deck.value = position
      call.value = status
      unavailable.value = false
    } catch {
      if (controller.signal.aborted) return
      deck.value = null
      call.value = null
      unavailable.value = true
    }
    if (!controller.signal.aborted) timer = setTimeout(refresh, 5000)
  }
  void refresh()
}, { immediate: true })

function label(value) {
  const keys = ['APPROVED', 'PENDING', 'UNAVAILABLE', 'NOT_CURRENTLY_CALLED', 'CALLED',
    'REMINDER_1', 'REMINDER_2', 'REMINDER_3', 'NO_SHOW_ALERTED', 'ENTERED', 'LOADED',
    'UNLOADED', 'NO_SHOW', 'CANCELLED']
  return t('personalBoarding.guidanceState.' + (keys.includes(value) ? value : 'UNAVAILABLE'))
}
</script>

<template>
  <div class="vehicle-guidance" aria-live="polite">
    <p v-if="unavailable">{{ t('personalBoarding.error') }}</p>
    <template v-else>
      <p v-if="plateNumber">차량번호 · {{ plateNumber }}</p>
      <p v-if="deck?.route?.length">운항 구간 · {{ deck.route.map(stop => stop.portName ?? '—').join(' → ') }}</p>
      <p v-if="deck">
        {{ t('personalBoarding.deck') }} · {{ label(deck.status) }}
        <template v-if="deck.deckName"> · {{ deck.deckName }}</template>
        <template v-if="deck.loadingOrder != null"> · {{ t('personalBoarding.loadingOrder') }} {{ deck.loadingOrder }}</template>
      </p>
      <p v-if="deck?.status === 'APPROVED' && deck.deckName">배정 갑판 · {{ deck.deckName }} · 차선 정보는 현장 안내를 확인해 주세요.</p>
      <CustomerDeckMap v-if="deck?.position" :deck="deck" />
      <p v-if="change" role="status">
        {{ t('personalBoarding.placementChanged') }}<br>
        {{ t('personalBoarding.before') }} · {{ change.before.deckName }} ({{ change.before.x }}, {{ change.before.y }}) · {{ change.before.loadingOrder }}<br>
        {{ t('personalBoarding.after') }} · {{ change.after.deckName }} ({{ change.after.x }}, {{ change.after.y }}) · {{ change.after.loadingOrder }}
      </p>
      <p v-if="call">{{ t('personalBoarding.callStatus') }} · {{ label(call.phase) }}</p>
      <p v-if="plateNumber && ['CALLED', 'REMINDER_1', 'REMINDER_2', 'REMINDER_3'].includes(call?.phase)" role="status">
        {{ plateNumber }} 님, 입장해 주세요.
      </p>
    </template>
  </div>
</template>

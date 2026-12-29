<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { http } from '../../services/http'
import CustomerDeckMap from '../../components/guidance/CustomerDeckMap.vue'

const route = useRoute()
const { t } = useI18n()
const decks = ref([])
const selected = ref(0)
const state = ref('loading')
const current = computed(() => decks.value[selected.value])
const segmentLabel = deck => [deck.portName, deck.nextPortName].filter(Boolean).join(' → ') || '—'
const preferredPort = ref('')
const waitingForDeck = ref(false)
let timer, controller, preferredKey = ''

async function refreshDecks(id, initial = false) {
  if (controller) return
  const request = new AbortController()
  controller = request
  try {
    const { data } = await http.get(`/guidance/voyages/${id}/vehicle-decks`, { signal: request.signal })
    if (request.signal.aborted) return
    const rows = Array.isArray(data) ? data : []
    const preferred = rows[0]?.preferredStopOrder
    const key = String(preferred ?? '')
    const previous = current.value && [current.value.stopOrder, current.value.deckName].join(':')
    const same = rows.findIndex(d => [d.stopOrder, d.deckName].join(':') === previous)
    const target = rows.findIndex(d => d.stopOrder === preferred)
    preferredPort.value = rows[0]?.preferredPortName ?? ''
    waitingForDeck.value = preferred != null && target < 0
    if (initial || key !== preferredKey) selected.value = Math.max(0, target)
    else selected.value = same >= 0 ? same : Math.max(0, target)
    preferredKey = key
    decks.value = rows
    state.value = rows.length ? 'ready' : 'empty'
  } catch {
    if (!request.signal.aborted && initial) state.value = 'error'
  } finally { if (controller === request) controller = null }
}

watch(() => route.query.voyageId, (id, _, cleanup) => {
  clearTimeout(timer); controller?.abort(); controller = null; preferredKey = ''
  cleanup(() => { clearTimeout(timer); controller?.abort(); controller = null })
  decks.value = []; selected.value = 0; state.value = 'loading'
  waitingForDeck.value = false; preferredPort.value = ''
  if (typeof id !== 'string' || !/^[1-9]\d*$/.test(id) || !Number.isSafeInteger(Number(id))) {
    state.value = 'error'; return
  }
  const poll = async () => {
    await refreshDecks(id, state.value === 'loading')
    if (String(route.query.voyageId) === id) timer = setTimeout(poll, 5000)
  }
  void poll()
}, { immediate: true })
onBeforeUnmount(() => { clearTimeout(timer); controller?.abort() })
</script>

<template>
  <main class="vehicle-deck-lookup shell">
    <RouterLink class="back-link" :to="{ name: 'display-select' }">{{ t('personalBoarding.backToVoyages') }}</RouterLink>
    <h1>{{ t('personalBoarding.deckTitle') }}</h1>
    <p class="intro">{{ t('personalBoarding.voyageDeckHelp') }}</p>
    <section class="lookup-card">
      <p v-if="state === 'loading'" role="status">{{ t('personalBoarding.loading') }}</p>
      <p v-else-if="state === 'empty'" role="status">{{ t('personalBoarding.deckUnavailable') }}</p>
      <p v-else-if="state === 'error'" role="alert">{{ t('personalBoarding.error') }}</p>
      <p v-else-if="waitingForDeck" role="status">{{ preferredPort }} · 차량 위치 배치안이 준비되면 자동으로 표시됩니다.</p>
      <template v-else-if="current">
        <div class="result-heading">
          <div><p class="result-kicker">{{ t('personalBoarding.sailingInfo') }}</p>
            <h2>{{ current.vesselName || '—' }}</h2><p class="result-date">{{ current.operationDate }}</p></div>
          <span class="result-badge">{{ t('personalBoarding.guidanceState.APPROVED') }}</span>
        </div>
        <label v-if="decks.length > 1" class="deck-choice">
          {{ t('personalBoarding.deckVoyage') }}
          <select v-model="selected">
            <option v-for="(deck, index) in decks" :key="index" :value="index">
              {{ segmentLabel(deck) }} · {{ deck.deckName }}
            </option>
          </select>
        </label>
        <div class="result-stats">
          <div><span>{{ t('personalBoarding.deckLabel') }}</span><strong>{{ current.deckName || '—' }}</strong></div>
          <div><span>{{ t('personalBoarding.voyageSegment') }}</span><strong>{{ segmentLabel(current) }}</strong></div>
        </div>
        <h3 class="map-heading">{{ t('personalBoarding.deck') }}</h3>
        <CustomerDeckMap :key="selected" :deck="current" />
      </template>
    </section>
  </main>
</template>

<style scoped src="../../styles/pages/guidance/vehicle-deck-lookup.css"></style>

<script setup>
// 번호판만으로 공개 가능한 확정 갑판 위치를 조회한다.
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { http } from '../../services/http'
import CustomerDeckMap from '../../components/guidance/CustomerDeckMap.vue'

const { t } = useI18n()
const plate = ref('')
const results = ref([])
const selected = ref(0)
const state = ref('idle')
let request

watch(plate, () => {
  request?.abort()
  results.value = []
  selected.value = 0
  state.value = 'idle'
})

async function search() {
  request?.abort()
  request = new AbortController()
  const current = request
  state.value = 'loading'
  results.value = []
  selected.value = 0
  try {
    const { data } = await http.post('/guidance/vehicle-deck', {
      plateNumber: plate.value.trim(),
    }, { signal: current.signal })
    if (current.signal.aborted) return
    results.value = Array.isArray(data) ? data : []
    state.value = results.value.length ? 'ready' : 'empty'
  } catch {
    if (!current.signal.aborted) state.value = 'error'
  }
}
</script>

<template>
  <main class="vehicle-deck-lookup shell">
    <h1>{{ t('personalBoarding.deckTitle') }}</h1>
    <p class="intro">{{ t('personalBoarding.deckSearchHelp') }}</p>
    <section class="lookup-card">
      <!-- 번호판 입력과 조회 버튼을 화면 너비에 맞춰 배치한다. -->
      <form class="plate-lookup-form" @submit.prevent="search">
        <label class="auth-field">
          {{ t('personalBoarding.plateSearch') }}
          <input v-model.trim="plate" maxlength="20" autocomplete="off" required />
        </label>
        <button class="auth-primary" type="submit" :disabled="state === 'loading' || !plate">
          {{ t('personalBoarding.search') }}
        </button>
      </form>
      <p v-if="state === 'loading'" role="status">{{ t('personalBoarding.loading') }}</p>
      <p v-else-if="state === 'empty'" role="status">{{ t('personalBoarding.deckSearchEmpty') }}</p>
      <p v-else-if="state === 'error'" role="alert">{{ t('personalBoarding.error') }}</p>
      <section v-if="state === 'ready'" class="lookup-result">
        <label v-if="results.length > 1" class="auth-field">
          {{ t('personalBoarding.deckVoyage') }}
          <select v-model="selected">
            <option v-for="(item, index) in results" :key="index" :value="index">
              {{ item.operationDate }} · {{ item.vesselName }} · {{ index + 1 }}
            </option>
          </select>
        </label>
        <template v-if="results[selected]">
          <h2>{{ results[selected].operationDate }} · {{ results[selected].vesselName }}</h2>
          <p v-if="results[selected].status !== 'APPROVED' || !results[selected].position">
            {{ t('personalBoarding.deckUnavailable') }}
          </p>
          <template v-else>
            <p>
              {{ results[selected].deckName }} · {{ t('personalBoarding.loadingOrder') }}
              {{ results[selected].loadingOrder ?? '—' }}
            </p>
            <CustomerDeckMap :deck="results[selected]" />
          </template>
        </template>
      </section>
    </section>
  </main>
</template>

<style scoped src="../../styles/pages/guidance/vehicle-deck-lookup.css"></style>

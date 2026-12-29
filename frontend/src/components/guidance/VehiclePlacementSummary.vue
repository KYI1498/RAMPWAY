<script setup>
import { useI18n } from 'vue-i18n'
import CustomerDeckMap from './CustomerDeckMap.vue'
defineProps({ deck: { type: Object, default: null }, plateNumber: { type: String, default: '' } })
const { t } = useI18n()
</script>

<template>
  <div class="vehicle-placement-summary">
    <p v-if="plateNumber">{{ t('personalBoarding.plateSearch') }} · {{ plateNumber }}</p>
    <p v-if="deck?.route?.length">{{ t('personalBoarding.route') }} · {{ deck.route.map(stop => stop.portName ?? '—').join(' → ') }}</p>
    <p v-if="deck">
      {{ t('personalBoarding.deck') }} · {{ t('personalBoarding.guidanceState.' + (deck.status === 'APPROVED' ? 'APPROVED' : deck.status === 'PENDING' ? 'PENDING' : 'UNAVAILABLE')) }}
      <template v-if="deck.deckName"> · {{ deck.deckName }}</template>
      <template v-if="deck.loadingOrder != null"> · {{ t('personalBoarding.loadingOrder') }} {{ deck.loadingOrder }}</template>
    </p>
    <p v-if="deck?.status === 'APPROVED' && deck.deckName">{{ t('personalBoarding.deckLabel') }} · {{ deck.deckName }}</p>
    <CustomerDeckMap v-if="deck?.position" :deck="deck" />
  </div>
</template>

<script setup>
// 1. 화면 · BookingLookupView
import LiveBookingLookup from './LiveBookingLookup.vue'
import { useRoute } from 'vue-router'
import VehicleDeckLookup from '../guidance/VehicleDeckLookup.vue'
import VoyageDeckLookup from '../guidance/VoyageDeckLookup.vue'

const route = useRoute()
</script>

<template>
  <VoyageDeckLookup v-if="route.query.guide === 'deck' && route.query.voyageId" />
  <VehicleDeckLookup v-else-if="route.query.guide === 'deck'" />
  <LiveBookingLookup v-else />
</template>

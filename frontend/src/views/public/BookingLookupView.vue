<script setup>
// 1. 화면 · BookingLookupView
import LiveBookingLookup from './LiveBookingLookup.vue'
import { useRoute } from 'vue-router'
import VehicleDeckLookup from '../guidance/VehicleDeckLookup.vue'

const route = useRoute()
</script>

<template>
  <VehicleDeckLookup v-if="route.query.guide === 'deck'" />
  <LiveBookingLookup v-else />
</template>

<script setup>
// 1. 화면 · AdminStatusChart
import { computed } from 'vue'
import { scaleLinear } from 'd3-scale'
const props = defineProps({ title: { type: String, required: true }, items: { type: Array, required: true } })
const colors = ['#2563eb', '#d97706', '#0d9488', '#7c3aed', '#dc2626']
const maximum = computed(() => Math.max(1, ...props.items.map(item => item.value)))
const width = computed(() => scaleLinear([0, maximum.value], [0, 100]).clamp(true))
</script>

<template>
  <section class="admin-panel">
    <h2>{{ title }}</h2>
    <div v-for="(item, index) in items" :key="item.label" class="admin-chart-bar">
      <span>{{ item.label }}</span>
      <div><i :style="{ width: `${width(item.value)}%`, background: colors[index % colors.length] }" /></div>
      <strong>{{ item.value.toLocaleString('ko-KR') }}</strong>
    </div>
  </section>
</template>

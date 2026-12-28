<script setup>
// 1. 화면 구성 요소 · SupportPageHeading
import { useI18n } from 'vue-i18n'

defineProps({
  title: { type: String, required: true },
  description: { type: String, required: true },
  section: { type: String, default: '' },
})

const { t } = useI18n()
const banner = `${import.meta.env.BASE_URL}home/ferry.png`
</script>

<template>
  <header class="notices-hero support-hero">
    <img :src="banner" alt="" />
    <div class="shell notices-hero-copy">
      <div class="notices-breadcrumb">
        <RouterLink :to="{ name: 'home' }">{{ t('nav.home') }}</RouterLink>
        <span aria-hidden="true">›</span>
        <span>{{ section || t('nav.community') }}</span>
        <span aria-hidden="true">›</span>
        <span aria-current="page">{{ title }}</span>
      </div>
      <h1>{{ title }}</h1>
      <p>{{ description }}</p>
    </div>
  </header>
</template>

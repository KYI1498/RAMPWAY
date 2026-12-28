<script setup>
// 1. 화면 · LegalDocumentView
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import LegalDocumentContent from '../../components/legal/LegalDocumentContent.vue'

const props = defineProps({ document: { type: String, required: true } })
const { t } = useI18n()
const title = computed(() => t(({ terms: 'footer.terms', privacy: 'footer.privacy',
  privacyConsent: 'legal.consentDetails', marketing: 'legal.marketingDetails' })[props.document]))
</script>

<template>
  <section class="legal-page shell">
    <h1>{{ title }}</h1>
    <LegalDocumentContent :document="document" />
    <RouterLink to="/">{{ t('nav.home') }}</RouterLink>
  </section>
</template>

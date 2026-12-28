<script setup>
// 1. 화면 구성 요소 · LegalDocumentDialog
import { computed } from 'vue'
import { VDialog, VCard, VCardTitle, VCardText, VCardActions, VBtn } from 'vuetify/components'
import { useI18n } from 'vue-i18n'
import LegalDocumentContent from './LegalDocumentContent.vue'

const props = defineProps({ document: { type: String, default: null } })
const emit = defineEmits(['close'])
const { t } = useI18n()
const title = computed(() => t(({ terms: 'footer.terms', privacy: 'footer.privacy',
  privacyConsent: 'legal.consentDetails', marketing: 'legal.marketingDetails' })[props.document] || 'footer.terms'))
</script>

<template>
  <VDialog :model-value="Boolean(document)" max-width="680" scrollable aria-labelledby="legal-dialog-title"
    @update:model-value="value => { if (!value) emit('close') }">
    <VCard class="legal-dialog">
      <VCardTitle id="legal-dialog-title">{{ title }}</VCardTitle>
      <VCardText><LegalDocumentContent v-if="document" :document="document" /></VCardText>
      <VCardActions>
        <VBtn color="secondary" variant="flat" @click="emit('close')">{{ t('errors.confirm') }}</VBtn>
      </VCardActions>
    </VCard>
  </VDialog>
</template>

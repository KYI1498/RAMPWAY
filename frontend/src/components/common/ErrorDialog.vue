<script setup>
// 1. 화면 구성 요소 · ErrorDialog
import { VDialog, VCard, VCardTitle, VCardText, VCardActions, VBtn } from 'vuetify/components'
import { useI18n } from 'vue-i18n'
import { errorDialog, closeErrorDialog } from '../../services/errorPresentation'

const { t } = useI18n()
</script>

<template>
  <VDialog :model-value="Boolean(errorDialog)" max-width="440" aria-labelledby="error-dialog-title"
    @update:model-value="value => { if (!value) closeErrorDialog() }">
    <VCard class="system-error-dialog">
      <VCardTitle id="error-dialog-title">{{ t('errors.title') }}</VCardTitle>
      <VCardText>{{ t('errors.' + (errorDialog || 'generic')) }}</VCardText>
      <VCardActions>
        <VBtn color="secondary" variant="flat" @click="closeErrorDialog">{{ t('errors.confirm') }}</VBtn>
      </VCardActions>
    </VCard>
  </VDialog>
</template>

<script setup>
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import LegalDocumentDialog from './LegalDocumentDialog.vue'
import { requiredTypes, allRequiredAgreed, toggleAllRequired } from '../../services/consentState'

const agreed = defineModel({ type: Array, required: true })
defineProps({ disabled: Boolean })
const { t } = useI18n()
const types = requiredTypes
const all = computed({
  get: () => allRequiredAgreed(agreed.value),
  set: value => { agreed.value = toggleAllRequired(value) },
})
const selectedDocument = ref(null)
const documentType = { TERMS: 'terms', PRIVACY: 'privacyConsent' }
</script>

<template>
  <div class="legal-agreements">
    <label class="auth-check auth-check--all">
      <input v-model="all" type="checkbox" :disabled="disabled"
        :indeterminate.prop="agreed.length > 0 && !all" />
      {{ t('legal.agreeAll') }}
    </label>
    <ul class="auth-terms">
      <li v-for="type in types" :key="type">
        <div class="auth-term">
          <label class="auth-check">
            <input v-model="agreed" type="checkbox" :value="type" :disabled="disabled" />
            {{ t(type === 'TERMS' ? 'footer.terms' : 'legal.privacyConsent') }}
            <strong>{{ t('auth.required') }}</strong>
          </label>
          <button type="button" class="auth-outline" @click="selectedDocument = documentType[type]">{{ t('auth.readTerms') }}</button>
        </div>
        <button v-if="type === 'PRIVACY'" type="button" class="legal-detail-link"
          @click="selectedDocument = 'privacyConsent'">{{ t('legal.consentDetails') }}</button>
      </li>
    </ul>
    <p class="auth-feedback">{{ t('legal.privacyPolicyInfo') }}</p>
    <div class="legal-reference-links">
      <button type="button" @click="selectedDocument = 'privacy'">{{ t('footer.privacy') }}</button>
      <button type="button" @click="selectedDocument = 'marketing'">{{ t('legal.marketingDetails') }}</button>
    </div>
    <LegalDocumentDialog :document="selectedDocument" @close="selectedDocument = null" />
  </div>
</template>

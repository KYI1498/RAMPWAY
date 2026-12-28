<script setup>
// 1. 화면 구성 요소 · LegalDocumentContent
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { legalDocuments } from '../../content/legalDocuments'
import { getLegalVersion } from '../../services/legal'

const props = defineProps({ document: { type: String, required: true } })
const { t } = useI18n()
const doc = computed(() => legalDocuments[props.document])
const version = computed(() => getLegalVersion(props.document))
const fields = [['purpose', 'legal.purpose'], ['items', 'legal.items'], ['retention', 'legal.retention'],
  ['refusalRight', 'legal.refusalRight'], ['refusalEffect', 'legal.refusalEffect']]
</script>

<template>
  <article class="legal-document">
    <p v-if="!version" class="legal-draft-notice" role="status">{{ t('legal.draft') }}</p>
    <p>{{ t('legal.version') }} · {{ version || '—' }}</p>
    <p v-if="document !== 'privacyConsent' && doc.effectiveDate">{{ t('legal.effectiveDate') }} · {{ doc.effectiveDate }}</p>
    <template v-if="document === 'privacyConsent'">
      <dl v-if="fields.every(([key]) => doc[key])">
        <div v-for="[key, label] in fields" :key="key">
          <dt>{{ t(label) }}</dt><dd>{{ doc[key] }}</dd>
        </div>
      </dl>
      <p v-else role="status">{{ t('legal.pending') }}</p>
    </template>
    <p v-else-if="doc.body" class="legal-body">{{ doc.body }}</p>
    <p v-else role="status">{{ t('legal.pending') }}</p>
  </article>
</template>

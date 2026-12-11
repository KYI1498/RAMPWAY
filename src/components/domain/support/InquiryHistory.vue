<script setup>
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuthStore } from '../../../stores/auth'
import { getDemoInquiries } from '../../../services/support'
import { formatDisplayDate } from '../../../utils/displayDate'

const auth = useAuthStore()
const { t, locale } = useI18n()
const entries = ref([])
const isLoading = ref(true)
const error = ref(false)
const isDevelopment = import.meta.env.DEV

watch(() => auth.loginId, async (loginId, _previous, onCleanup) => {
  let cancelled = false
  onCleanup(() => { cancelled = true })
  entries.value = []
  isLoading.value = true
  error.value = false
  try {
    const result = await getDemoInquiries(loginId)
    if (!cancelled) entries.value = result
  } catch {
    if (!cancelled) error.value = true
  } finally {
    if (!cancelled) isLoading.value = false
  }
}, { immediate: true })

function formatDate(date) {
  return formatDisplayDate(date, locale.value, {
    dateStyle: 'medium',
    timeStyle: 'short',
  })
}
</script>

<template>
  <p v-if="!isDevelopment">{{ t('supportPages.inquiryPending') }}</p>
  <p v-else-if="isLoading" role="status">{{ t('supportPages.loading') }}</p>
  <p v-else-if="error" role="status">{{ t('supportPages.error') }}</p>
  <p v-else-if="!entries.length">{{ t('supportPages.noInquiries') }}</p>
  <ul v-else class="inquiry-history">
    <li v-for="entry in entries" :key="entry.id">
      <details>
        <summary>
          <strong>{{ entry.title }}</strong>
          <span class="notices-tag">{{ t(`supportPages.${entry.status}`) }}</span>
          <time class="notices-muted" :datetime="entry.createdAt">
            {{ formatDate(entry.createdAt) }}
          </time>
        </summary>
        <p class="inquiry-category">{{ t(`notices.${entry.category}`) }}</p>
        <p class="inquiry-content">{{ entry.content }}</p>
      </details>
    </li>
  </ul>
</template>

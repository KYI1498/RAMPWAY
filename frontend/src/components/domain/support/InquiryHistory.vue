<script setup>
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import PaginationBar from '../../ui/PaginationBar.vue'
import { usePagination } from '../../../composables/usePagination'
import { listMyInquiries, getMyInquiry } from '../../../services/member'
import { apiErrorMessage } from '../../../services/http'
import { useAuthStore } from '../../../stores/auth'
import { formatDisplayDate } from '../../../utils/displayDate'

const { t, locale } = useI18n()
const auth = useAuthStore()
const status = ref('')
const selected = ref(null)
const detail = ref(null)
const detailError = ref(null)
const pager = usePagination(async (params, signal) =>
  listMyInquiries(await auth.ensureMemberAccessToken(), params, signal), 10)
const { content, page, first, last, totalPages, isLoading, error } = pager

watch([() => auth.loginId, status], ([loginId, filter]) => {
  selected.value = null
  if (loginId) void pager.resetAndLoad({ status: filter || undefined })
}, { immediate: true })

watch(selected, async (id, _, onCleanup) => {
  detail.value = null
  detailError.value = null
  if (!id) return
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  try {
    const result = await getMyInquiry(await auth.ensureMemberAccessToken(), id, controller.signal)
    if (!controller.signal.aborted) detail.value = result
  } catch (reason) {
    if (!controller.signal.aborted) detailError.value = reason
  }
})

function changePage(next) {
  selected.value = null
  return pager.changePage(next, { status: status.value || undefined })
}
</script>

<template>
  <p v-if="!auth.loginId">{{ t('supportPages.loginRequired') }}</p>
  <template v-else>
    <label class="auth-field">
      {{ t('mypage.status') }}
      <select v-model="status">
        <option value="">{{ t('notices.all') }}</option>
        <option value="RECEIVED">{{ t('supportPages.received') }}</option>
        <option value="ANSWERED">{{ t('supportPages.answered') }}</option>
      </select>
    </label>
    <p v-if="isLoading">{{ t('supportPages.loading') }}</p>
    <p v-else-if="error" role="alert">{{ apiErrorMessage(error, t('supportPages.error')) }}</p>
    <p v-else-if="!content.length">{{ t('supportPages.noInquiries') }}</p>
    <ul v-else class="inquiry-history">
      <li v-for="item in content" :key="item.id">
        <button type="button" :aria-expanded="selected === item.id" @click="selected = selected === item.id ? null : item.id">
          {{ item.title }} · {{ t(item.status === 'ANSWERED' ? 'supportPages.answered' : 'supportPages.received') }}
        </button>
        <p>{{ formatDisplayDate(item.createdAt, locale) }}</p>
        <template v-if="selected === item.id">
          <p v-if="detailError" role="alert">{{ apiErrorMessage(detailError, t('supportPages.error')) }}</p>
          <template v-else-if="detail">
            <p class="inquiry-content">{{ detail.content }}</p>
            <p v-if="detail.answer" class="inquiry-content">{{ detail.answer.content }}</p>
          </template>
          <p v-else>{{ t('supportPages.loading') }}</p>
        </template>
      </li>
    </ul>
    <PaginationBar v-if="totalPages > 1" :page="page" :total-pages="totalPages" :first="first" :last="last" @change-page="changePage" />
  </template>
</template>

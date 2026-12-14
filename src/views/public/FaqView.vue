<script setup>
import { apiErrorMessage } from '../../services/http'
import { useButtonText } from '../../composables/useButtonText'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import SupportPageHeading from '../../components/layout/SupportPageHeading.vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import UiSearchBar from '../../components/ui/UiSearchBar.vue'
import { usePagination } from '../../composables/usePagination'
import { NOTICE_CATEGORIES } from '../../constants/notices'
import { getFaqAnswer, getFaqs } from '../../services/support'

const { t } = useI18n()
const route = useRoute()
const demo = computed(() => import.meta.env.DEV && route.query.demo === '1')
const categoryOptions = ['', ...NOTICE_CATEGORIES.filter(item => item !== 'GENERAL'), 'GENERAL']
const filters = ref({ category: '', keyword: '', searchField: 'TITLE_CONTENT' })
const keyword = ref('')
const searchField = ref('TITLE_CONTENT')
const openId = ref(null)
const answer = ref('')
const answerStatus = ref('')
const answerError = ref(null)
const searchOptions = computed(() => ['TITLE_CONTENT', 'TITLE', 'CONTENT'].map(value => ({
  value,
  label: t(`supportPages.${value}`),
})))
const {
  content,
  page,
  totalPages,
  first,
  last,
  isLoading,
  error,
  resetAndLoad,
  changePage,
} = usePagination(
  (params, signal) => getFaqs(params, { demo: demo.value, signal }),
)

const listStatus = computed(() => {
  if (isLoading.value) return 'loading'
  if (error.value) return 'error'
  return content.value.length ? '' : 'empty'
})

function filter(category = filters.value.category) {
  openId.value = null
  filters.value = {
    category,
    keyword: keyword.value.trim(),
    searchField: searchField.value,
  }
  return resetAndLoad(filters.value)
}

function movePage(nextPage) {
  openId.value = null
  return changePage(nextPage, filters.value)
}

watch(demo, () => filter(), { immediate: true })
watch(openId, async (id, _previous, onCleanup) => {
  answer.value = ''
  answerError.value = null
  answerStatus.value = ''
  const item = content.value.find(entry => entry.id === id)
  if (!item) return

  if (typeof item.answer === 'string') {
    answer.value = item.answer
    return
  }

  // 목록 응답에 답변이 없으면 상세를 조회하고, 다른 질문을 열 때 기존 요청을 취소한다.
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  answerStatus.value = 'loading'
  try {
    const result = await getFaqAnswer(id, controller.signal)
    if (controller.signal.aborted) return
    answer.value = result
    answerStatus.value = ''
  } catch (reason) {
    if (!controller.signal.aborted) {
      answerError.value = reason
      answerStatus.value = 'error'
    }
  }
})
const buttonText = useButtonText()
</script>

<template>
  <div class="notices-page">
    <SupportPageHeading
      :title="t('submenu.faq')"
      :description="t('supportPages.faqIntro')"
    />
    <div class="shell notices-content">
      <p v-if="demo" class="notices-muted">{{ t('supportPages.demoFaq') }}</p>
      <section class="support-list-card">
        <div
          class="notices-categories"
          role="group"
          :aria-label="t('notices.category')"
        >
          <button
            v-for="category in categoryOptions"
            :key="category"
            type="button"
            :aria-pressed="category === filters.category"
            @click="filter(category)"
          >
            {{ t(`notices.${category || 'all'}`) }}
          </button>
        </div>
        <div class="notices-search">
          <UiDropdown
            v-model="searchField"
            :label="t(`supportPages.${searchField}`)"
            :options="searchOptions"
          />
          <UiSearchBar
            v-model="keyword"
            :placeholder="t('notices.placeholder')"
            :button-label="buttonText('search', 'notices.search')"
            @search="filter()"
          />
        </div>
        <h2>{{ t('supportPages.questions') }}</h2>
        <p
          v-if="listStatus"
          class="notices-status"
          role="status"
        >
          {{ apiErrorMessage(error, t(`supportPages.${listStatus}`)) }}
        </p>
        <ul v-else class="faq-list">
          <li v-for="item in content" :key="item.id">
            <button
              class="faq-question"
              type="button"
              :aria-expanded="openId === item.id"
              :aria-controls="`faq-answer-${item.id}`"
              @click="openId = openId === item.id ? null : item.id"
            >
              <strong aria-hidden="true">Q</strong>
              <span>{{ item.question }}</span>
              <span class="faq-toggle-indicator" aria-hidden="true">
                {{ openId === item.id ? '▴' : '▾' }}
              </span>
            </button>
            <div
              v-show="openId === item.id"
              :id="`faq-answer-${item.id}`"
              class="faq-answer"
            >
              <strong aria-hidden="true">A</strong>
              <p v-if="answerStatus" role="status">{{ apiErrorMessage(answerError, t(`supportPages.${answerStatus}`)) }}</p>
              <p v-else>{{ answer }}</p>
            </div>
          </li>
        </ul>
        <PaginationBar
          v-if="!listStatus && totalPages > 1"
          :page="page"
          :total-pages="totalPages"
          :first="first"
          :last="last"
          @change-page="movePage"
        />
      </section>
    </div>
  </div>
</template>

<script setup>
import { apiErrorMessage } from '../../services/http'
import { useButtonText } from '../../composables/useButtonText'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import UiSearchBar from '../../components/ui/UiSearchBar.vue'
import UiTable from '../../components/ui/UiTable.vue'
import { usePagination } from '../../composables/usePagination'
import { NOTICE_CATEGORIES } from '../../constants/notices'
import { getNotice, getNotices } from '../../services/notices'
import { formatDisplayDate } from '../../utils/displayDate'

const route = useRoute()
const { t, locale } = useI18n()
const banner = `${import.meta.env.BASE_URL}home/ferry.png`
const demo = ref(false)
const id = computed(() => route.params.id)
const categories = [
  '',
  ...NOTICE_CATEGORIES.filter(value => value !== 'GENERAL'),
  'GENERAL',
]
const category = ref('')
const searchField = ref('TITLE_CONTENT')
const keyword = ref('')
const appliedSearch = ref({ keyword: '', searchField: 'TITLE_CONTENT' })
const detail = ref(null)
const detailStatus = ref('')
const detailError = ref(null)
const searchOptions = computed(() =>
  ['TITLE_CONTENT', 'TITLE', 'CONTENT'].map(value => ({
    value,
    label: t(`notices.${value}`),
  })),
)
const params = computed(() => ({
  category: category.value,
  ...appliedSearch.value,
}))
const {
  content,
  page,
  size,
  totalElements,
  totalPages,
  first,
  last,
  isLoading,
  error,
  changePage,
  resetAndLoad,
} = usePagination(
  (query, signal) => getNotices(query, { demo: demo.value, signal }),
)

const listStatus = computed(() => {
  if (isLoading.value) return 'loading'
  if (error.value) return 'error'
  return content.value.length ? '' : 'empty'
})

const columns = computed(() => [
  { key: 'number', label: t('resources.number') },
  { key: 'category', label: t('resources.category') },
  { key: 'title', label: t('notices.TITLE') },
  { key: 'publishedAt', label: t('notices.publishedDate') },
  { key: 'viewCount', label: t('notices.views') },
])
const rows = computed(() => content.value.map((notice, index) => ({
  ...notice,
  number: notice.isPinned ? t('notices.pinned') : totalElements.value - page.value * size.value - index,
})))

function categoryLabel(value) {
  const key = NOTICE_CATEGORIES.includes(value) ? value : 'GENERAL'
  return t(`notices.${key}`)
}

function selectCategory(value) {
  category.value = value
  return resetAndLoad(params.value)
}

function search() {
  appliedSearch.value = {
    keyword: keyword.value.trim(),
    searchField: searchField.value,
  }
  return resetAndLoad(params.value)
}

function formatDate(value) {
  return formatDisplayDate(value, locale.value, { dateStyle: 'medium' })
}

function formatViews(count) {
  return Number.isSafeInteger(count) && count >= 0
    ? new Intl.NumberFormat(locale.value).format(count)
    : '—'
}

watch(demo, () => resetAndLoad(params.value), { immediate: true })
watch([id, demo], async ([noticeId, usingDemo], _previous, onCleanup) => {
  detail.value = null
  if (!noticeId) return

  const controller = new AbortController()
  onCleanup(() => controller.abort())
  detailStatus.value = 'loading'
  detailError.value = null
  try {
    const result = await getNotice(noticeId, { demo: usingDemo, signal: controller.signal })
    if (controller.signal.aborted) return
    detail.value = result
    detailStatus.value = result ? '' : 'missing'
  } catch (reason) {
    if (!controller.signal.aborted) {
      detailError.value = reason
      detailStatus.value = reason.response?.status === 404 ? 'missing' : 'error'
    }
  }
}, { immediate: true })
const buttonText = useButtonText()
</script>

<template>
  <div class="notices-page">
    <header class="notices-hero">
      <img :src="banner" alt="" />
      <div class="shell notices-hero-copy">
        <div class="notices-breadcrumb">
          <RouterLink :to="{ name: 'home' }">{{ t('nav.home') }}</RouterLink>
          <span aria-hidden="true">›</span>
          <span>{{ t('nav.community') }}</span>
          <span aria-hidden="true">›</span>
          <span>{{ t('submenu.notices') }}</span>
        </div>
        <h1>{{ t('submenu.notices') }}</h1>
        <p>{{ t('notices.intro') }}</p>
      </div>
    </header>

    <div class="shell notices-content">
      <p v-if="demo" class="notices-muted">{{ t('notices.demo') }}</p>
      <section v-if="!id" class="support-list-card">
        <div
          class="notices-categories"
          role="group"
          :aria-label="t('notices.category')"
        >
          <button
            v-for="item in categories"
            :key="item"
            type="button"
            :aria-pressed="item === category"
            @click="selectCategory(item)"
          >
            {{ t(`notices.${item || 'all'}`) }}
          </button>
        </div>
        <div class="notices-search">
          <UiDropdown
            v-model="searchField"
            :label="t(`notices.${searchField}`)"
            :options="searchOptions"
          />
          <UiSearchBar
            v-model="keyword"
            :placeholder="t('notices.placeholder')"
            :button-label="buttonText('search', 'notices.search')"
            @search="search"
          />
        </div>
        <h2>{{ t('notices.list') }}</h2>
        <p
          v-if="listStatus"
          class="notices-status"
          role="status"
        >
          {{ apiErrorMessage(error, t(`notices.${listStatus}`)) }}
        </p>
        <UiTable v-else :columns="columns" :rows="rows">
          <template #cell-category="{ value }">
            {{ categoryLabel(value) }}
          </template>
          <template #cell-title="{ row, value }">
            <RouterLink
              class="support-table-title"
              :to="{
                name: 'notice-details',
                params: { id: row.id },
                query: route.query,
              }"
            >
              {{ value }}
            </RouterLink>
          </template>
          <template #cell-publishedAt="{ value }">
            <time :datetime="value">{{ formatDate(value) }}</time>
          </template>
          <template #cell-viewCount="{ value }">
            {{ formatViews(value) }}
          </template>
        </UiTable>
        <PaginationBar
          v-if="!isLoading && !error && totalPages > 1"
          :page="page"
          :total-pages="totalPages"
          :first="first"
          :last="last"
          @change-page="changePage($event, params)"
        />
      </section>

      <section v-else class="support-list-card">
        <article v-if="detail" class="notices-detail">
          <span class="notices-tag">{{ categoryLabel(detail.category) }}</span>
          <h2>{{ detail.title }}</h2>
          <dl class="notices-detail-meta notices-muted">
            <div v-if="detail.authorName">
              <dt>{{ t('notices.author') }}</dt>
              <dd>{{ detail.authorName }}</dd>
            </div>
            <div>
              <dt>{{ t('notices.publishedDate') }}</dt>
              <dd>
                <time :datetime="detail.publishedAt">
                  {{ formatDate(detail.publishedAt) }}
                </time>
              </dd>
            </div>
            <div>
              <dt>{{ t('notices.views') }}</dt>
              <dd>{{ formatViews(detail.viewCount) }}</dd>
            </div>
          </dl>
          <p class="notices-body">{{ detail.content }}</p>
        </article>
        <p
          v-else-if="detailStatus"
          class="notices-status"
          role="status"
        >
          {{ apiErrorMessage(detailError, t(`notices.${detailStatus}`)) }}
        </p>
        <RouterLink
          class="notices-back"
          :to="{ name: 'notices', query: route.query }"
        >
          {{ buttonText('backToList', 'notices.back') }}
        </RouterLink>
      </section>
    </div>
  </div>
</template>

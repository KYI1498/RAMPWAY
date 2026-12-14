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
import UiTable from '../../components/ui/UiTable.vue'
import { usePagination } from '../../composables/usePagination'
import { downloadResourceAttachment, getResource, getResources } from '../../services/resources'
import { formatDisplayDate } from '../../utils/displayDate'

const { t, locale } = useI18n()
const route = useRoute()
const id = computed(() => route.params.id)
const demo = computed(() => import.meta.env.DEV && route.query.demo === '1')
const categories = ['GUIDE', 'FORM', 'OTHER']
const filters = ref({ category: '', keyword: '', searchField: 'TITLE_CONTENT' })
const keyword = ref('')
const searchField = ref('TITLE_CONTENT')
const detail = ref(null)
const detailStatus = ref('')
const detailError = ref(null)
const downloadError = ref(null)
const downloading = ref(null)
const searchOptions = computed(() => ['TITLE_CONTENT', 'TITLE', 'CONTENT'].map(value => ({
  value,
  label: t(`notices.${value}`),
})))
const columns = computed(() => [
  { key: 'number', label: t('resources.number') },
  { key: 'category', label: t('resources.category') },
  { key: 'title', label: t('notices.TITLE') },
  { key: 'attachments', label: t('resources.attachments') },
  { key: 'publishedAt', label: t('notices.publishedDate') },
  { key: 'viewCount', label: t('notices.views') },
  { key: 'downloadCount', label: t('resources.downloadCount') },
])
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
  load,
} = usePagination(
  (params, signal) => getResources(params, { demo: demo.value, signal }),
)
const rows = computed(() => content.value.map((row, index) => ({
  ...row,
  number: totalElements.value - page.value * size.value - index,
})))

function search(category = filters.value.category) {
  filters.value = {
    category,
    keyword: keyword.value.trim(),
    searchField: searchField.value,
  }
  return resetAndLoad(filters.value)
}

function categoryLabel(category) {
  return t(`resources.${categories.includes(category) ? category : 'OTHER'}`)
}

function formatDate(value) {
  return formatDisplayDate(value, locale.value, { dateStyle: 'medium' }) || '—'
}

function formatCount(value) {
  return Number.isSafeInteger(value) && value >= 0
    ? new Intl.NumberFormat(locale.value).format(value)
    : '—'
}

function formatSize(bytes) {
  if (!Number.isFinite(bytes) || bytes < 0) return '—'
  if (bytes < 1024) return `${formatCount(bytes)} B`

  const formatter = new Intl.NumberFormat(locale.value, { maximumFractionDigits: 1 })
  return bytes < 1024 ** 2
    ? `${formatter.format(bytes / 1024)} KB`
    : `${formatter.format(bytes / 1024 ** 2)} MB`
}

async function download(file) {
  if (downloading.value !== null) return

  const resource = detail.value
  downloading.value = file.id
  downloadError.value = null
  try {
    const blob = await downloadResourceAttachment(file.id, demo.value)
    if (!(blob instanceof Blob)) throw new Error('Resource attachment unavailable')

    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = file.originalName
    document.body.append(link)
    link.click()
    link.remove()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (reason) {
    if (detail.value === resource) downloadError.value = reason
  } finally {
    downloading.value = null
  }
}

watch(demo, () => {
  page.value = 0
  if (!id.value) void load(filters.value)
}, { immediate: true })

watch([id, demo], async ([resourceId, usingDemo], previous, onCleanup) => {
  detail.value = null
  detailStatus.value = ''
  downloadError.value = null
  if (!resourceId) {
    if (previous?.[0] && previous?.[1] === usingDemo) void load(filters.value)
    return
  }

  const controller = new AbortController()
  onCleanup(() => controller.abort())
  detailStatus.value = 'loading'
  detailError.value = null
  try {
    const result = await getResource(resourceId, { demo: usingDemo, signal: controller.signal })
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
  <div class="notices-page resources-page">
    <SupportPageHeading
      :title="t('submenu.resources')"
      :description="t('resources.intro')"
    />
    <div class="shell notices-content">
      <p v-if="demo" class="notices-muted">{{ t('resources.demo') }}</p>
      <section v-if="!id" class="support-list-card">
        <div
          class="notices-categories"
          role="group"
          :aria-label="t('notices.category')"
        >
          <button
            v-for="category in ['', ...categories]"
            :key="category"
            type="button"
            :aria-pressed="filters.category === category"
            @click="search(category)"
          >
            {{ category ? categoryLabel(category) : t('notices.all') }}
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
            @search="search()"
          />
        </div>
        <p v-if="isLoading || error" class="notices-status" role="status">
          {{ apiErrorMessage(error, t(isLoading ? 'supportPages.loading' : 'supportPages.error')) }}
        </p>
        <UiTable v-else :columns="columns" :rows="rows" :empty-text="t('resources.empty')">
          <template #cell-category="{ value }">{{ categoryLabel(value) }}</template>
          <template #cell-title="{ row, value }">
            <RouterLink
              class="support-table-title"
              :to="{ name: 'resource-details', params: { id: row.id }, query: route.query }"
            >
              {{ value }}
            </RouterLink>
          </template>
          <template #cell-attachments="{ row }">
            <v-icon
              v-if="row.hasAttachments"
              icon="mdi-paperclip"
              :aria-label="t('resources.attachments')"
              role="img"
            />
            <span v-else>—</span>
          </template>
          <template #cell-publishedAt="{ value }">{{ formatDate(value) }}</template>
          <template #cell-viewCount="{ value }">{{ formatCount(value) }}</template>
          <template #cell-downloadCount="{ value }">{{ formatCount(value) }}</template>
        </UiTable>
        <PaginationBar
          v-if="!isLoading && !error && totalPages > 1"
          :page="page"
          :total-pages="totalPages"
          :first="first"
          :last="last"
          @change-page="changePage($event, filters)"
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
              <dd>{{ formatDate(detail.publishedAt) }}</dd>
            </div>
            <div>
              <dt>{{ t('notices.views') }}</dt>
              <dd>{{ formatCount(detail.viewCount) }}</dd>
            </div>
            <div>
              <dt>{{ t('resources.downloadCount') }}</dt>
              <dd>{{ formatCount(detail.downloadCount) }}</dd>
            </div>
          </dl>
          <p class="notices-body">{{ detail.content }}</p>
          <section v-if="detail.attachments?.length" class="resources-attachments">
            <h3>{{ t('resources.attachments') }}</h3>
            <ul>
              <li v-for="file in detail.attachments" :key="file.id">
                <v-icon icon="mdi-paperclip" aria-hidden="true" />
                <span>{{ file.originalName }}</span>
                <span class="notices-muted">{{ formatSize(file.fileSize) }}</span>
                <button
                  type="button"
                  class="auth-outline"
                  :disabled="downloading !== null"
                  @click="download(file)"
                >
                  {{ buttonText('download', 'resources.download') }}
                </button>
              </li>
            </ul>
            <div v-if="downloadError" class="notices-muted" role="status">
              {{ apiErrorMessage(downloadError, t('resources.downloadError')) }}
            </div>
          </section>
        </article>
        <p v-else-if="detailStatus" class="notices-status" role="status">
          {{ apiErrorMessage(detailError, t(detailStatus === 'missing' ? 'resources.missing' : `supportPages.${detailStatus}`)) }}
        </p>
        <RouterLink class="notices-back" :to="{ name: 'resources', query: route.query }">
          {{ buttonText('backToList', 'resources.back') }}
        </RouterLink>
      </section>
    </div>
  </div>
</template>

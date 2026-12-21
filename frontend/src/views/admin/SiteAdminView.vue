<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { VIcon } from 'vuetify/components'
import { adminRequest, adminError, dateLabel } from '../../services/adminData'
import AdminLayout from './AdminLayout.vue'
import AdminSectionView from './AdminSectionView.vue'
import AdminStatusChart from './AdminStatusChart.vue'

const route = useRoute()
const menu = [
  { id: 'dashboard', label: '대시보드', icon: 'mdi-view-dashboard-outline' },
  { id: 'reservations', label: '예약 관리', icon: 'mdi-calendar-blank-outline' },
  { id: 'inquiries', label: '1:1 문의', icon: 'mdi-message-text-outline' },
  { id: 'notices', label: '공지사항', icon: 'mdi-bullhorn-outline' },
  { id: 'faq', label: 'FAQ', icon: 'mdi-help-circle-outline' },
  { id: 'resources', label: '자료실', icon: 'mdi-folder-outline' },
  { id: 'members', label: '회원 관리', icon: 'mdi-account-group-outline' },
]
const active = computed(() => menu.find(item => item.id === route.query.section) ?? menu[0])
const restricted = computed(() => ['reservations', 'inquiries', 'members'].includes(active.value.id))
const cards = ref([])
const notices = ref([])
const error = ref('')
const loading = ref(false)
function destination(section) {
  return { name: 'site-admin', query: section === 'dashboard' ? {} : { section } }
}
onMounted(async () => {
  loading.value = true
  try {
    const sections = [['notices', '공지사항'], ['faqs', 'FAQ'], ['resources', '자료실']]
    const results = await Promise.all(sections.map(([path]) =>
      adminRequest('get', '/' + path, { params: { page: 0, size: 5 } })))
    cards.value = results.map((result, i) => ({
      label: sections[i][1], section: sections[i][0] === 'faqs' ? 'faq' : sections[i][0],
      value: result.totalElements ?? result.content?.length ?? 0,
    }))
    notices.value = (results[0].content ?? []).map(row => ({
      id: row.id, title: row.title, date: dateLabel(row.createdAt),
    }))
  } catch (e) { error.value = adminError(e) }
  finally { loading.value = false }
})
</script>

<template>
  <AdminLayout role="사이트 관리자"
    :title="active.id === 'dashboard' ? '사이트 관리자 대시보드' : active.label"
    :menu="menu" :active="active.id" :notifications="[]" :destination="destination">
    <template v-if="active.id === 'dashboard'">
      <p v-if="error" class="admin-panel" role="alert">{{ error }}</p>
      <p v-if="loading" role="status">게시물 현황을 불러오는 중입니다.</p>
      <div class="admin-metrics">
        <RouterLink v-for="card in cards" :key="card.section" class="admin-panel admin-metric"
          :to="destination(card.section)">
          <span class="admin-metric-icon blue"><VIcon icon="mdi-file-document-outline" size="28" /></span>
          <span><strong>{{ card.label }}</strong><b>{{ card.value }}건</b></span>
        </RouterLink>
      </div>
      <AdminStatusChart v-if="cards.length" title="게시물 현황" :items="cards" />
      <section class="admin-panel">
        <div class="admin-panel-heading">
          <h2>최근 공지사항</h2>
          <RouterLink :to="destination('notices')">더보기 <VIcon icon="mdi-chevron-right" /></RouterLink>
        </div>
        <ul class="admin-list">
          <li v-for="notice in notices" :key="notice.id" class="admin-list-row">
            <span>{{ notice.title }}</span><time>{{ notice.date }}</time>
          </li>
          <li v-if="!notices.length && !loading" class="admin-list-row">표시할 공지사항이 없습니다.</li>
        </ul>
      </section>
    </template>
    <section v-else-if="restricted" class="admin-panel" role="status">
      이 기능은 현재 백엔드에서 최고 관리자 권한으로 제한되어 있습니다.
    </section>
    <AdminSectionView v-else :key="active.id" :section="active.id" />
  </AdminLayout>
</template>

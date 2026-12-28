<script setup>
// 1. 화면 · AdminLayout
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { VIcon } from 'vuetify/components'
import { useUiStore } from '../../stores/ui'
import { useAdminAuthStore } from '../../stores/adminAuth'
import { formatDisplayDate } from '../../utils/displayDate'

const props = defineProps({
  role: { type: String, required: true },
  title: { type: String, required: true },
  menu: { type: Array, required: true },
  active: { type: String, required: true },
  notifications: { type: Array, default: () => [] },
  notificationError: { type: String, default: '' },
  notificationSource: { type: String, default: '' },
  destination: { type: Function, required: true },
})
const logo = `${import.meta.env.BASE_URL}brand/rampway-logo.png`
const notificationOpen = ref(false)
const router = useRouter()
const ui = useUiStore()
const adminAuth = useAdminAuthStore()
const loggingOut = ref(false)
const now = ref(new Date())
const clockFormat = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
})
const clockText = computed(() => clockFormat.format(now.value))
let clockTimer
onMounted(() => {
  clockTimer = window.setInterval(() => {
    now.value = new Date()
    if (!loggingOut.value && !adminAuth.adminAccessToken()) {
      adminAuth.clearSession()
      router.replace({ name: 'login', query: { returnTo: router.currentRoute.value.fullPath } })
    }
  }, 1000)
})
onUnmounted(() => window.clearInterval(clockTimer))
watch(() => props.active, () => { notificationOpen.value = false })

async function logout() {
  if (loggingOut.value) return
  loggingOut.value = true
  notificationOpen.value = false
  try {
    await adminAuth.endSession()
  } catch (error) {
    console.error('관리자 서버 로그아웃 실패', error)
  } finally {
    await router.replace({ name: 'login' })
    loggingOut.value = false
  }
}
</script>

<template>
  <div class="site-admin" :class="{ 'admin-dark': ui.isDark }" lang="ko" @keydown.esc="notificationOpen = false">
    <div class="admin-layout">
      <header class="admin-header">
        <span class="admin-header-role">{{ role }}</span>
        <div class="admin-account">
          <time class="admin-preview-date" :datetime="now.toISOString()">{{ clockText }}</time>
          <div class="admin-header-icons">
            <button class="admin-theme-toggle" type="button" :aria-label="ui.isDark ? '라이트 모드' : '다크 모드'" :title="ui.isDark ? '라이트 모드' : '다크 모드'" @click="ui.toggleTheme">
              <VIcon :icon="ui.isDark ? 'mdi-white-balance-sunny' : 'mdi-weather-night'" size="22" aria-hidden="true" />
            </button>
            <button class="admin-bell" type="button" :aria-label="`알림 ${notifications.length}건`" :aria-expanded="notificationOpen" aria-controls="admin-notifications" @click="notificationOpen = !notificationOpen">
              <VIcon icon="mdi-bell-outline" size="24" aria-hidden="true" />
              <span v-if="notifications.length" class="admin-bell-count" aria-hidden="true">{{ notifications.length }}</span>

            </button>
          </div>
          <span class="admin-account-name">{{ adminAuth.loginId }}</span>
          <button class="admin-logout" type="button" aria-label="로그아웃" title="로그아웃" :disabled="loggingOut" @click="logout">
            <VIcon icon="mdi-logout" size="20" aria-hidden="true" />
          </button>
          <section v-show="notificationOpen" id="admin-notifications" class="admin-panel admin-notifications">
            <h2>알림 <span>{{ notifications.length }}건</span></h2>
            <p v-if="notificationError" class="admin-notification-status" role="alert">{{ notificationError }}</p>
            <p v-else-if="!notificationSource" class="admin-notification-status">이 관리자 계정의 알림 목록은 아직 연동되지 않았습니다.</p>
            <p v-if="notificationSource" class="admin-notification-status">{{ notificationSource }}</p>
            <ul v-if="notifications.length">
              <li v-for="item in notifications" :key="item.id">
                <RouterLink v-if="item.to" :to="item.to" class="admin-notification-link" @click="notificationOpen = false">
                  <strong>{{ item.title }}</strong>
                  <span>{{ item.detail }}</span>
                  <small v-if="item.time">{{ item.timeLabel }} · {{ formatDisplayDate(item.time, 'ko-KR', { dateStyle: 'medium', timeStyle: 'short' }) }}</small>
                </RouterLink>
                <span v-else>{{ item.title || item }}</span>
              </li>
            </ul>
            <p v-else-if="notificationSource && !notificationError">표시할 알림이 없어요.</p>
          </section>
        </div>
      </header>
      <aside class="admin-sidebar">
        <RouterLink class="admin-brand" :to="destination('dashboard')">
          <img :src="logo" alt="램프웨이 관리자 대시보드" width="138" height="48" />
        </RouterLink>
        <nav class="admin-nav" :aria-label="role">
          <RouterLink v-for="item in menu" :key="item.id" :to="destination(item.id)" :aria-current="active === item.id ? 'page' : undefined" :class="{ 'is-active': active === item.id }" @click="notificationOpen = false">
            <VIcon :icon="item.icon" size="20" aria-hidden="true" />
            {{ item.label }}
          </RouterLink>
        </nav>
      </aside>
      <section class="admin-workspace" :class="{ 'admin-dashboard': active === 'dashboard' }" aria-labelledby="site-admin-title">
        <div v-if="active !== 'dashboard'" class="admin-heading">
          <h1 id="site-admin-title">{{ title }}</h1>
        </div>
        <slot />
      </section>
    </div>
  </div>
</template>

<style src="../../styles/layouts/admin.css"></style>
<style src="../../styles/layouts/admin-sidebar.css"></style>

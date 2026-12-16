<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { VIcon } from 'vuetify/components'
import { useUiStore } from '../../stores/ui'

const props = defineProps({
  role: { type: String, required: true },
  title: { type: String, required: true },
  menu: { type: Array, required: true },
  active: { type: String, required: true },
  notifications: { type: Array, required: true },
  destination: { type: Function, required: true },
})

const logo = `${import.meta.env.BASE_URL}brand/rampway-logo.png`
const notificationOpen = ref(false)
const route = useRoute()
const router = useRouter()
const ui = useUiStore()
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
  clockTimer = window.setInterval(() => { now.value = new Date() }, 1000)
})
onUnmounted(() => window.clearInterval(clockTimer))
const previewRoles = [
  { routeName: 'site-admin', label: '사이트 관리자' },
  { routeName: 'field-admin', label: '현장 관리자' },
  { routeName: 'vessel-admin', label: '선박 관리자' },
  { routeName: 'super-admin', label: '최종 관리자' },
]
watch(() => props.active, () => { notificationOpen.value = false })

function switchPreview(event) {
  notificationOpen.value = false
  return router.push({ name: event.target.value })
}

function exitPreview() {
  return router.replace({ name: 'home' })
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
            <button class="admin-theme-toggle" type="button" :aria-label="ui.isDark ? '라이트 모드' : '다크 모드'"
              :title="ui.isDark ? '라이트 모드' : '다크 모드'" @click="ui.toggleTheme">
              <VIcon :icon="ui.isDark ? 'mdi-white-balance-sunny' : 'mdi-weather-night'" size="22" aria-hidden="true" />
            </button>
            <button
              class="admin-bell"
              type="button"
              :aria-label="`알림 ${notifications.length}건`"
              :aria-expanded="notificationOpen"
              aria-controls="admin-notifications"
              @click="notificationOpen = !notificationOpen"
            >
              <VIcon icon="mdi-bell-outline" size="26" aria-hidden="true" />
              <span class="admin-bell-label" aria-hidden="true">알림</span>
              <span class="admin-bell-count" aria-hidden="true">{{ notifications.length }}</span>
            </button>
          </div>
          <select class="admin-preview-role" aria-label="미리 볼 관리자 화면" :value="route.name" @change="switchPreview">
            <option v-for="item in previewRoles" :key="item.routeName" :value="item.routeName">{{ item.label }}</option>
          </select>
          <button class="admin-logout" type="button" aria-label="미리보기 종료" title="미리보기 종료" @click="exitPreview">
            <VIcon icon="mdi-logout" size="20" aria-hidden="true" />
          </button>
          <section v-show="notificationOpen" id="admin-notifications" class="admin-panel admin-notifications">
            <h2>알림 <span>{{ notifications.length }}건</span></h2>
            <ul v-if="notifications.length">
              <li v-for="message in notifications" :key="message">
                <VIcon icon="mdi-bell-ring-outline" size="22" aria-hidden="true" />
                <span>{{ message }}</span>
              </li>
            </ul>
            <p v-else>표시할 알림이 없어요.</p>
          </section>
        </div>
      </header>
      <aside class="admin-sidebar">
        <RouterLink class="admin-brand" :to="destination('dashboard')">
          <img :src="logo" alt="램프웨이 관리자 대시보드" width="138" height="48" />
        </RouterLink>
        <nav class="admin-nav" :aria-label="role">
          <RouterLink
            v-for="item in menu"
            :key="item.id"
            :to="destination(item.id)"
            :aria-current="active === item.id ? 'page' : undefined"
            :class="{ 'is-active': active === item.id }"
            @click="notificationOpen = false"
          >
            <VIcon :icon="item.icon" size="20" aria-hidden="true" />
            {{ item.label }}
          </RouterLink>
        </nav>
      </aside>

      <section class="admin-workspace" aria-labelledby="site-admin-title">
        <div class="admin-heading">
          <h1 id="site-admin-title">{{ title }}</h1>
          <span class="admin-sample">로컬 미리보기</span>
        </div>

        <slot />
      </section>
    </div>
  </div>
</template>

<style src="./site-admin.css"></style>
<style src="./site-admin-sidebar-override.css"></style>

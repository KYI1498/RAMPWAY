<script setup>
import { ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { VIcon } from 'vuetify/components'
import { useAuthStore } from '../../stores/auth'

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
const auth = useAuthStore()
const router = useRouter()
watch(() => props.active, () => { notificationOpen.value = false })

function logout() {
  auth.endSession()
  return router.replace({ name: 'login' })
}
</script>

<template>
  <div class="site-admin" lang="ko" @keydown.esc="notificationOpen = false">
    <header class="admin-header">
      <RouterLink :to="destination('dashboard')">
        <img :src="logo" alt="램프웨이 관리자 대시보드" width="138" height="55" />
      </RouterLink>
      <div class="admin-account">
        <button
          class="admin-bell"
          type="button"
          :aria-label="`알림 ${notifications.length}건`"
          :aria-expanded="notificationOpen"
          aria-controls="admin-notifications"
          @click="notificationOpen = !notificationOpen"
        >
          <VIcon icon="mdi-bell-outline" size="25" />
          <span aria-hidden="true">{{ notifications.length }}</span>
        </button>
        <strong>{{ role }}</strong>
        <section v-show="notificationOpen" id="admin-notifications" class="admin-panel admin-notifications">
          <h2>알림</h2>
          <ul>
            <li v-for="message in notifications" :key="message">{{ message }}</li>
          </ul>
        </section>
      </div>
    </header>

    <div class="admin-layout">
      <aside class="admin-sidebar">
        <nav class="admin-nav" :aria-label="role">
          <RouterLink
            v-for="item in menu"
            :key="item.id"
            :to="destination(item.id)"
            :aria-current="active === item.id ? 'page' : undefined"
            :class="{ 'is-active': active === item.id }"
            @click="notificationOpen = false"
          >
            <VIcon :icon="item.icon" size="23" aria-hidden="true" />
            {{ item.label }}
          </RouterLink>
        </nav>
        <div class="admin-sidebar-footer">
          <button class="admin-logout" type="button" @click="logout">
            <VIcon icon="mdi-logout" size="21" aria-hidden="true" />
            로그아웃
          </button>
        </div>
      </aside>

      <section class="admin-workspace" aria-labelledby="site-admin-title">
        <div class="admin-heading">
          <h1 id="site-admin-title">{{ title }}</h1>
          <div class="admin-context">
            <span><VIcon icon="mdi-calendar-blank-outline" size="18" /> <time datetime="2026-12-14">2026.12.14</time></span>
            <span class="admin-sample">예시 데이터</span>
          </div>
        </div>

        <slot />
      </section>
    </div>
  </div>
</template>

<style src="./site-admin.css"></style>

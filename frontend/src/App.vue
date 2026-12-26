<script setup>
// 1. 앱의 최상위 화면과 라우터 표시
import { storeToRefs } from 'pinia'
import AppHeader from './components/layout/AppHeader.vue'
import ErrorDialog from './components/common/ErrorDialog.vue'
import AppFooter from './components/layout/AppFooter.vue'
import { useUiStore } from './stores/ui'

const uiStore = useUiStore()
const { isDark } = storeToRefs(uiStore)
</script>

<template>
  <v-app :theme="isDark ? 'rampwayDark' : 'rampwayLight'">
    <AppHeader v-if="!$route.meta.adminLayout && !$route.meta.displayBoard" />
    <v-main>
      <router-view />
    </v-main>
    <AppFooter v-if="!$route.meta.adminLayout && !$route.meta.displayBoard" />
    <ErrorDialog v-if="!$route.meta.displayBoard" />
  </v-app>
</template>

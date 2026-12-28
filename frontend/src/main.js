// 1. Vue 앱, 상태 저장소, 번역과 테마 초기화
import { createApp, watch } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import i18n from './plugins/i18n'
import formValidation from './plugins/formValidation'
import { loadButtonMessages } from './services/buttonMessages'
import vuetify from './plugins/vuetify'
import '@fontsource/noto-sans-kr/400.css'
import '@fontsource/noto-sans-kr/500.css'
import '@fontsource/noto-sans-kr/700.css'
import '@mdi/font/css/materialdesignicons.css'
import './styles/index.css'
import { useAuthStore } from './stores/auth'
import { useAdminAuthStore } from './stores/adminAuth'

const pinia = createPinia()
// 최초 라우트 권한 검사 전에 고객과 관리자 세션을 복원한다.
await Promise.allSettled([useAuthStore(pinia).restoreSession(), useAdminAuthStore(pinia).restoreSession()])
createApp(App).use(pinia).use(router).use(i18n).use(vuetify).use(formValidation).mount('#app')

// 관리자 미리보기는 고객 화면의 버튼 번역 API 없이 열린다.
void router.isReady().then(() => {
  watch([i18n.global.locale, () => router.currentRoute.value.meta.adminLayout], ([locale, adminLayout]) => {
    if (!adminLayout) void loadButtonMessages(locale)
  }, { immediate: true, flush: 'sync' })
})

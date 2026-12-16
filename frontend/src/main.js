import { createApp, watch } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import i18n from './plugins/i18n'
import { loadButtonMessages } from './services/buttonMessages'
import vuetify from './plugins/vuetify'
import '@fontsource/noto-sans-kr/400.css'
import '@fontsource/noto-sans-kr/500.css'
import '@fontsource/noto-sans-kr/700.css'
import '@mdi/font/css/materialdesignicons.css'
import './styles/index.css'

watch(i18n.global.locale, loadButtonMessages, { immediate: true, flush: 'sync' })

createApp(App).use(createPinia()).use(router).use(i18n).use(vuetify).mount('#app')

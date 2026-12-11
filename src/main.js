import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import i18n from './plugins/i18n'
import vuetify from './plugins/vuetify'
import '@fontsource/noto-sans-kr/400.css'
import '@fontsource/noto-sans-kr/500.css'
import '@fontsource/noto-sans-kr/700.css'
import '@mdi/font/css/materialdesignicons.css'
import './styles/index.css'

createApp(App).use(createPinia()).use(router).use(i18n).use(vuetify).mount('#app')

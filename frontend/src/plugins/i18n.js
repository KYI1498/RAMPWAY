import { watch } from 'vue'
import { createI18n } from 'vue-i18n'

const storageKey = 'rampway-locale'
const fallbackLocale = 'ko'
const availableLocales = ['ko', 'en', 'ja', 'zh']

const catalogs = import.meta.glob('../locales/*/*.json', {
  eager: true,
  import: 'default',
})

const messages = Object.fromEntries(
  availableLocales.map((locale) => {
    const prefix = `../locales/${locale}/`
    const files = Object.entries(catalogs)
      .filter(([path]) => path.startsWith(prefix))
      .map(([, content]) => content)

    return [locale, Object.assign({}, ...files)]
  }),
)

const savedLocale = localStorage.getItem(storageKey)
const locale = availableLocales.includes(savedLocale) ? savedLocale : fallbackLocale

const i18n = createI18n({
  legacy: false,
  locale,
  fallbackLocale,
  messages,
})

watch(
  i18n.global.locale,
  (language) => {
    document.documentElement.lang = language === 'zh' ? 'zh-Hans' : language
    localStorage.setItem(storageKey, language)
  },
  { immediate: true, flush: 'sync' },
)

export default i18n

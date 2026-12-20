import { useI18n } from 'vue-i18n'
import { buttonMessages } from '../services/buttonMessages'

export function useButtonText() {
  const { locale, t } = useI18n({ useScope: 'global' })

  return (key, fallbackKey) => buttonMessages.get(locale.value)?.get(key) ?? t(fallbackKey)
}

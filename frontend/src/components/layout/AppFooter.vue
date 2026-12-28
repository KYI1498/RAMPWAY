<script setup>
// 1. 화면 구성 요소 · AppFooter
import { useI18n } from 'vue-i18n'
import { faqRoute } from '../../constants/navigation'
const { t } = useI18n()
</script>

<template>
  <footer class="app-footer">
    <div class="shell footer-inner">
      <strong>RAMPWAY</strong>
      <nav :aria-label="t('footer.label')">
        <RouterLink to="/terms">{{ t('footer.terms') }}</RouterLink>
        <RouterLink to="/privacy">{{ t('footer.privacy') }}</RouterLink>
        <RouterLink :to="faqRoute">{{ t('footer.faq') }}</RouterLink>
      </nav>
      <p>{{ t('footer.copyright') }}</p>
    </div>
  </footer>
</template>

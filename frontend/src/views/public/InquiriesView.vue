<script setup>
import { useButtonText } from '../../composables/useButtonText'
import { computed, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import SupportPageHeading from '../../components/layout/SupportPageHeading.vue'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import { NOTICE_CATEGORIES } from '../../constants/notices'
import { useAuthStore } from '../../stores/auth'
import { createInquiry } from '../../services/member'
import { apiErrorMessage } from '../../services/http'

const { t } = useI18n()
const auth = useAuthStore()
const form = reactive({ category: 'GENERAL', title: '', content: '' })
const status = ref('')
const pending = ref(false)
const error = ref(null)
const categories = computed(() => NOTICE_CATEGORIES.map(value => ({
  value,
  label: t(`notices.${value}`),
})))

async function submitInquiry() {
  if (!auth.loginId || pending.value) return
  pending.value = true
  error.value = null
  status.value = ''

  try {
    await createInquiry(await auth.ensureMemberAccessToken(), {
      category: form.category, title: form.title.trim(), content: form.content.trim(),
    })
    form.title = ''
    form.content = ''
    status.value = 'received'
  } catch (reason) {
    error.value = reason
  } finally {
    pending.value = false
  }
}
const buttonText = useButtonText()
</script>

<template>
  <div class="notices-page">
    <SupportPageHeading
      :title="t('supportPages.inquiries')"
      :description="t('supportPages.inquiryIntro')"
    />
    <div class="shell notices-content">
      <section v-if="!auth.loginId" class="support-card support-login-required">
        <p>{{ t('supportPages.loginRequired') }}</p>
        <RouterLink class="auth-primary mypage-action" :to="{ name: 'login', query: { returnTo: 'inquiries' } }">
          {{ buttonText('login', 'nav.login') }}
        </RouterLink>
      </section>
      <template v-else>
        <section class="support-card">
          <h2>{{ t('supportPages.write') }}</h2>
          <RouterLink class="auth-feedback" to="/privacy" target="_blank">{{ t('footer.privacy') }}</RouterLink>
          <form class="support-inquiry-form" @submit.prevent="submitInquiry">
            <fieldset>
              <legend>{{ t('resources.category') }}</legend>
              <UiDropdown
                v-model="form.category"
                :label="t(`notices.${form.category}`)"
                :options="categories"
              />
            </fieldset>
            <label class="auth-field">
              {{ t('notices.TITLE') }}
              <input v-model="form.title" maxlength="200" required />
            </label>
            <label class="auth-field">
              {{ t('notices.CONTENT') }}
              <textarea v-model="form.content" maxlength="4000" rows="7" required />
            </label>
            <button class="auth-primary mypage-action" type="submit" :disabled="pending">
              {{ buttonText('submitInquiry', 'supportPages.submit') }}
            </button>
            <p v-if="status || error" role="status">{{ apiErrorMessage(error, t(status ? `supportPages.${status}` : 'supportPages.error')) }}</p>
          </form>
        </section>
      </template>
    </div>
  </div>
</template>


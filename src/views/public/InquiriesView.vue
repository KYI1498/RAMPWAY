<script setup>
import { computed, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import SupportPageHeading from '../../components/layout/SupportPageHeading.vue'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import { NOTICE_CATEGORIES } from '../../constants/notices'
import { useAuthStore } from '../../stores/auth'
import { submitDemoInquiry } from '../../services/support'

const { t } = useI18n()
const auth = useAuthStore()
const isDevelopment = import.meta.env.DEV
const form = reactive({ category: 'GENERAL', title: '', content: '' })
const submitting = ref(false)
const status = ref('')
const categories = computed(() => NOTICE_CATEGORIES.map(value => ({
  value,
  label: t(`notices.${value}`),
})))

async function submitInquiry() {
  if (submitting.value || !auth.loginId || !isDevelopment) return

  const title = form.title.trim()
  const content = form.content.trim()
  if (!title || !content) {
    status.value = 'required'
    return
  }

  submitting.value = true
  try {
    const result = await submitDemoInquiry(auth.loginId, {
      category: form.category,
      title,
      content,
    })
    if (!result) {
      status.value = 'inquiryPending'
      return
    }
    Object.assign(form, { category: 'GENERAL', title: '', content: '' })
    status.value = 'demoReceived'
  } catch {
    status.value = 'error'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="notices-page">
    <SupportPageHeading
      :title="t('supportPages.inquiries')"
      :description="t('supportPages.inquiryIntro')"
    />
    <div class="shell notices-content">
      <section v-if="!auth.loginId" class="support-card">
        <p>{{ t('supportPages.loginRequired') }}</p>
        <RouterLink class="auth-primary mypage-action" :to="{ name: 'login', query: { returnTo: 'inquiries' } }">
          {{ t('nav.login') }}
        </RouterLink>
      </section>
      <template v-else>
        <section class="support-card">
          <h2>{{ t('supportPages.write') }}</h2>
          <p v-if="!isDevelopment">{{ t('supportPages.inquiryPending') }}</p>
          <form v-else class="support-inquiry-form" @submit.prevent="submitInquiry">
            <p class="notices-muted">{{ t('supportPages.demoInquiry') }}</p>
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
            <button class="auth-primary mypage-action" type="submit" :disabled="submitting">
              {{ t('supportPages.submit') }}
            </button>
            <p v-if="status" role="status">{{ t(`supportPages.${status}`) }}</p>
          </form>
        </section>
      </template>
    </div>
  </div>
</template>

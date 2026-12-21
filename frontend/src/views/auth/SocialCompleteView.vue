<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { useButtonText } from '../../composables/useButtonText'
import { loginErrorPresentation, showErrorDialog, systemErrorKey } from '../../services/errorPresentation'
import { finishSocialSession, linkSocialSession } from '../../services/socialAuth'
import { useAuthStore } from '../../stores/auth'
import LegalAgreements from '../../components/legal/LegalAgreements.vue'
import { legalReady, requiredConsents, isConsentMismatch } from '../../services/legal'

const { t } = useI18n()
const buttonText = useButtonText()
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const step = ref(null)
const busy = ref(false)
const error = ref(null)
const failed = ref(Boolean(route.query.errorCode))
const agreed = ref([])
const inlineError = ref(null)

const termsReady = legalReady
const canSignUp = computed(() => termsReady && ['TERMS', 'PRIVACY'].every(type => agreed.value.includes(type)))
// 주소의 nextStep 값 대신 서버의 일회용 세션 교환 결과로 화면을 결정한다.
async function finish(consents) {
  if (busy.value) return
  busy.value = true
  error.value = null
  failed.value = false
  try {
    const result = await finishSocialSession(consents)
    if (result.nextStep === 'LOGIN' && result.tokens?.accessToken) {
      auth.acceptSession(result.tokens)
      await router.replace({ name: 'member-home' })
    } else if (['SIGNUP', 'LINK'].includes(result.nextStep)) {
      step.value = result.nextStep
    } else {
      failed.value = true
    }
  } catch (reason) {
    error.value = reason
    if (isConsentMismatch(reason)) agreed.value = []
    failed.value = true
    if (!isConsentMismatch(reason)) showErrorDialog(systemErrorKey(reason))
  } finally {
    busy.value = false
  }
}

function signUp() {
  if (canSignUp.value) void finish(requiredConsents())
}

// 이메일이 같은 기존 계정은 사용자가 직접 로그인한 뒤 연결한다.
async function linkAccount(event) {
  if (busy.value) return
  const fields = new FormData(event.currentTarget)
  busy.value = true
  failed.value = false
  error.value = null
  inlineError.value = null
  try {
    if (fields.has('loginId')) {
      await auth.signIn({ loginId: fields.get('loginId').trim(), password: fields.get('password') })
    }
    await linkSocialSession(auth.memberAccessToken())
    await router.replace({ name: 'member-home' })
  } catch (reason) {
    const presentation = loginErrorPresentation(reason)
    if (presentation.inline) inlineError.value = presentation.inline
    else showErrorDialog(presentation.dialog)
  } finally {
    busy.value = false
  }
}

const callbackError = computed(() => ({
  SOCIAL_AUTH_CANCELLED: 'socialCanceled',
  SOCIAL_EMAIL_REQUIRED: 'socialEmailRequired',
})[route.query.errorCode] ?? 'socialError')

onMounted(() => {
  if (!failed.value) void finish()
  else if (!['SOCIAL_AUTH_CANCELLED', 'SOCIAL_EMAIL_REQUIRED'].includes(route.query.errorCode)) {
    showErrorDialog(systemErrorKey({ response: { data: { code: route.query.errorCode } } }))
  }
})
</script>

<template>
  <section class="auth-page">
    <h1>{{ t(step === 'SIGNUP' ? 'nav.join' : 'nav.login') }}</h1>
    <div class="auth-panel">
      <form v-if="step === 'SIGNUP'" @submit.prevent="signUp">
        <h2>{{ t('auth.agreements') }}</h2>
        <LegalAgreements v-model="agreed" :disabled="busy" />
        <p v-if="!termsReady" role="status">{{ t('legal.pending') }}</p>
        <p v-if="isConsentMismatch(error)" role="alert">{{ t('legal.versionChanged') }}</p>
        <button class="auth-primary" type="submit" :disabled="!canSignUp || busy">
          {{ buttonText('signup', 'nav.join') }}
        </button>
      </form>
      <form v-else-if="step === 'LINK'" @submit.prevent="linkAccount" @input="inlineError = null">
        <p>{{ t('auth.socialLinkExisting') }}</p>
        <template v-if="!auth.memberAccessToken()">
          <label class="auth-field">
            {{ t('auth.loginId') }}
            <input name="loginId" autocomplete="username" maxlength="50" required />
          </label>
          <label class="auth-field">
            {{ t('auth.password') }}
            <input name="password" type="password" autocomplete="current-password" required />
          </label>
        </template>
        <p v-if="inlineError" class="auth-login-error" role="alert">{{ t('errors.' + inlineError) }}</p>
        <button class="auth-primary" type="submit" :disabled="busy">{{ t('auth.socialLink') }}</button>
      </form>
      <p v-if="busy" role="status">{{ t('auth.socialChecking') }}</p>
      <p v-if="failed && !error && (!route.query.errorCode || ['SOCIAL_AUTH_CANCELLED', 'SOCIAL_EMAIL_REQUIRED'].includes(route.query.errorCode))" class="auth-login-error" role="alert">{{ t(`auth.${callbackError}`) }}</p>
      <RouterLink v-if="!busy" class="auth-switch" :to="{ name: 'login' }">
        {{ buttonText('backToLogin', 'nav.login') }}
      </RouterLink>
    </div>
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { useButtonText } from '../../composables/useButtonText'
import { apiErrorMessage } from '../../services/http'
import { finishSocialSession, linkSocialSession } from '../../services/socialAuth'
import { useAuthStore } from '../../stores/auth'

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

// 승인된 문서의 링크와 버전을 배포 설정에서 가져온다.
const terms = [
  { type: 'TERMS', label: 'terms', url: legalUrl(import.meta.env.VITE_SOCIAL_TERMS_URL),
    version: import.meta.env.VITE_SOCIAL_TERMS_VERSION?.trim() },
  { type: 'PRIVACY', label: 'socialPrivacy', url: legalUrl(import.meta.env.VITE_SOCIAL_PRIVACY_URL),
    version: import.meta.env.VITE_SOCIAL_PRIVACY_VERSION?.trim() },
]
const termsReady = terms.every(term => term.url && term.version && term.version.length <= 50)
const canSignUp = computed(() => termsReady && agreed.value.length === terms.length)

function legalUrl(value) {
  if (!value?.trim()) return null
  try {
    const url = new URL(value, window.location.origin)
    return ['http:', 'https:'].includes(url.protocol) ? url.href : null
  } catch {
    return null
  }
}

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
    failed.value = true
  } finally {
    busy.value = false
  }
}

function signUp() {
  if (canSignUp.value) void finish(terms.map(term => ({
    documentType: term.type, documentVersion: term.version,
  })))
}

// 이메일이 같은 기존 계정은 사용자가 직접 로그인한 뒤 연결한다.
async function linkAccount(event) {
  if (busy.value) return
  const fields = new FormData(event.currentTarget)
  busy.value = true
  failed.value = false
  error.value = null
  try {
    if (fields.has('loginId')) {
      await auth.signIn({ loginId: fields.get('loginId').trim(), password: fields.get('password') })
    }
    await linkSocialSession(auth.memberAccessToken())
    await router.replace({ name: 'member-home' })
  } catch (reason) {
    error.value = reason
    failed.value = true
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
})
</script>

<template>
  <section class="auth-page">
    <h1>{{ t(step === 'SIGNUP' ? 'nav.join' : 'nav.login') }}</h1>
    <div class="auth-panel">
      <form v-if="step === 'SIGNUP'" @submit.prevent="signUp">
        <h2>{{ t('auth.agreements') }}</h2>
        <ul class="auth-terms">
          <li v-for="term in terms" :key="term.type" class="auth-term">
            <label class="auth-check">
              <input v-model="agreed" type="checkbox" :value="term.type" :disabled="!termsReady || busy" />
              {{ t(`auth.${term.label}`) }} <strong>{{ t('auth.required') }}</strong>
            </label>
            <a v-if="term.url" :href="term.url" target="_blank" rel="noopener noreferrer">
              {{ buttonText('readTerms', 'auth.readTerms') }}
            </a>
          </li>
        </ul>
        <p v-if="!termsReady" role="status">{{ t('auth.termsPending') }}</p>
        <button class="auth-primary" type="submit" :disabled="!canSignUp || busy">
          {{ buttonText('signup', 'nav.join') }}
        </button>
      </form>
      <form v-else-if="step === 'LINK'" @submit.prevent="linkAccount">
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
        <button class="auth-primary" type="submit" :disabled="busy">{{ t('auth.socialLink') }}</button>
      </form>
      <p v-if="busy" role="status">{{ t('auth.socialChecking') }}</p>
      <p v-if="failed" role="alert">{{ apiErrorMessage(error, t(`auth.${callbackError}`)) }}</p>
      <RouterLink v-if="!busy" class="auth-switch" :to="{ name: 'login' }">
        {{ buttonText('backToLogin', 'nav.login') }}
      </RouterLink>
    </div>
  </section>
</template>

<script setup>
// 1. 화면 · AccountRecoveryView
import { useButtonText } from '../../composables/useButtonText'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import { recoverAccount, resetPassword } from '../../services/auth'
import { apiErrorMessage } from '../../services/http'
import { isValidPassword } from '../../utils/passwordPolicy'

const props = defineProps({
  kind: { type: String, required: true },
})
const { t } = useI18n()
const route = useRoute()
const isIdLookup = computed(() => props.kind === 'id')
const status = ref('')
const token = ref('')
const pending = ref(false)
const requestError = ref(null)

watch(() => props.kind, () => {
  status.value = ''
  requestError.value = null
  token.value = ''
}, { flush: 'sync' })

// 재설정 토큰은 메모리로 옮긴 뒤 현재 브라우저 주소에서 제거한다.
watch([() => props.kind, () => route.hash], ([kind, hash]) => {
  if (kind !== 'password' || !hash.startsWith('#token=')) return
  const received = new URLSearchParams(hash.slice(1)).get('token')
  window.history.replaceState(window.history.state, '', window.location.pathname + window.location.search)
  if (received) token.value = received
}, { immediate: true })

async function submitRecovery(event) {
  if (pending.value) return

  const form = new FormData(event.currentTarget)
  const kind = props.kind
  pending.value = true
  requestError.value = null

  try {
    const reply = await recoverAccount({
      kind,
      identifier: form.get('identifier').trim(),
      email: form.get('email').trim(),
    })
    if (kind !== props.kind) return

    status.value = reply.status
  } catch (error) {
    if (kind !== props.kind) return
    requestError.value = error
    status.value = error.response?.status === 429 ? 'recoveryRateLimited' : 'loginUnavailable'
  } finally {
    pending.value = false
  }
}

async function submitReset(event) {
  if (pending.value) return

  const form = new FormData(event.currentTarget)
  const newPassword = form.get('password')
  requestError.value = null
  if (!isValidPassword(newPassword)) {
    status.value = 'recoveryPasswordInvalid'
    return
  }
  if (newPassword !== form.get('confirmation')) {
    status.value = 'mismatch'
    return
  }

  pending.value = true
  try {
    const reply = await resetPassword({ token: token.value, newPassword })
    status.value = reply.status
    token.value = ''
  } catch (error) {
    requestError.value = error
    const code = error.response?.data?.code
    if (code === 'INVALID_RESET_TOKEN') {
      token.value = ''
      status.value = 'resetExpired'
    } else {
      status.value = code === 'INVALID_PASSWORD' ? 'recoveryPasswordInvalid' : 'loginUnavailable'
    }
  } finally {
    pending.value = false
  }
}
const buttonText = useButtonText()
</script>

<template>
  <section class="auth-page">
    <h1>{{ t(isIdLookup ? 'auth.findId' : 'auth.findPassword') }}</h1>
    <div class="auth-panel auth-panel--login">
      <form v-if="!token && !['resetComplete', 'passwordChanged'].includes(status)" :key="kind" @submit.prevent="submitRecovery">
        <label class="auth-field">
          {{ t(isIdLookup ? 'auth.name' : 'auth.loginId') }}
          <input name="identifier" :autocomplete="isIdLookup ? 'name' : 'username'" maxlength="50" required />
        </label>
        <label class="auth-field">
          {{ t('auth.accountEmail') }}
          <input name="email" type="email" autocomplete="email" maxlength="255" required />
        </label>
        <button class="auth-primary" type="submit" :disabled="pending">
          {{ isIdLookup ? buttonText('sendIdEmail', 'auth.sendIdEmail') : buttonText('sendResetEmail', 'auth.sendResetEmail') }}
        </button>
      </form>
      <form v-else-if="token" @submit.prevent="submitReset">
          <label class="auth-field">
          {{ t('auth.newPassword') }}
          <input name="password" type="password" autocomplete="new-password" minlength="8" required />
        </label>
        <p class="auth-field-message auth-field-rule auth-field-message--error" role="status">
          <v-icon icon="mdi-alert-circle-outline" size="16" aria-hidden="true" />
          <span>{{ t('auth.signupPasswordRule') }}</span>
        </p>
        <label class="auth-field">
          {{ t('auth.confirmation') }}
          <input name="confirmation" type="password" autocomplete="new-password" minlength="8" required />
        </label>
        <button class="auth-primary" type="submit" :disabled="pending">{{ buttonText('resetPassword', 'auth.resetAction') }}</button>
      </form>
      <div class="auth-feedback" role="status">
        <p v-if="status">{{ apiErrorMessage(requestError, t(`auth.${status}`)) }}</p>
      </div>
      <RouterLink class="auth-switch" :to="{ name: 'login' }">{{ buttonText('backToLogin', 'auth.backToLogin') }}</RouterLink>
    </div>
  </section>
</template>

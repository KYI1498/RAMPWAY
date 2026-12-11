<script setup>
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { recoverAccount, resetPassword } from '../../services/auth'

const props = defineProps({
  kind: { type: String, required: true },
})
const { t } = useI18n()
const isDevelopment = import.meta.env.DEV
const isIdLookup = computed(() => props.kind === 'id')
const status = ref('')
const token = ref('')
const loginId = ref('')
const pending = ref(false)

watch(() => props.kind, () => {
  status.value = ''
  token.value = ''
  loginId.value = ''
})

async function submitRecovery(event) {
  const form = new FormData(event.currentTarget)
  const kind = props.kind
  pending.value = true

  try {
    const reply = await recoverAccount({
      kind,
      identifier: form.get('identifier').trim(),
      email: form.get('email').trim(),
    })
    if (kind !== props.kind) return

    status.value = reply.status
    token.value = reply.token ?? ''
    loginId.value = reply.loginId ?? ''
  } catch {
    status.value = 'loginUnavailable'
  } finally {
    pending.value = false
  }
}

async function submitReset(event) {
  const form = new FormData(event.currentTarget)
  const newPassword = form.get('password')
  if (newPassword !== form.get('confirmation')) {
    status.value = 'mismatch'
    return
  }

  pending.value = true
  try {
    const reply = await resetPassword({ token: token.value, newPassword })
    status.value = reply.status
    token.value = ''
  } catch {
    status.value = 'loginUnavailable'
  } finally {
    pending.value = false
  }
}
</script>

<template>
  <section class="auth-page">
    <h1>{{ t(isIdLookup ? 'auth.findId' : 'auth.findPassword') }}</h1>
    <div class="auth-panel auth-panel--login">
      <p v-if="isDevelopment" class="auth-feedback">
        {{ t(isIdLookup ? 'auth.demoFindId' : 'auth.demoReset') }}
      </p>
      <form v-if="!token && status !== 'resetComplete'" :key="kind" @submit.prevent="submitRecovery">
        <label class="auth-field">
          {{ t(isIdLookup ? 'auth.name' : 'auth.loginId') }}
          <input name="identifier" :autocomplete="isIdLookup ? 'name' : 'username'" maxlength="50" required />
        </label>
        <label class="auth-field">
          {{ t('auth.accountEmail') }}
          <input name="email" type="email" autocomplete="email" maxlength="255" required />
        </label>
        <button class="auth-primary" type="submit" :disabled="pending">
          {{ t(isIdLookup ? 'auth.sendIdEmail' : 'auth.sendResetEmail') }}
        </button>
      </form>
      <form v-else-if="token" @submit.prevent="submitReset">
        <p class="auth-feedback">{{ t('auth.demoMail') }}</p>
        <label class="auth-field">
          {{ t('auth.newPassword') }}
          <input name="password" type="password" autocomplete="new-password" minlength="8" required />
        </label>
        <label class="auth-field">
          {{ t('auth.confirmation') }}
          <input name="confirmation" type="password" autocomplete="new-password" minlength="8" required />
        </label>
        <button class="auth-primary" type="submit" :disabled="pending">{{ t('auth.resetAction') }}</button>
      </form>
      <div class="auth-feedback" role="status">
        <p v-if="status">{{ t(`auth.${status}`) }}</p>
        <p v-if="loginId">{{ t('auth.demoFoundId', { id: loginId }) }}</p>
      </div>
      <RouterLink class="auth-switch" :to="{ name: 'login' }">{{ t('auth.backToLogin') }}</RouterLink>
    </div>
  </section>
</template>

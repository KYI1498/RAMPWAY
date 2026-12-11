<script setup>
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { login } from '../../services/auth'
import { useAuthStore } from '../../stores/auth'
import { bookingLookupRoute } from '../../constants/booking'

const { t } = useI18n()
const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const isDevelopment = import.meta.env.DEV
const showPassword = ref(false)
const submitting = ref(false)
const message = ref('')
const providers = [
  { id: 'google', icon: 'mdi-google' },
  { id: 'naver', mark: 'N' },
  { id: 'kakao', icon: 'mdi-chat' },
]

async function submitLogin(event) {
  const form = new FormData(event.currentTarget)
  submitting.value = true
  message.value = ''

  try {
    const result = await login({
      loginId: form.get('loginId').trim(),
      password: form.get('password'),
    })

    if (!result.member) {
      message.value = result.status
      return
    }

    auth.startDemoSession(result.member)
    const destination = route.query.returnTo === 'inquiries' ? 'inquiries' : 'member-home'
    await router.replace(route.query.returnTo === 'booking-lookup' ? bookingLookupRoute : { name: destination })
  } catch {
    message.value = 'loginUnavailable'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <section class="auth-page">
    <h1>{{ t('nav.login') }}</h1>
    <div class="auth-panel auth-panel--login">
      <p v-if="isDevelopment" class="auth-feedback">
        {{ t('auth.demoCredentials', { id: 'test', password: 'password1!' }) }}
      </p>
      <form @submit.prevent="submitLogin">
        <label class="auth-field">
          {{ t('auth.loginId') }}
          <input name="loginId" autocomplete="username" maxlength="50" required />
        </label>
        <div class="auth-field">
          <label for="login-password">{{ t('auth.password') }}</label>
          <div class="auth-password">
            <input
              id="login-password"
              name="password"
              :type="showPassword ? 'text' : 'password'"
              autocomplete="current-password"
              required
            />
            <button
              type="button"
              :aria-label="t(showPassword ? 'auth.hidePassword' : 'auth.showPassword')"
              @click="showPassword = !showPassword"
            >
              <v-icon :icon="showPassword ? 'mdi-eye-off-outline' : 'mdi-eye-outline'" />
            </button>
          </div>
        </div>
        <button class="auth-primary" type="submit" :disabled="submitting">{{ t('nav.login') }}</button>
      </form>
      <div class="auth-recovery">
        <RouterLink :to="{ name: 'find-id' }">{{ t('auth.findId') }}</RouterLink>
        <RouterLink :to="{ name: 'find-password' }">{{ t('auth.findPassword') }}</RouterLink>
      </div>
      <p class="auth-divider">{{ t('auth.or') }}</p>
      <div class="auth-social">
        <button
          v-for="provider in providers"
          :key="provider.id"
          :class="`auth-social--${provider.id}`"
          type="button"
          @click="message = 'socialPending'"
        >
          <v-icon v-if="provider.icon" :icon="provider.icon" aria-hidden="true" />
          <span v-else aria-hidden="true">{{ provider.mark }}</span>
          {{ t(`auth.${provider.id}`) }}
        </button>
      </div>
      <p v-if="message" class="auth-feedback" role="status">{{ t(`auth.${message}`) }}</p>
      <RouterLink class="auth-switch" :to="{ name: 'signup' }">{{ t('nav.join') }}</RouterLink>
    </div>
  </section>
</template>

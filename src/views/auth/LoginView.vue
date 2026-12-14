<script setup>
import { useButtonText } from '../../composables/useButtonText'
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'

const { t } = useI18n()
const isDevelopment = import.meta.env.DEV
const showPassword = ref(false)
const message = ref('')
const providers = [
  { id: 'google', icon: 'mdi-google' },
  { id: 'naver', mark: 'N' },
  { id: 'kakao', icon: 'mdi-chat' },
]

function submitLogin() {
  message.value = 'loginPending'
}
const buttonText = useButtonText()
</script>

<template>
  <section class="auth-page">
    <h1>{{ t('nav.login') }}</h1>
    <div class="auth-panel auth-panel--login">
      <RouterLink v-if="isDevelopment" :to="{ name: 'my-page', query: { demo: '1' } }">
        {{ t('auth.myPage') }} · {{ t('auth.demoMember') }}
      </RouterLink>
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
              :aria-label="showPassword ? buttonText('hidePassword', 'auth.hidePassword') : buttonText('showPassword', 'auth.showPassword')"
              @click="showPassword = !showPassword"
            >
              <v-icon :icon="showPassword ? 'mdi-eye-off-outline' : 'mdi-eye-outline'" />
            </button>
          </div>
        </div>
        <button class="auth-primary" type="submit">{{ buttonText('login', 'nav.login') }}</button>
      </form>
      <div class="auth-recovery">
        <RouterLink :to="{ name: 'find-id' }">{{ buttonText('findId', 'auth.findId') }}</RouterLink>
        <RouterLink :to="{ name: 'find-password' }">{{ buttonText('findPassword', 'auth.findPassword') }}</RouterLink>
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
      <RouterLink class="auth-switch" :to="{ name: 'signup' }">{{ buttonText('signup', 'nav.join') }}</RouterLink>
    </div>
  </section>
</template>

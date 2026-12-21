<script setup>
import { adminReturnTarget } from '../../utils/adminNavigation'
import { useAdminAuthStore } from '../../stores/adminAuth'
import { useButtonText } from '../../composables/useButtonText'
import { nextTick, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { loginErrorPresentation, showErrorDialog } from '../../services/errorPresentation'
import { useAuthStore } from '../../stores/auth'
import { socialAuthorizeUrl } from '../../services/socialAuth'

const { t } = useI18n()
const showPassword = ref(false)
const loginError = ref(null)
const submitting = ref(false)
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const providers = [
  { id: 'google', icon: 'mdi-google' },
  { id: 'naver', mark: 'N' },
  { id: 'kakao', icon: 'mdi-chat' },
]

async function submitLogin(event) {
  if (submitting.value) return
  const form = new FormData(event.currentTarget)
  const loginId = String(form.get('loginId') || '').trim()
  const password = String(form.get('password') || '')
  loginError.value = null
  if (!loginId || !password) {
    loginError.value = 'loginRequired'
    const target = event.currentTarget.elements[!loginId ? 'loginId' : 'password']
    await nextTick()
    target.focus()
    return
  }
  submitting.value = true
  try {
    const destination = await auth.signIn({
      loginId,
      password,
    })
    if (destination.name !== 'member-home') {
      const target = adminReturnTarget(route.query.returnTo, useAdminAuthStore().role)
      await router.replace(target ?? destination)
      return
    }
    await router.push(route.query.returnTo === 'booking'
      ? { name: 'booking', query: { from: route.query.from, to: route.query.to, date: route.query.date } }
      : ['inquiries', 'booking-lookup', 'my-page'].includes(route.query.returnTo)
        ? { name: route.query.returnTo }
        : { name: 'member-home' })
  } catch (error) {
    const presentation = loginErrorPresentation(error)
    if (presentation.inline) loginError.value = presentation.inline
    else showErrorDialog(presentation.dialog)
  } finally {
    submitting.value = false
  }
}
function startSocialLogin(provider) {
  window.location.assign(socialAuthorizeUrl(provider))
}
const buttonText = useButtonText()
</script>

<template>
  <section class="auth-page">
    <h1>{{ t('nav.login') }}</h1>
    <p v-if="route.query.registered === '1'" role="status">{{ t('auth.signupCompleted') }}</p>
    <div class="auth-panel auth-panel--login">
      <form novalidate @submit.prevent="submitLogin" @input="loginError = null">
        <label class="auth-field">
          {{ t('auth.loginId') }}
          <input name="loginId" autocomplete="username" maxlength="50" required :aria-describedby="loginError === 'loginRequired' ? 'login-input-error' : undefined" />
        </label>
        <div class="auth-field">
          <label for="login-password">{{ t('auth.password') }}</label>
          <div class="auth-password">
            <input id="login-password" name="password" :type="showPassword ? 'text' : 'password'" autocomplete="current-password" required :aria-describedby="loginError === 'loginRequired' ? 'login-input-error' : undefined" />
            <button type="button" :aria-label="showPassword ? buttonText('hidePassword', 'auth.hidePassword') : buttonText('showPassword', 'auth.showPassword')" @click="showPassword = !showPassword">
              <v-icon :icon="showPassword ? 'mdi-eye-off-outline' : 'mdi-eye-outline'" />
            </button>
          </div>
        </div>
        <p v-if="loginError" id="login-input-error" class="auth-login-error" role="alert">{{ t('errors.' + loginError) }}</p>
        <button class="auth-primary" type="submit" :disabled="submitting">{{ buttonText('login', 'nav.login') }}</button>
      </form>
      <div class="auth-recovery">
        <RouterLink :to="{ name: 'find-id' }">{{ buttonText('findId', 'auth.findId') }}</RouterLink>
        <RouterLink :to="{ name: 'find-password' }">{{ buttonText('findPassword', 'auth.findPassword') }}</RouterLink>
      </div>
      <p class="auth-divider">{{ t('auth.or') }}</p>
      <div class="auth-social">
        <button v-for="provider in providers" :key="provider.id" :class="`auth-social--${provider.id}`" type="button" @click="startSocialLogin(provider.id)">
          <v-icon v-if="provider.icon" :icon="provider.icon" aria-hidden="true" />
          <span v-else aria-hidden="true">{{ provider.mark }}</span>
          {{ t(`auth.${provider.id}`) }}
        </button>
      </div>
      <RouterLink class="auth-switch" :to="{ name: 'signup' }">{{ buttonText('signup', 'nav.join') }}</RouterLink>
    </div>
  </section>
</template>

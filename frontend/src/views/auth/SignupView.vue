<script setup>
import { useButtonText } from '../../composables/useButtonText'
import { computed, nextTick, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { apiErrorMessage } from '../../services/http'
import LegalAgreements from '../../components/legal/LegalAgreements.vue'
import { legalReady, requiredConsents, isConsentMismatch } from '../../services/legal'
import { checkLoginIdAvailability, requestSignupEmailCode, verifySignupEmailCode, signupMember } from '../../services/auth'

const { t } = useI18n()
const step = ref(1)
const agreementHeading = ref(null)
const detailsHeading = ref(null)
const agreed = ref([])
const message = ref('')
const error = ref(null)
const pending = ref(false)
const form = ref(null)
const emailProof = ref(null)
const challenge = ref(null)
const code = ref('')
const router = useRouter()
const policyReady = legalReady
const allAgreed = computed(() => ['TERMS', 'PRIVACY'].every(type => agreed.value.includes(type)))
const fields = [
  { id: 'loginId', autocomplete: 'username', max: 50, required: true },
  { id: 'name', autocomplete: 'name', max: 50, required: true },
  { id: 'password', type: 'password', autocomplete: 'new-password', required: true },
  { id: 'confirmation', type: 'password', autocomplete: 'new-password', required: true },
  { id: 'email', type: 'email', autocomplete: 'email', max: 255, required: true },
  { id: 'phone', type: 'tel', autocomplete: 'tel', max: 20, required: true },
  { id: 'birthDate', type: 'date', autocomplete: 'bday' },
]
async function changeStep(nextStep) {
  step.value = nextStep
  message.value = ''
  await nextTick()
  ;(nextStep === 1 ? agreementHeading.value : detailsHeading.value)?.focus()
}

async function run(action) {
  if (pending.value) return
  pending.value = true
  message.value = ''
  error.value = null
  try {
    await action()
  } catch (reason) {
    error.value = reason
    if (isConsentMismatch(reason)) {
      agreed.value = []
      step.value = 1
      message.value = 'consentVersionChanged'
    }
  } finally {
    pending.value = false
  }
}

function invalidateEmail() {
  challenge.value = null
  emailProof.value = null
  code.value = ''
}

function checkId() {
  const input = form.value.elements.namedItem('loginId')
  if (!input.reportValidity()) return
  return run(async () => {
    const result = await checkLoginIdAvailability(input.value.trim())
    message.value = result.available ? 'signupIdAvailable' : 'signupIdTaken'
  })
}

function sendCode() {
  const input = form.value.elements.namedItem('email')
  if (!input.reportValidity()) return
  return run(async () => {
    const email = input.value.trim()
    invalidateEmail()
    const result = await requestSignupEmailCode(email)
    challenge.value = { ...result, email }
    message.value = 'signupCodeSent'
  })
}

function verifyCode() {
  if (!challenge.value || !/^\d{6}$/.test(code.value)) return

  return run(async () => {
    const { challengeId, email } = challenge.value
    const result = await verifySignupEmailCode(challengeId, code.value)
    emailProof.value = { ...result, email }
    message.value = 'signupEmailVerified'
  })
}

function submitSignup(event) {
  if (!policyReady || !allAgreed.value) return
  const fields = new FormData(event.currentTarget)
  const email = fields.get('email').trim()
  if (fields.get('password') !== fields.get('confirmation')) {
    error.value = null
    message.value = 'mismatch'
    return
  }
  if (emailProof.value?.email !== email || !(Date.parse(emailProof.value.expiresAt) > Date.now())) {
    error.value = null
    message.value = 'signupEmailRequired'
    return
  }

  return run(async () => {
    await signupMember({
      loginId: fields.get('loginId').trim(), name: fields.get('name').trim(),
      password: fields.get('password'), email, phoneNumber: fields.get('phone').trim(),
      birthDate: fields.get('birthDate') || null, gender: fields.get('gender') || null,
      consents: requiredConsents(), emailVerificationToken: emailProof.value.emailVerificationToken,
    })
    await router.replace({ name: 'login', query: { registered: '1' } })
  })
}
const buttonText = useButtonText()
</script>

<template>
  <section class="auth-page">
    <h1>{{ t('nav.join') }}</h1>
    <ol class="auth-steps">
      <li :aria-current="step === 1 ? 'step' : undefined"><span>1</span>{{ t('auth.agreements') }}</li>
      <li :aria-current="step === 2 ? 'step' : undefined"><span>2</span>{{ t('auth.details') }}</li>
    </ol>
    <div v-show="step === 1" class="auth-panel">
      <h2 ref="agreementHeading" tabindex="-1">{{ t('auth.memberTerms') }}</h2>
      <LegalAgreements v-model="agreed" :disabled="pending" />
      <p v-if="!policyReady" role="status">{{ t('legal.pending') }}</p>
      <p v-if="message === 'consentVersionChanged'" role="alert">{{ t('legal.versionChanged') }}</p>
      <button class="auth-primary" type="button" :disabled="!allAgreed || !policyReady" @click="changeStep(2)">
        {{ buttonText('next', 'auth.next') }}
      </button>
    </div>
    <div v-show="step === 2" class="auth-panel">
      <h2 ref="detailsHeading" tabindex="-1">{{ t('auth.details') }}</h2>
      <form ref="form" @submit.prevent="submitSignup">
        <fieldset :disabled="pending">
        <div class="auth-form-grid">
          <label v-for="field in fields" :key="field.id" class="auth-field">
            {{ t(`auth.${field.id}`) }}
            <input
              :name="field.id"
              :type="field.type ?? 'text'"
              :autocomplete="field.autocomplete"
              :maxlength="field.max"
              :required="field.required"
              @input="field.id === 'email' && invalidateEmail()"
            />
          </label>
          <label class="auth-field">
            {{ t('auth.gender') }}
            <select name="gender" autocomplete="sex">
              <option value="">{{ t('auth.select') }}</option>
              <option value="female">{{ t('auth.female') }}</option>
              <option value="male">{{ t('auth.male') }}</option>
            </select>
          </label>
        </div>
        <div class="auth-actions">
          <button type="button" class="auth-outline" @click="checkId">{{ t('auth.signupCheckId') }}</button>
          <button type="button" class="auth-outline" @click="sendCode">{{ buttonText('sendCode', 'auth.signupSendCode') }}</button>
          <label v-if="challenge && !emailProof" class="auth-field">
            {{ t('auth.signupCode') }}
            <input v-model.trim="code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" />
          </label>
          <button v-if="challenge && !emailProof" type="button" class="auth-outline" @click="verifyCode">{{ t('auth.signupVerify') }}</button>
          <button class="auth-outline" type="button" @click="changeStep(1)">{{ buttonText('back', 'auth.back') }}</button>
          <button class="auth-primary" type="submit">{{ buttonText('signup', 'nav.join') }}</button>
        </div>
        <p v-if="message || error" class="auth-feedback" role="status">{{ apiErrorMessage(error, message ? t(`auth.${message}`) : t('auth.loginUnavailable')) }}</p>
        </fieldset>
      </form>
    </div>
    <RouterLink class="auth-switch" :to="{ name: 'login' }">{{ buttonText('login', 'nav.login') }}</RouterLink>
  </section>
</template>

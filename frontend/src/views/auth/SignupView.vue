<script setup>
// 1. 화면 · SignupView
import { useButtonText } from '../../composables/useButtonText'
import { computed, nextTick, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { apiErrorMessage } from '../../services/http'
import LegalAgreements from '../../components/legal/LegalAgreements.vue'
import { isValidPassword } from '../../utils/passwordPolicy'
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
const emailInput = ref(null)
const emailProof = ref(null)
const challenge = ref(null)
const code = ref('')
const loginIdChecked = ref(false)
const idStatus = ref('')
const passwordValue = ref('')
const passwordMismatch = ref(false)
const passwordInvalid = ref(false)
const emailStatus = ref('')
const router = useRouter()
const policyReady = legalReady
const allAgreed = computed(() => ['TERMS', 'PRIVACY'].every(type => agreed.value.includes(type)))
const isEmailVerified = computed(() => Boolean(emailProof.value))
const isPasswordRuleMet = computed(() => isValidPassword(passwordValue.value))
const passwordRuleState = computed(() => {
  if (!passwordValue.value) return passwordInvalid.value ? 'error' : 'error-hint'
  return isPasswordRuleMet.value ? 'success' : 'error'
})
const passwordRuleIcon = computed(() => ({
  'error-hint': 'mdi-alert-circle-outline',
  error: 'mdi-alert-circle',
  success: 'mdi-check-circle-outline',
})[passwordRuleState.value])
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

function invalidateLoginId() {
  loginIdChecked.value = false
  idStatus.value = ''
}

function clearPasswordMismatch() {
  passwordMismatch.value = false
  passwordInvalid.value = false
}

// 2. 전화번호 입력 형식 변환
function formatPhoneInput(event) {
  const input = event.target
  const digits = input.value.replace(/\D/g, '').slice(0, 11)
  if (!digits) {
    input.value = ''
    return
  }

  if (digits.startsWith('02')) {
    const middleLength = digits.length > 10 ? 4 : 3
    input.value = digits.length <= 2
      ? digits
      : digits.length <= 2 + middleLength
        ? `${digits.slice(0, 2)}-${digits.slice(2)}`
        : `${digits.slice(0, 2)}-${digits.slice(2, 2 + middleLength)}-${digits.slice(2 + middleLength)}`
    return
  }

  input.value = digits.length <= 3
    ? digits
    : digits.length <= 7
      ? `${digits.slice(0, 3)}-${digits.slice(3)}`
      : `${digits.slice(0, 3)}-${digits.slice(3, 7)}-${digits.slice(7)}`
}

function invalidateEmail(focusInput = false) {
  challenge.value = null
  emailProof.value = null
  code.value = ''
  emailStatus.value = ''
  if (focusInput) nextTick(() => emailInput.value?.focus())
}

// 3. ID 확인
function checkId() {
  if (loginIdChecked.value) return
  const input = form.value.elements.namedItem('loginId')
  if (!input.reportValidity()) return
  return run(async () => {
    const result = await checkLoginIdAvailability(input.value.trim())
    loginIdChecked.value = Boolean(result.available)
    idStatus.value = result.available ? 'available' : 'taken'
  })
}

function sendCode() {
  if (isEmailVerified.value) return
  const input = form.value.elements.namedItem('email')
  if (!input.reportValidity()) return
  return run(async () => {
    const email = input.value.trim()
    invalidateEmail()
    const result = await requestSignupEmailCode(email)
    challenge.value = { ...result, email }
    emailStatus.value = 'sent'
  })
}

function verifyCode() {
  if (!challenge.value || !/^\d{6}$/.test(code.value)) return

  return run(async () => {
    const { challengeId, email } = challenge.value
    const result = await verifySignupEmailCode(challengeId, code.value)
    emailProof.value = { ...result, email }
    emailStatus.value = 'verified'
  })
}

function submitSignup(event) {
  if (!policyReady || !allAgreed.value) return
  const fields = new FormData(event.currentTarget)
  const email = fields.get('email').trim()
  if (!isPasswordRuleMet.value) {
    error.value = null
    passwordInvalid.value = true
    event.currentTarget.elements.namedItem('password')?.focus()
    return
  }
  passwordInvalid.value = false
  if (fields.get('password') !== fields.get('confirmation')) {
    error.value = null
    passwordMismatch.value = true
    event.currentTarget.elements.namedItem('confirmation')?.focus()
    return
  }
  passwordMismatch.value = false
  if (emailProof.value?.email !== email || !(Date.parse(emailProof.value.expiresAt) > Date.now())) {
    error.value = null
    emailStatus.value = 'required'
    event.currentTarget.elements.namedItem('email')?.focus()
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
    <div v-show="step === 1" class="auth-panel auth-panel--signup">
      <h2 ref="agreementHeading" tabindex="-1">{{ t('auth.memberTerms') }}</h2>
      <LegalAgreements v-model="agreed" :disabled="pending" />
      <p v-if="!policyReady" class="auth-feedback legal-status" role="status">{{ t('legal.pending') }}</p>
      <p v-if="message === 'consentVersionChanged'" class="auth-login-error legal-status" role="alert">{{ t('legal.versionChanged') }}</p>
      <button class="auth-primary" type="button" :disabled="!allAgreed || !policyReady" @click="changeStep(2)">
        {{ buttonText('next', 'auth.next') }}
      </button>
    </div>
    <div v-show="step === 2" class="auth-panel auth-panel--signup">
      <h2 ref="detailsHeading" tabindex="-1">{{ t('auth.details') }}</h2>
      <form ref="form" @submit.prevent="submitSignup">
        <fieldset class="auth-fieldset" :disabled="pending">
          <div class="auth-form-grid">
            <div class="auth-field auth-field--wide">
              <label for="signup-loginId">{{ t('auth.loginId') }}</label>
              <div class="auth-input-group">
                <input
                  id="signup-loginId"
                  name="loginId"
                  autocomplete="username"
                  maxlength="50"
                  required
                  :class="{ 'is-verified': idStatus === 'available', 'is-error': idStatus === 'taken' }"
                  @input="invalidateLoginId()"
                />
                <button type="button" class="auth-outline" :disabled="loginIdChecked" @click="checkId">
                  {{ t(loginIdChecked ? 'auth.signupIdChecked' : 'auth.signupCheckId') }}
                </button>
              </div>
              <p v-if="idStatus === 'available'" class="auth-field-message auth-field-message--success" role="status">
                {{ t('auth.signupIdAvailable') }}
              </p>
              <p v-else-if="idStatus === 'taken'" class="auth-field-message auth-field-message--error" role="alert">
                {{ t('auth.signupIdTaken') }}
              </p>
              <p v-else class="auth-field-message auth-field-rule auth-field-message--error" role="status">
                <v-icon icon="mdi-alert-circle-outline" size="16" aria-hidden="true" />
                <span>{{ t('auth.signupLoginIdRule') }}</span>
              </p>
            </div>
            <div class="auth-field">
              <label for="signup-password">{{ t('auth.password') }}</label>
              <input
                id="signup-password"
                v-model="passwordValue"
                name="password"
                type="password"
                autocomplete="new-password"
                minlength="8"
                required
                :aria-describedby="'signup-password-rule'"
                :class="{ 'is-verified': passwordRuleState === 'success', 'is-error': passwordRuleState === 'error' }"
                @input="clearPasswordMismatch()"
              />
              <p
                id="signup-password-rule"
                class="auth-field-message auth-field-rule"
                :class="passwordRuleState === 'success' ? 'auth-field-message--success' : 'auth-field-message--error'"
                :role="passwordRuleState === 'error' ? 'alert' : 'status'"
              >
                <v-icon :icon="passwordRuleIcon" size="16" aria-hidden="true" />
                <span>{{ t('auth.signupPasswordRule') }}</span>
              </p>
            </div>
            <div class="auth-field">
              <label for="signup-confirmation">{{ t('auth.confirmation') }}</label>
              <input
                id="signup-confirmation"
                name="confirmation"
                type="password"
                autocomplete="new-password"
                required
                :class="{ 'is-error': passwordMismatch }"
                @input="clearPasswordMismatch()"
              />
              <p v-if="passwordMismatch" class="auth-field-message auth-field-message--error" role="alert">
                {{ t('auth.mismatch') }}
              </p>
            </div>
            <label class="auth-field">
              {{ t('auth.name') }}
              <input name="name" autocomplete="name" maxlength="50" required />
            </label>
            <label class="auth-field">
              {{ t('auth.phone') }}
              <input name="phone" type="tel" autocomplete="tel" maxlength="13" required @input="formatPhoneInput" />
            </label>
            <div class="auth-field auth-field--wide">
              <label for="signup-email">{{ t('auth.email') }}</label>
              <div class="auth-input-group">
                <input
                  id="signup-email"
                  ref="emailInput"
                  name="email"
                  type="email"
                  autocomplete="email"
                  maxlength="255"
                  required
                  :readonly="isEmailVerified"
                  :class="{ 'is-verified': isEmailVerified, 'is-error': emailStatus === 'required' }"
                  @input="!isEmailVerified && invalidateEmail()"
                />
                <button type="button" class="auth-outline" :disabled="isEmailVerified" @click="sendCode">
                  {{ isEmailVerified ? t('auth.signupEmailDone') : buttonText('sendCode', 'auth.signupSendCode') }}
                </button>
              </div>
              <p v-if="emailStatus === 'verified'" class="auth-field-message auth-field-message--success" role="status">
                <span>{{ t('auth.signupEmailVerified') }}</span>
                <button type="button" class="auth-field-action" @click="invalidateEmail(true)">
                  {{ t('auth.signupChangeEmail') }}
                </button>
              </p>
              <p v-else-if="emailStatus === 'sent'" class="auth-field-message auth-field-message--info" role="status">
                {{ t('auth.signupCodeSent') }}
              </p>
              <p v-else-if="emailStatus === 'required'" class="auth-field-message auth-field-message--error" role="alert">
                {{ t('auth.signupEmailRequired') }}
              </p>
            </div>
            <div v-if="challenge && !emailProof" class="auth-field auth-field--wide">
              <label for="signup-code">{{ t('auth.signupCode') }}</label>
              <div class="auth-input-group">
                <input id="signup-code" v-model.trim="code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" />
                <button type="button" class="auth-outline" @click="verifyCode">{{ t('auth.signupVerify') }}</button>
              </div>
            </div>
            <label class="auth-field">
              {{ t('auth.birthDate') }}
              <input name="birthDate" type="date" autocomplete="bday" />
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
          <p v-if="error" class="auth-alert auth-alert--error" role="alert">{{ apiErrorMessage(error, t('auth.loginUnavailable')) }}</p>
          <div class="auth-actions auth-actions--split">
            <button class="auth-outline" type="button" @click="changeStep(1)">{{ buttonText('back', 'auth.back') }}</button>
            <button class="auth-primary" type="submit">{{ buttonText('signup', 'nav.join') }}</button>
          </div>
        </fieldset>
      </form>
    </div>
    <RouterLink class="auth-switch" :to="{ name: 'login' }">{{ buttonText('login', 'nav.login') }}</RouterLink>
  </section>
</template>

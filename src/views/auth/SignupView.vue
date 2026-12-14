<script setup>
import { useButtonText } from '../../composables/useButtonText'
import { computed, nextTick, ref } from 'vue'
import { useI18n } from 'vue-i18n'

const { t } = useI18n()
const step = ref(1)
const stepHeading = ref(null)
const agreed = ref([])
const openTerms = ref('')
const message = ref('')
const terms = ['terms', 'privacyPurpose', 'privacyCollection', 'privacyRetention']
const fields = [
  { id: 'loginId', autocomplete: 'username', max: 50, required: true },
  { id: 'name', autocomplete: 'name', max: 50, required: true },
  { id: 'password', type: 'password', autocomplete: 'new-password', required: true },
  { id: 'confirmation', type: 'password', autocomplete: 'new-password', required: true },
  { id: 'email', type: 'email', autocomplete: 'email', max: 255, required: true },
  { id: 'phone', type: 'tel', autocomplete: 'tel', max: 20, required: true },
  { id: 'birthDate', type: 'date', autocomplete: 'bday' },
]
const allAgreed = computed({
  get: () => agreed.value.length === terms.length,
  set: (checked) => { agreed.value = checked ? [...terms] : [] },
})

async function changeStep(nextStep) {
  step.value = nextStep
  message.value = ''
  await nextTick()
  stepHeading.value?.focus()
}

function submitSignup(event) {
  const fields = new FormData(event.currentTarget)
  message.value = fields.get('password') === fields.get('confirmation')
    ? 'signupPending'
    : 'mismatch'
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
    <div v-if="step === 1" class="auth-panel">
      <h2 ref="stepHeading" tabindex="-1">{{ t('auth.memberTerms') }}</h2>
      <label class="auth-check auth-check--all">
        <input v-model="allAgreed" type="checkbox" :indeterminate.prop="agreed.length > 0 && !allAgreed" />
        {{ t('auth.agreeAll') }}
      </label>
      <ul class="auth-terms">
        <li v-for="term in terms" :key="term">
          <div class="auth-term">
            <label class="auth-check">
              <input v-model="agreed" type="checkbox" :value="term" />
              {{ t(`auth.${term}`) }} <strong>{{ t('auth.required') }}</strong>
            </label>
            <button
              class="auth-outline"
              type="button"
              :aria-expanded="openTerms === term"
              :aria-controls="`term-${term}`"
              @click="openTerms = openTerms === term ? '' : term"
            >
              {{ buttonText('readTerms', 'auth.readTerms') }}
            </button>
          </div>
          <p v-show="openTerms === term" :id="`term-${term}`" class="auth-feedback">
            {{ t('auth.termsPending') }}
          </p>
        </li>
      </ul>
      <button class="auth-primary" type="button" :disabled="!allAgreed" @click="changeStep(2)">
        {{ buttonText('next', 'auth.next') }}
      </button>
    </div>
    <div v-else class="auth-panel">
      <h2 ref="stepHeading" tabindex="-1">{{ t('auth.details') }}</h2>
      <form @submit.prevent="submitSignup">
        <div class="auth-form-grid">
          <label v-for="field in fields" :key="field.id" class="auth-field">
            {{ t(`auth.${field.id}`) }}
            <input
              :name="field.id"
              :type="field.type ?? 'text'"
              :autocomplete="field.autocomplete"
              :maxlength="field.max"
              :required="field.required"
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
          <button class="auth-outline" type="button" @click="changeStep(1)">{{ buttonText('back', 'auth.back') }}</button>
          <button class="auth-primary" type="submit">{{ buttonText('signup', 'nav.join') }}</button>
        </div>
        <p v-if="message" class="auth-feedback" role="status">{{ t(`auth.${message}`) }}</p>
      </form>
    </div>
    <RouterLink class="auth-switch" :to="{ name: 'login' }">{{ buttonText('login', 'nav.login') }}</RouterLink>
  </section>
</template>

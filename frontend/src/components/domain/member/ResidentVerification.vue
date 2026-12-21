<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useButtonText } from '../../../composables/useButtonText'
import { listPorts } from '../../../services/catalogs'
import { apiErrorMessage } from '../../../services/http'
import { applyForResidentVerification, getMyResidentVerification } from '../../../services/member'
import { useAuthStore } from '../../../stores/auth'
import { formatDisplayDate } from '../../../utils/displayDate'

const { t, locale } = useI18n()
const buttonText = useButtonText()
const auth = useAuthStore()
const controller = new AbortController()
const status = ref(null)
const ports = ref([])
const portId = ref('')
const loading = ref(false)
const saving = ref(false)
const loadError = ref(null)
const submitError = ref(null)
const application = computed(() => status.value?.application)
const eligibility = computed(() => status.value?.eligibility)
const pending = computed(() => application.value?.status === 'PENDING')
const activePorts = computed(() => ports.value.filter(port => port.status === 'ACTIVE'))
const portName = id => ports.value.find(port => port.id === id)?.name ?? `#${id}`

async function loadPorts() {
  const result = []
  for (let page = 0, last = false; !last;) {
    const response = await listPorts(page, controller.signal)
    result.push(...response.content)
    last = response.last || page + 1 >= response.totalPages
    page++
  }
  return result
}

async function load() {
  loading.value = true
  loadError.value = null
  try {
    const token = await auth.ensureMemberAccessToken()
    const [current, catalog] = await Promise.all([
      getMyResidentVerification(token, controller.signal),
      loadPorts(),
    ])
    status.value = current ?? {}
    ports.value = catalog
    portId.value = current?.application?.portId ?? current?.eligibility?.portId ?? ''
  } catch (error) {
    if (!controller.signal.aborted) loadError.value = error
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (saving.value || pending.value || !activePorts.value.some(port => port.id === portId.value)) return
  saving.value = true
  submitError.value = null
  try {
    const token = await auth.ensureMemberAccessToken()
    if (controller.signal.aborted) return
    status.value = await applyForResidentVerification(token, portId.value)
  } catch (error) {
    if (controller.signal.aborted) return
    submitError.value = error
    // 다른 탭에서 이미 접수했다면 서버의 최신 신청과 기존 자격을 다시 보여준다.
    if (error.response?.status === 409 && error.response.data?.code === 'RESIDENT_APPLICATION_PENDING') {
      await load()
    }
  } finally {
    saving.value = false
  }
}

onMounted(load)
onBeforeUnmount(() => controller.abort())
</script>

<template>
  <p v-if="loading" role="status">{{ t('supportPages.loading') }}</p>
  <div v-else-if="loadError">
    <p role="alert">{{ apiErrorMessage(loadError, t('supportPages.error')) }}</p>
    <button type="button" class="auth-outline" @click="load">{{ t('resident.retry') }}</button>
  </div>
  <div v-else class="resident-verification">
    <section class="mypage-card">
      <h3>{{ t('resident.application') }}</h3>
      <template v-if="application">
        <p>{{ t('resident.states.' + application.status) }} · {{ portName(application.portId) }}</p>
        <p v-if="application.status === 'REJECTED' && application.rejectionReason">
          {{ t('resident.rejectionReason') }} · {{ application.rejectionReason }}
        </p>
      </template>
      <p v-else>{{ t('resident.noApplication') }}</p>
    </section>

    <section class="mypage-card">
      <h3>{{ t('resident.eligibility') }}</h3>
      <template v-if="eligibility">
        <p>{{ t('resident.states.' + eligibility.status) }} · {{ portName(eligibility.portId) }}</p>
        <p v-if="eligibility.validUntil">
          {{ t('resident.validUntil') }} · {{ formatDisplayDate(eligibility.validUntil, locale, { dateStyle: 'medium' }) }}
        </p>
      </template>
      <p v-else>{{ t('resident.noEligibility') }}</p>
    </section>

    <form v-if="status && !pending" class="mypage-form" @submit.prevent="submit">
      <p>{{ t('legal.evidenceNotice') }}</p>
      <RouterLink class="auth-outline" to="/privacy" target="_blank">{{ t('footer.privacy') }}</RouterLink>
      <label class="auth-field">
        {{ t('resident.port') }}
        <select v-model="portId" required :disabled="saving || !activePorts.length">
          <option disabled value="">{{ t('auth.select') }}</option>
          <option v-for="port in activePorts" :key="port.id" :value="port.id">{{ port.name }}</option>
        </select>
      </label>
      <p v-if="!activePorts.length">{{ t('resident.noPorts') }}</p>
      <button type="submit" class="auth-primary" :disabled="saving || !portId || !activePorts.length">
        {{ buttonText('requestResidentVerification', eligibility ? 'resident.renew' : 'resident.apply') }}
      </button>
    </form>
    <p v-if="submitError" role="alert">{{ apiErrorMessage(submitError, t('supportPages.error')) }}</p>
  </div>
</template>

<style scoped>
.resident-verification {
  display: grid;
  gap: 1rem;
}
</style>

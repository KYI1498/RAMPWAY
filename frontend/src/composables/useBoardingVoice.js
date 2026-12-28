import { onBeforeUnmount, ref, watch } from 'vue'
import { TtsService } from '../services/ttsService'

// 전광판에서 현재 호출이 바뀔 때만 음성을 재생한다.
export function useBoardingVoice(context) {
  const voiceEnabled = ref(false)
  const voiceError = ref('')
  const voiceState = ref('')
  const voice = new TtsService({
    onError: message => { voiceError.value = message },
    onState: state => { voiceState.value = state },
  })
  const currentCalls = new Map()
  const spoken = new Map()
  const phases = new Set(['CALLED', 'REMINDER_1', 'REMINDER_2', 'REMINDER_3'])

  function announceCall(call) {
    if (!voiceEnabled.value || !call?.plateNumber || !phases.has(call.phase)) return
    const key = [call.plateNumber, call.calledAt, call.phase].join('|')
    if (spoken.get(call.stop) === key) return
    spoken.set(call.stop, key)
    voice.enqueuePlate(call.plateNumber, call.phase.startsWith('REMINDER'), true)
  }

  function updateCall(call) {
    if (!call.plateNumber) {
      currentCalls.delete(call.stop)
      spoken.delete(call.stop)
      return
    }
    currentCalls.set(call.stop, call)
    announceCall(call)
  }

  function toggleVoice() {
    voiceEnabled.value = !voiceEnabled.value
    voiceError.value = ''
    voice.setMuted(!voiceEnabled.value)
    if (voiceEnabled.value) currentCalls.forEach(announceCall)
    else spoken.clear()
  }

  function reset() {
    currentCalls.clear()
    spoken.clear()
    voice.stop()
  }
  watch(context, reset)
  onBeforeUnmount(reset)
  return { voiceEnabled, voiceError, voiceState, updateCall, toggleVoice }
}

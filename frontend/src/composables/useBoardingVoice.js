import { onBeforeUnmount, ref, watch } from 'vue'
import { TtsService } from '../services/ttsService'

// 전광판에서 현재 호출이 바뀔 때만 음성을 재생한다.
export function useBoardingVoice(context, { autoEnabled = false } = {}) {
  const voiceEnabled = ref(autoEnabled)
  const voiceError = ref('')
  const voiceState = ref('')
  const voice = new TtsService({
    onError: message => { voiceError.value = message },
    onState: state => { voiceState.value = state },
  })
  voice.setMuted(!autoEnabled)
  const currentCalls = new Map()
  const spoken = new Map()
  const callKeys = new Map()
  const spokenNotices = new Set()
  const pendingNotices = new Map()
  const spokenPlacements = new Set()
  const pendingPlacements = new Map()
  const spokenOperations = new Set()
  const pendingOperations = new Map()
  const phases = new Set(['CALLED', 'REMINDER_1', 'REMINDER_2', 'REMINDER_3'])

  // 1. 호출 단계와 시각을 비교해 같은 차량 안내의 중복 재생을 막는다.
  function announceCall(call) {
    if (!voiceEnabled.value || !call?.plateNumber || !phases.has(call.phase)) return
    const key = [call.stop, call.plateNumber, call.calledAt, call.phase].join('|')
    if (spoken.get(call.stop) === key) return
    spoken.set(call.stop, key)
    callKeys.set(call.stop, key)
    voice.enqueuePlate(call.plateNumber, call.phase.startsWith('REMINDER'), true, key)
  }

  // 2. 서버에서 받은 현재 호출을 기항지별로 갱신한다.
  function updateCall(call) {
    const previousKey = callKeys.get(call.stop)
    const nextKey = [call.stop, call.plateNumber, call.calledAt, call.phase].join('|')
    if (previousKey && previousKey !== nextKey) {
      voice.cancelCall(previousKey)
      callKeys.delete(call.stop)
      spoken.delete(call.stop)
    }
    if (!call.plateNumber) {
      currentCalls.delete(call.stop)
      spoken.delete(call.stop)
      return
    }
    currentCalls.set(call.stop, call)
    announceCall(call)
  }

  // 3. 기항지 안내는 전광판이 켜진 동안 한 번씩 재생한다.
  function updateNotice(notice) {
    if (!notice?.stopId || !notice.vesselName) return
    pendingNotices.set(notice.stopId, notice)
    if (!voiceEnabled.value || spokenNotices.has(notice.stopId)) return
    spokenNotices.add(notice.stopId)
    voice.enqueueNotice(notice.vesselName)
  }

  function replaceNotices(notices) {
    pendingNotices.clear()
    notices.filter(Boolean).forEach(updateNotice)
  }

  // 배치안 ID별로 한 번만 안내하고 다음 조회에서는 반복하지 않는다.
  function replacePlacementNotices(notices) {
    pendingPlacements.clear()
    notices.filter(Boolean).forEach(notice => {
      pendingPlacements.set(notice.planId, notice)
      if (!voiceEnabled.value || spokenPlacements.has(notice.planId)) return
      spokenPlacements.add(notice.planId)
      if (notice.departureWithinThirtyMinutes) spokenNotices.add(notice.stopId)
      voice.enqueuePlacementNotice(notice)
    })
  }

  // 운항 상태별 안내는 이벤트 키마다 한 번만 재생한다.
  function replaceOperationNotices(notices) {
    pendingOperations.clear()
    notices.filter(Boolean).forEach(notice => {
      pendingOperations.set(notice.key, notice)
      if (!voiceEnabled.value || spokenOperations.has(notice.key)) return
      spokenOperations.add(notice.key)
      voice.enqueueOperationNotice(notice)
    })
  }

  // 4. 음성을 켜면 대기 중인 호출을 안내하고 끄면 재생을 중지한다.
  function toggleVoice() {
    voiceEnabled.value = !voiceEnabled.value
    voiceError.value = ''
    voice.setMuted(!voiceEnabled.value)
    if (voiceEnabled.value) {
      currentCalls.forEach(announceCall)
      pendingNotices.forEach(updateNotice)
      replacePlacementNotices([...pendingPlacements.values()])
      replaceOperationNotices([...pendingOperations.values()])
    }
    else spoken.clear()
  }

  // 5. 화면 전환 시 호출 기록과 음성 재생 상태를 초기화한다.
  function reset() {
    pendingNotices.clear()
    spokenNotices.clear()
    spokenPlacements.clear()
    pendingPlacements.clear()
    spokenOperations.clear()
    pendingOperations.clear()
    currentCalls.clear()
    spoken.clear()
    callKeys.clear()
    voice.stop()
  }
  watch(context, reset)
  onBeforeUnmount(reset)
  return { voiceEnabled, voiceError, voiceState, updateCall, updateNotice, replaceNotices, replacePlacementNotices, replaceOperationNotices, toggleVoice }
}

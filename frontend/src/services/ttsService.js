import { aiApiBase } from './aiEndpoints.js'
// 1. 서버 요청 및 응답 · ttsService
// 음성 서버를 별도로 지정하지 않으면 카메라와 같은 AI 서버를 사용한다.
const KOREAN_DIGITS = ['영', '일', '이', '삼', '사', '오', '육', '칠', '팔', '구']

export function spokenVehiclePlate(plate) {
  return String(plate ?? '')
    .trim()
    .replace(/\d+/g, digits => ` ${[...digits].map(digit => KOREAN_DIGITS[Number(digit)]).join(' ')} `)
    .replace(/\s+/g, ' ')
    .trim()
}

export function boardingAnnouncementText(plate, reminder = false) {
  return `차량번호 ${spokenVehiclePlate(plate)}, ${reminder ? '다시 안내드립니다. ' : ''}지금 승선해 주세요.`
}

export function boardingNoticeText(name) {
  return `${name} 승선 30분 전입니다. 탑승객 여러분께서는 준비를 하여 주시고 카페리를 하시는 분들은 승선 순서를 확인해 주세요.`
}

export function placementNoticeText(name) {
  return `${name} 승선 30분 전입니다. 탑승객 여러분께서는 준비를 하여 주시고 카페리를 하시는 분들은 승선 준비를 해 주세요.`
}

export function operationNoticeText(name, type, destinations = []) {
  if (type === 'APPROVED') return `${name} 카페리를 하시는 분들은 승선 순서를 확인해 주세요.`
  if (type === 'RAMP_OPEN') return destinations.length
    ? `${name} 승객 탑승이 시작되었습니다. ${destinations.join(', ')}을 가시는 승객 여러분은 탑승을 시작하여 주세요.`
    : `${name} 승객 탑승이 시작되었습니다. 승객 여러분은 탑승을 시작하여 주세요.`
  return `${name} 차량 운전자께서는 승선 순서 안내에 맞춰 준비해 주세요.`
}

export function ttsApiBase(env = import.meta.env ?? {}) {
  return (env.VITE_TTS_API_BASE_URL || aiApiBase(env)).replace(/\/+$/, '')
}

// 서버 음성을 우선 사용하고 연결 실패 시 브라우저 음성으로 안내한다.
export class TtsService {
  constructor({ socketUrl = '', onError = () => {}, onState = () => {} } = {}) {
    this.socketUrl = socketUrl
    this.onError = onError
    this.onState = onState
    this.queue = []
    this.muted = true
    this.running = false
    this.generation = 0
    this.socket = null
    this.audio = null
    this.cancelPlayback = null
  }
  setMuted(value) {
    this.muted = value
    if (value) this.stop()
  }
  enqueue(text) {
    if (this.muted || !text) return
    this.queue.push(text)
    void this.drain()
  }
  enqueuePlate(plate, reminder = false, entry = false, callKey = null) {
    if (this.muted || !plate) return
    const text = boardingAnnouncementText(plate, reminder)
    this.queue.push({ plate, reminder, entry, text, callKey })
    void this.drain()
  }

  // 완료되거나 교체된 호출의 대기 음성과 재생 중 음성을 취소한다.
  cancelCall(callKey) {
    if (!callKey) return
    this.queue = this.queue.filter(item => item?.callKey !== callKey)
    if (this.activeCallKey !== callKey) return
    const remaining = this.queue
    this.stop()
    this.queue = remaining
  }
  enqueueNotice(vesselName) {
    if (this.muted || !vesselName) return
    this.queue.push({ vesselName, text: boardingNoticeText(vesselName) })
    void this.drain()
  }

  enqueuePlacementNotice(notice) {
    if (this.muted || !notice?.vesselName) return
    this.queue.push({ placementNotice: notice,
      text: placementNoticeText(notice.vesselName, notice.departureWithinThirtyMinutes) })
    void this.drain()
  }

  enqueueOperationNotice(notice) {
    if (this.muted || !notice?.vesselName) return
    this.queue.push({ operationNotice: notice, text: operationNoticeText(notice.vesselName, notice.type, notice.destinations ?? []) })
    void this.drain()
  }

  async announceOperation(notice, generation) {
    const base = ttsApiBase()
    if (!base) throw new Error('TTS endpoint unavailable')
    const response = await fetch(base + '/tts/operation-notice', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ vessel_name: notice.vesselName, type: notice.type, destinations: notice.destinations ?? [] }),
      signal: AbortSignal.timeout(15000),
    })
    if (!response.ok) throw new Error('TTS request failed')
    const blob = await response.blob()
    if (generation === this.generation) await this.playBlob(blob)
  }

  async announcePlacement(notice, generation) {
    const base = ttsApiBase()
    if (!base) throw new Error('TTS endpoint unavailable')
    const response = await fetch(base + '/tts/placement-notice', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ vessel_name: notice.vesselName,
        departure_within_thirty_minutes: notice.departureWithinThirtyMinutes }),
      signal: AbortSignal.timeout(15000),
    })
    if (!response.ok) throw new Error('TTS request failed')
    const blob = await response.blob()
    if (generation === this.generation) await this.playBlob(blob)
  }
  async announceNotice(item, generation) {
    const base = ttsApiBase()
    if (!base) throw new Error('TTS endpoint unavailable')
    const response = await fetch(base + '/tts/boarding-notice', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ vessel_name: item.vesselName }),
      signal: AbortSignal.timeout(15000),
    })
    if (!response.ok) throw new Error('TTS request failed')
    const blob = await response.blob()
    if (generation === this.generation) await this.playBlob(blob)
  }
  async announce(item, generation) {
    const base = ttsApiBase()
    if (!base || !item.plate) throw new Error('TTS endpoint unavailable')
    const response = await fetch(base.replace(/\/$/, '') + '/tts/announce', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ plate: item.plate, reminder: item.reminder, entry: Boolean(item.entry) }),
      signal: AbortSignal.timeout(8000),
    })
    if (!response.ok) throw new Error('TTS request failed')
    const blob = await response.blob()
    if (generation !== this.generation) return
    await this.playBlob(blob)
  }
  playBlob(blob) {
    return new Promise((resolve, reject) => {
      const url = URL.createObjectURL(blob)
      const audio = this.audio = new Audio(url)
      const clean = () => { URL.revokeObjectURL(url); this.audio = null; this.cancelPlayback = null }
      this.cancelPlayback = () => { audio.pause(); clean(); resolve() }
      audio.onended = () => { clean(); resolve() }
      audio.onerror = () => { clean(); reject(new Error('Audio error')) }
      audio.play().catch(() => { clean(); reject(new Error('Playback blocked')) })
    })
  }
  async drain() {
    if (this.running) return
    this.running = true
    const generation = this.generation
    try {
      while (this.queue.length && !this.muted && generation === this.generation) {
        const item = this.queue.shift()
        this.activeCallKey = item?.callKey ?? null
        const text = typeof item === 'string' ? item : item.text
        let played = false
        if (typeof item === 'object' && ttsApiBase() && (import.meta.env ?? {}).VITE_TTS_BROWSER_ONLY !== 'true') {
          try {
            if (item.operationNotice) await this.announceOperation(item.operationNotice, generation)
            else if (item.placementNotice) await this.announcePlacement(item.placementNotice, generation)
            else if (item.vesselName) await this.announceNotice(item, generation)
            else await this.announce(item, generation)
            played = true
            if (generation === this.generation) this.onState('server')
          } catch {
            if (generation === this.generation) this.onState('fallback')
          }
        }
        if (!played && this.socketUrl) {
          try { await this.stream(text, generation); played = true } catch { /* 브라우저 음성으로 재시도 */ }
        }
        if (!played && !this.muted && generation === this.generation) {
          this.onState('browser')
          await this.speak(text)
        }
      }
    } finally {
      this.activeCallKey = null
      this.running = false
      if (this.queue.length && !this.muted) void this.drain()
    }
  }
  speak(text) {
    return new Promise(resolve => {
      if (!window.speechSynthesis || !window.SpeechSynthesisUtterance) {
        this.onError('이 브라우저는 음성 안내를 지원하지 않습니다.')
        resolve()
        return
      }
      const utterance = new SpeechSynthesisUtterance(text)
      utterance.lang = 'ko-KR'
      this.cancelPlayback = resolve
      utterance.onend = () => { this.cancelPlayback = null; resolve() }
      utterance.onerror = () => { this.cancelPlayback = null; this.onError('음성 안내를 재생하지 못했습니다.'); resolve() }
      window.speechSynthesis.speak(utterance)
    })
  }
  stream(text, generation) {
    return new Promise((resolve, reject) => {
      const socket = this.socket = new WebSocket(this.socketUrl)
      socket.binaryType = 'blob'
      const timeout = setTimeout(() => { socket.close(); reject(new Error('TTS timeout')) }, 8000)
      socket.onopen = () => socket.send(JSON.stringify({ text, locale: 'ko' }))
      socket.onmessage = event => {
        clearTimeout(timeout)
        socket.onclose = null
        socket.close()
        if (!(event.data instanceof Blob) || generation !== this.generation) { reject(new Error('Invalid audio')); return }
        const url = URL.createObjectURL(event.data)
        const audio = this.audio = new Audio(url)
        const clean = () => { URL.revokeObjectURL(url); this.audio = null; this.cancelPlayback = null }
        this.cancelPlayback = () => { audio.pause(); clean(); resolve() }
        audio.onended = () => { clean(); resolve() }
        audio.onerror = () => { clean(); reject(new Error('Audio error')) }
        audio.play().catch(() => { clean(); reject(new Error('Playback blocked')) })
      }
      socket.onerror = () => { clearTimeout(timeout); reject(new Error('Socket error')) }
      socket.onclose = () => { clearTimeout(timeout); reject(new Error('Socket closed')) }
    })
  }
  stop() {
    this.generation++
    this.queue = []
    window.speechSynthesis?.cancel()
    this.socket?.close()
    this.audio?.pause()
    this.cancelPlayback?.()
    this.cancelPlayback = null
  }
}

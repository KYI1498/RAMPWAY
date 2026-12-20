// 브라우저 음성을 기본으로 사용하고 설정된 음성 서버 장애 시에도 같은 문구를 읽는다.
export class TtsService {
  constructor({ socketUrl = '', onError = () => {} } = {}) {
    this.socketUrl = socketUrl
    this.onError = onError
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
  async drain() {
    if (this.running) return
    this.running = true
    const generation = this.generation
    try {
      while (this.queue.length && !this.muted && generation === this.generation) {
        const text = this.queue.shift()
        let played = false
        if (this.socketUrl) {
          try { await this.stream(text, generation); played = true } catch { /* 브라우저 음성으로 재시도 */ }
        }
        if (!played && !this.muted && generation === this.generation) await this.speak(text)
      }
    } finally {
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

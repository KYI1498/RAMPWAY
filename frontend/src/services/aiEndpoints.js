// 1. AI 서비스 주소 설정
export function aiApiBase(env = import.meta.env ?? {}) {
  // 로컬 기본 주소는 개발 서버에서만 사용한다.
  return (env.VITE_AI_API_BASE_URL || (env.DEV ? 'http://localhost:8001' : '')).replace(/\/+$/, '')
}

export function requireAiApiBase(env = import.meta.env ?? {}) {
  const base = aiApiBase(env)
  if (!base) throw new Error('AI 서비스 주소가 설정되지 않았습니다. 운영 환경 설정을 확인해 주세요.')
  return base
}

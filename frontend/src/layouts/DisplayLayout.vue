
<script setup>
import {
  ref,
  computed,
  onMounted,
  onUnmounted,
} from 'vue'

import { useRouter } from 'vue-router'

const props = defineProps({
  title: {
    type: String,
    default: '실시간 안내 시스템',
  },

  connected: {
    type: Boolean,
    default: false,
  },

  showBack: {
    type: Boolean,
    default: true,
  },
})

const router = useRouter()

const logoSrc =
  `${import.meta.env.BASE_URL}brand/rampway-logo.png`

const now = ref(new Date())
const isFullscreen = ref(false)
const fullscreenError = ref('')

let clockTimer = null

const currentDate = computed(() =>
  new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    weekday: 'short',
  }).format(now.value),
)

const currentTime = computed(() =>
  new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hourCycle: 'h23',
  }).format(now.value),
)

function syncFullscreen() {
  isFullscreen.value = Boolean(
    document.fullscreenElement,
  )
}

async function toggleFullscreen() {
  fullscreenError.value = ''

  try {
    if (document.fullscreenElement) {
      await document.exitFullscreen()
      return
    }

    await document.documentElement.requestFullscreen()

  } catch {
    fullscreenError.value =
      '전체 화면을 사용할 수 없습니다. F11을 이용해 주세요.'
  }
}

function goToDisplaySelect() {
  router.push({
    name: 'display-select',
  })
}

onMounted(() => {
  clockTimer = window.setInterval(() => {
    now.value = new Date()
  }, 1000)

  document.addEventListener(
    'fullscreenchange',
    syncFullscreen,
  )

  syncFullscreen()
})

onUnmounted(() => {
  if (clockTimer !== null) {
    window.clearInterval(clockTimer)
  }

  document.removeEventListener(
    'fullscreenchange',
    syncFullscreen,
  )
})
</script>

<template>
  <section class="display-layout">

    <header class="display-header">

      <section class="display-brand">
        <img
          :src="logoSrc"
          class="display-logo"
          alt="RAMPWAY"
        >
        <span
          class="display-brand-divider"
          aria-hidden="true"
          ></span>

        <span class="display-title">
          {{ props.title }}
        </span>
      </section>

      <section class="display-clock">
        <span class="display-date">
          {{ currentDate }}
        </span>

        <time class="display-time">
          {{ currentTime }}
        </time>
      </section>

    </header>

    <main class="display-content">
      <slot />
    </main>

    <footer class="display-footer">

      <section class="display-footer-info">

        <span
          class="connection-indicator"
          :class="{ connected: props.connected }"
        ></span>

        <span>
          {{
            props.connected
              ? '서버 연결 정상'
              : '서버 연결 확인 중'
          }}
        </span>

        <span class="footer-divider"></span>

        <span>
          실시간 운항 및 승하선 안내
        </span>

      </section>

      <section class="display-actions">

        <span
          v-if="fullscreenError"
          class="fullscreen-error"
          role="status"
        >
          {{ fullscreenError }}
        </span>

        <button
          v-if="props.showBack"
          type="button"
          class="display-button"
          @click="goToDisplaySelect"
        >
          전광판 선택
        </button>

        <button
          type="button"
          class="display-button"
          @click="toggleFullscreen"
        >
          {{
            isFullscreen
              ? '전체 화면 종료'
              : '전체 화면'
          }}
        </button>

      </section>

    </footer>

  </section>
</template>


<style scoped>
.display-layout {
  --display-bg: rgb(var(--v-theme-background));
  --display-panel: rgb(var(--v-theme-surface));
  --display-line: rgb(var(--v-theme-border));
  --display-text: rgb(var(--v-theme-ink));
  --display-muted: rgb(var(--v-theme-muted));
  --display-accent: rgb(var(--v-theme-secondary));

  display: flex;
  flex-direction: column;

  width: 100%;
  min-height: 100dvh;

  background: var(--display-bg);
  color: var(--display-text);

  font-family: inherit;
}

.display-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;

  min-height: 96px;
  padding: 16px 48px;

  border-bottom: 1px solid var(--display-line);

  background: var(--display-panel);
}

.display-brand {
  display: flex;
  align-items: center;
  gap: 28px;
}

.display-logo {
  display: block;

  width: 170px;
  height: 68px;

  object-fit: contain;
}

.display-brand-divider {
  width: 1px;
  height: 36px;

  background: var(--display-line);
}

.display-title {
  color: var(--display-text);

  font-size: clamp(18px, 1.5vw, 28px);
  font-weight: 700;
}

.display-clock {
  display: flex;
  flex-direction: column;
  align-items: flex-end;

  flex-shrink: 0;

  font-variant-numeric: tabular-nums;
}

.display-date {
  color: var(--display-muted);
  font-size: 16px;
}

.display-time {
  color: var(--display-text);

  font-size: clamp(28px, 2.4vw, 42px);
  font-weight: 700;
  line-height: 1.2;
}

.display-content {
  flex: 1;

  min-width: 0;
  padding: 32px 48px;
}

.display-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;

  min-height: 70px;
  padding: 14px 48px;

  background: rgb(var(--v-theme-primary));
  color: #ffffff;

  font-size: 15px;
}

.display-footer-info,
.display-actions {
  display: flex;
  align-items: center;
  gap: 14px;
}

.connection-indicator {
  width: 10px;
  height: 10px;

  flex-shrink: 0;

  border-radius: 50%;

  background: rgb(var(--v-theme-accent));
}

.connection-indicator.connected {
  background: #86efac;
}

.footer-divider {
  width: 1px;
  height: 18px;

  background: rgba(255, 255, 255, 0.3);
}

.display-button {
  padding: 10px 18px;

  border: 1px solid rgba(255, 255, 255, 0.4);
  border-radius: 6px;

  background: transparent;
  color: #ffffff;

  font: inherit;

  cursor: pointer;

  transition: background 150ms ease;
}

.display-button:hover {
  background: rgba(255, 255, 255, 0.12);
}

.display-button:focus-visible {
  outline: 2px solid #ffffff;
  outline-offset: 3px;
}

.fullscreen-error {
  color: #fde68a;
}

@media (max-width: 768px) {
  .display-header,
  .display-footer {
    padding: 16px 20px;
  }

  .display-content {
    padding: 24px 20px;
  }

  .display-logo {
    width: 120px;
    height: 48px;
  }

  .display-brand {
    flex-direction: column;
    align-items: flex-start;
    gap: 8px;
  }

  .display-brand-divider,
  .footer-divider {
    display: none;
  }

  .display-footer,
  .display-footer-info,
  .display-actions {
    flex-wrap: wrap;
  }
}
</style>

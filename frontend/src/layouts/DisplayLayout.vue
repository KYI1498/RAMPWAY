
<script setup>
// 1. 화면 배치 · DisplayLayout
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


<style scoped src="../styles/layouts/display-layout.css"></style>

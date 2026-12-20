<script setup>
import { useButtonText } from '../../composables/useButtonText'
import { ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { storeToRefs } from 'pinia'
import { useUiStore } from '../../stores/ui'
import { useAuthStore } from '../../stores/auth'
import { useMemberStore } from '../../stores/member'
import { NAVIGATION } from '../../constants/navigation'
import { useDropdown } from '../../composables/useDropdown'

const { locale, t } = useI18n()
const router = useRouter()
const uiStore = useUiStore()
const auth = useAuthStore()
const member = useMemberStore()
watch(() => auth.loginId, (_, __, onCleanup) => {
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  void member.loadUnread(auth.memberAccessToken(), controller.signal)
}, { immediate: true })
const { isDark } = storeToRefs(uiStore)
const languageOpen = ref(false)
const mobileOpen = ref(false)
const navigationRoot = ref(null)
const { activeMenuId, close, toggle } = useDropdown(navigationRoot)

watch(mobileOpen, close)
watch(locale, close)

function onMenuHover(event, id) {
  if (event.pointerType === 'mouse' && !mobileOpen.value) {
    activeMenuId.value = id
    languageOpen.value = false
  }
}

function closeWithFocus() {
  if (!activeMenuId.value) return

  navigationRoot.value
    ?.querySelector(`#header-trigger-${activeMenuId.value}`)
    ?.focus()
  close()
}

function selectDestination() {
  close()
  mobileOpen.value = false
}

function logout() {
  auth.endSession()
  selectDestination()
  return router.replace({ name: 'login' })
}
const languages = [
  { code: 'ko', label: '한국어' },
  { code: 'en', label: 'English', koreanLabel: '영어' },
  { code: 'ja', label: '日本語', koreanLabel: '일본어' },
  { code: 'zh', label: '中文', koreanLabel: '중국어' },
]
const logoSrc = `${import.meta.env.BASE_URL}brand/rampway-logo.png`
const myAccountIcon = `${import.meta.env.BASE_URL}brand/my-account.png`
function selectLanguage(code) {
  locale.value = code
  languageOpen.value = false
}
const buttonText = useButtonText()
</script>

<template>
  <header class="app-header">
    <div class="shell header-inner">
      <router-link
        :to="{ name: auth.loginId ? 'member-home' : 'home' }"
        class="brand"
        :aria-label="t('nav.home')"
      >
        <img
          :src="logoSrc"
          alt="RampWay"
        />
      </router-link>
      <nav
        id="header-navigation"
        ref="navigationRoot"
        class="main-nav"
        :class="{ 'main-nav--mobile-open': mobileOpen }"
        :aria-label="t('nav.main')"
        @keydown.esc="closeWithFocus"
      >
        <ul class="header-navigation">
          <li
            v-for="group in NAVIGATION"
            :key="group.id"
            class="header-navigation__group"
            @pointerenter="onMenuHover($event, group.id)"
            @pointerleave="onMenuHover($event, null)"
            @focusout="!$event.currentTarget.contains($event.relatedTarget) && activeMenuId === group.id && close()"
          >
            <button
              :id="`header-trigger-${group.id}`"
              class="header-navigation__trigger"
              type="button"
              :aria-controls="`header-menu-${group.id}`"
              :aria-expanded="activeMenuId === group.id"
              @click="toggle(group.id); languageOpen = false"
            >
              {{ t(`nav.${group.id}`) }}
              <span aria-hidden="true">{{ activeMenuId === group.id ? '▴' : '▾' }}</span>
            </button>
            <ul
              v-show="activeMenuId === group.id"
              :id="`header-menu-${group.id}`"
              class="header-navigation__panel"
            >
              <li v-for="item in group.items" :key="item.id">
                <RouterLink
                  v-if="item.to"
                  :to="item.to"
                  class="header-navigation__item"
                  @click="selectDestination"
                >
                  {{ t(item.id === 'contact' ? 'supportPages.inquiries' : item.labelKey) }}
                </RouterLink>
                <span v-else class="header-navigation__item" aria-disabled="true">
                  {{ t(item.labelKey) }}
                </span>
              </li>
            </ul>
          </li>
        </ul>
        <div class="header-mobile-auth">
          <button v-if="auth.loginId" class="auth-button logout-button" type="button" @click="logout">
            {{ buttonText('logout', 'auth.logout') }}
          </button>
          <RouterLink
            v-else
            class="auth-button login"
            :to="{ name: 'login' }"
            @click="selectDestination"
          >
            {{ buttonText('login', 'nav.login') }}
          </RouterLink>
          <RouterLink v-if="!auth.loginId" class="auth-button join" :to="{ name: 'signup' }" @click="selectDestination">
            {{ buttonText('signup', 'nav.join') }}
          </RouterLink>
        </div>
      </nav>
      <div class="header-tools">
        <div class="language-picker">
          <button
            class="tool-button language-button"
            type="button"
            :aria-expanded="languageOpen"
            @click="languageOpen = !languageOpen"
          >
            <v-icon
              icon="mdi-web"
              size="19"
            /><span>{{ languages.find((item) => item.code === locale)?.label }}</span
            ><span aria-hidden="true">{{ languageOpen ? '▴' : '▾' }}</span>
          </button>
          <ul
            v-if="languageOpen"
            class="language-menu"
          >
            <li
              v-for="language in languages"
              :key="language.code"
            >
              <button
                type="button"
                @click="selectLanguage(language.code)"
              >
                {{ language.label }}
                <span v-if="language.koreanLabel"> ({{ language.koreanLabel }})</span>
              </button>
            </li>
          </ul>
        </div>
        <button
          class="tool-button theme-button"
          :class="{ 'member-header-icon': auth.loginId }"
          type="button"
          :aria-label="isDark ? buttonText('lightMode', 'nav.light') : buttonText('darkMode', 'nav.dark')"
          :title="isDark ? buttonText('lightMode', 'nav.light') : buttonText('darkMode', 'nav.dark')"
          @click="uiStore.toggleTheme"
        >
          <v-icon
            :icon="isDark ? 'mdi-white-balance-sunny' : 'mdi-weather-night'"
            size="24"
          />
        </button>
        <RouterLink
          v-if="auth.loginId"
          class="tool-button theme-button member-header-icon member-bell"
          :to="{ name: 'my-page', query: { section: 'notifications' } }"
          :aria-label="t('mypage.notificationsCount', { count: member.unread })"
        >
          <v-icon icon="mdi-bell-outline" size="24" />
          <span v-if="member.unread" class="member-bell__count" aria-hidden="true">
            {{ member.unread }}
          </span>
        </RouterLink>
        <RouterLink
          v-if="auth.loginId"
          class="tool-button theme-button member-header-icon"
          :to="{ name: 'my-page' }"
          :aria-label="t('auth.myPage')"
          :title="t('auth.myPage')"
          @click="selectDestination"
        >
          <span class="my-account-icon" aria-hidden="true">
            <img :src="myAccountIcon" alt="" />
          </span>
        </RouterLink>
        <button v-if="auth.loginId" class="auth-button logout-button" type="button" @click="logout">
          {{ buttonText('logout', 'auth.logout') }}
        </button>
        <RouterLink
          v-else
          class="auth-button login"
          :to="{ name: 'login' }"
        >
          {{ buttonText('login', 'nav.login') }}
        </RouterLink>
        <RouterLink
          v-if="!auth.loginId"
          class="auth-button join"
          :to="{ name: 'signup' }"
        >
          {{ buttonText('signup', 'nav.join') }}
        </RouterLink>
      </div>
      <button
        class="mobile-toggle"
        type="button"
        :aria-label="t('nav.mobile')"
        aria-controls="header-navigation"
        :aria-expanded="mobileOpen"
        @click="mobileOpen = !mobileOpen"
      >
        <v-icon :icon="mobileOpen ? 'mdi-close' : 'mdi-menu'" />
      </button>
    </div>
  </header>
</template>

<style scoped>
.member-header-icon + .member-header-icon {
  margin-inline-start: -8px;
}

.my-account-icon {
  position: relative;
  display: block;
  width: 28px;
  height: 28px;
  overflow: hidden;
  border-radius: 50%;
}

.my-account-icon img {
  position: absolute;
  width: 36px;
  height: 36px;
  max-width: none;
  inset: -4px auto auto -4px;
}

.v-theme--rampwayDark .my-account-icon img {
  filter: brightness(0) invert(1);
}

.auth-button.logout-button {
  border-color: rgb(var(--v-theme-border));
  background: rgb(var(--v-theme-surface));
}

.auth-button.logout-button:hover {
  background: rgb(var(--v-theme-background));
}

.header-mobile-auth {
  display: none;
}

@media (max-width: 700px) {
  .header-inner {
    grid-template-columns: 1fr auto auto;
    gap: 8px;
  }
  .header-tools {
    display: flex;
  }
  .header-tools .language-picker,
  .header-tools .auth-button {
    display: none;
  }

  .header-mobile-auth {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    margin-top: 8px;
  }
}
</style>

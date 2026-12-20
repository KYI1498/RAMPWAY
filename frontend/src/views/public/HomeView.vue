<script setup>
import { useButtonText } from '../../composables/useButtonText'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { getNotices } from '../../services/notices'
import { apiErrorMessage } from '../../services/http'
import { noticeRoute } from '../../constants/notices'
import HomeVoyageBoard from '../../components/domain/voyage/HomeVoyageBoard.vue'
import { bookingLookupRoute, bookingRoute } from '../../constants/booking'
import { DESTINATIONS } from '../../constants/destinations'
import { formatDisplayDate } from '../../utils/displayDate'
const { locale, t } = useI18n()
const imageBase = `${import.meta.env.BASE_URL}home/`

const heroSlides = [
  { image: 'ferry.png', title: 'hero.title', description: 'hero.description' },
  {
    image: 'ferry-vehicle.webp',
    imageClass: 'hero-image--vehicle',
    title: 'hero.vehicleTitle',
    description: 'hero.vehicleDescription',
  },
]

const activeSlideIndex = ref(0)
const activeSlide = computed(() => heroSlides[activeSlideIndex.value])
const slideIntervalMs = 10000
let slideTimer

function scheduleSlide() {
  window.clearTimeout(slideTimer)
  slideTimer = window.setTimeout(() => moveSlide(1), slideIntervalMs)
}

function moveSlide(step) {
  activeSlideIndex.value = (activeSlideIndex.value + step + heroSlides.length) % heroSlides.length
  scheduleSlide()
}

onMounted(scheduleSlide)
onBeforeUnmount(() => window.clearTimeout(slideTimer))

const notices = ref([])
const noticeError = ref(null)
const loadingNotices = ref(true)
const noticesRequest = new AbortController()
onMounted(async () => {
  try {
    const data = await getNotices({ page: 0, size: 10 }, { signal: noticesRequest.signal })
    if (!noticesRequest.signal.aborted) notices.value = data.content
  } catch (reason) {
    if (!noticesRequest.signal.aborted) noticeError.value = reason
  } finally {
    if (!noticesRequest.signal.aborted) loadingNotices.value = false
  }
})
onBeforeUnmount(() => noticesRequest.abort())
const buttonText = useButtonText()
</script>

<template>
  <div class="home-page">
    <section
      class="hero"
      aria-labelledby="hero-title"
    >
      <template v-for="(slide, index) in heroSlides" :key="slide.title">
        <img
          v-if="slide.image"
          class="hero-image"
          :class="[slide.imageClass, { 'hero-image--active': index === activeSlideIndex }]"
          :src="`${imageBase}${slide.image}`"
          alt=""
        />
      </template>
      <div class="shell hero-inner">
        <div class="hero-copy">
          <h1 id="hero-title">{{ t(activeSlide.title) }}</h1>
          <p>{{ t(activeSlide.description) }}</p>
        </div>
      </div>
      <div class="hero-controls">
        <button
          type="button"
          :aria-label="buttonText('previousSlide', 'hero.previous')"
          @click="moveSlide(-1)"
        >
          <v-icon icon="mdi-chevron-left" size="24" />
        </button>
        <button
          type="button"
          :aria-label="buttonText('nextSlide', 'hero.next')"
          @click="moveSlide(1)"
        >
          <v-icon icon="mdi-chevron-right" size="24" />
        </button>
      </div>
    </section>

    <section
      id="booking"
      class="booking-section shell"
      :aria-label="t('action.label')"
    >
      <RouterLink
        class="action-card action-card--primary"
        :to="bookingRoute"
      >
        <span>
          <strong>{{ buttonText('startBooking', 'action.booking') }}</strong>
          <small>{{ t('action.bookingDesc') }}</small>
        </span>
        <v-icon icon="mdi-chevron-right" />
      </RouterLink>
      <RouterLink
        class="action-card action-card--secondary"
        :to="bookingLookupRoute"
      >
        <span>
          <strong>{{ buttonText('lookupBooking', 'action.lookup') }}</strong>
          <small>{{ t('action.lookupDesc') }}</small>
        </span>
        <v-icon icon="mdi-chevron-right" />
      </RouterLink>
    </section>

    <section id="islands" class="island-section">
      <div class="shell">
        <header class="section-heading">
          <h2>{{ t('island.title') }}</h2>
          <p>{{ t('island.description') }}</p>
        </header>
        <ul class="island-grid">
          <li
            v-for="island in DESTINATIONS"
            :key="island.key"
          >
            <RouterLink
              class="island-card-link"
              :to="{ name: 'island-details', params: { destination: island.key } }"
            >
              <span class="island-photo-frame">
                <img
                  class="island-photo-slot"
                  :src="`${imageBase}${island.key}-photo.png`"
                  alt=""
                />
              </span>
              <strong>{{ t(`island.${island.key}`) }}</strong>
            </RouterLink>
          </li>
        </ul>
      </div>
    </section>

    <section class="info-section">
      <div class="shell info-grid">
        <article
          id="notice"
          class="info-panel notice-panel"
        >
          <header>
            <h2>{{ t('notice.title') }}</h2>
            <RouterLink :to="noticeRoute()">{{ buttonText('moreNotices', 'notice.more') }} <span aria-hidden="true">›</span></RouterLink>
          </header>
          <p v-if="loadingNotices">{{ t('supportPages.loading') }}</p>
          <p v-else-if="noticeError" role="alert">{{ apiErrorMessage(noticeError, t('notices.error')) }}</p>
          <p v-else-if="!notices.length">{{ t('notices.empty') }}</p>
          <ul v-else>
            <li
              v-for="notice in notices"
              :key="notice.id"
            >
              <RouterLink :to="noticeRoute(notice.id)">{{ notice.title }}</RouterLink>
              <time :datetime="notice.publishedAt">
                {{ formatDisplayDate(notice.publishedAt, locale, { dateStyle: 'medium' }) }}
              </time>
            </li>
          </ul>
        </article>
        <HomeVoyageBoard />
      </div>
    </section>
  </div>
</template>

<style scoped>
.island-photo-frame {
  display: block;
  overflow: hidden;
  border-radius: var(--radius);
}

.island-photo-slot {
  display: block;
  width: 100%;
  aspect-ratio: 1;
  object-fit: cover;
  background: rgb(var(--v-theme-background));
}

@media (hover: hover) and (prefers-reduced-motion: no-preference) {
  .island-photo-slot {
    transition: transform 180ms ease-out;
  }

  .island-card-link:hover .island-photo-slot {
    transform: scale(1.03);
  }
}
</style>

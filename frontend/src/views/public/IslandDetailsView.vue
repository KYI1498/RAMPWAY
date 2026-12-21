<script setup>
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import { DESTINATIONS } from '../../constants/destinations'
import KakaoDestinationMap from '../../components/domain/support/KakaoDestinationMap.vue'
import incheonHero from '../../assets/images/islands/incheon/incheon-hero.webp'
import incheonSongdo from '../../assets/images/islands/incheon/incheon-songdo.webp'
import incheonWolmido from '../../assets/images/islands/incheon/incheon-wolmido.webp'
import incheonChinatown from '../../assets/images/islands/incheon/incheon-chinatown.webp'
import jawoldoHero from '../../assets/images/islands/jawoldo/jawoldo-hero.webp'
import jawoldoJanggol from '../../assets/images/islands/jawoldo/jawoldo-janggol.webp'
import jawoldoGuksabong from '../../assets/images/islands/jawoldo/jawoldo-guksabong.webp'
import jawoldoMokseom from '../../assets/images/islands/jawoldo/jawoldo-mokseom.webp'
import seungbongdoHero from '../../assets/images/islands/seungbongdo/seungbongdo-hero.webp'
import seungbongdoIille from '../../assets/images/islands/seungbongdo/seungbongdo-iille.webp'
import seungbongdoNamdaemun from '../../assets/images/islands/seungbongdo/seungbongdo-namdaemun.webp'
import seungbongdoFanrock from '../../assets/images/islands/seungbongdo/seungbongdo-fanrock.webp'
import daeijakdoHero from '../../assets/images/islands/daeijakdo/daeijakdo-hero.webp'
import daeijakdoPuldeung from '../../assets/images/islands/daeijakdo/daeijakdo-puldeung.webp'
import daeijakdoBuasan from '../../assets/images/islands/daeijakdo/daeijakdo-buasan.webp'
import daeijakdoJageunbulan from '../../assets/images/islands/daeijakdo/daeijakdo-jageunbulan.webp'
import soijakdoHero from '../../assets/images/islands/soijakdo/soijakdo-hero.webp'
import soijakdoBeolan from '../../assets/images/islands/soijakdo/soijakdo-beolan.webp'
import soijakdoFingerrock from '../../assets/images/islands/soijakdo/soijakdo-fingerrock.webp'
import soijakdoRainbow from '../../assets/images/islands/soijakdo/soijakdo-rainbow.webp'

const destinationPhotos = {
  incheon: {
    hero: incheonHero,
    attractions: {
      songdo: incheonSongdo,
      wolmido: incheonWolmido,
      chinatown: incheonChinatown,
    },
  },
  jawol: {
    hero: jawoldoHero,
    attractions: {
      janggol: jawoldoJanggol,
      guksabong: jawoldoGuksabong,
      mokseom: jawoldoMokseom,
    },
  },
  seungbong: {
    hero: seungbongdoHero,
    attractions: {
      iille: seungbongdoIille,
      namdaemun: seungbongdoNamdaemun,
      fanrock: seungbongdoFanrock,
    },
  },
  daeijak: {
    hero: daeijakdoHero,
    attractions: {
      puldeung: daeijakdoPuldeung,
      buasan: daeijakdoBuasan,
      jageunbulan: daeijakdoJageunbulan,
    },
  },
  soijak: {
    hero: soijakdoHero,
    attractions: {
      beolan: soijakdoBeolan,
      fingerrock: soijakdoFingerrock,
      rainbow: soijakdoRainbow,
    },
  },
}

const route = useRoute()
const { t } = useI18n()
const destination = computed(() =>
  DESTINATIONS.find(({ key }) => key === route.params.destination),
)
const name = computed(() => t(`island.${destination.value.key}`))
const photos = computed(() => destinationPhotos[destination.value?.key])
const mapKeywords = {
  incheon: '인천항 연안여객터미널',
  jawol: '인천 옹진군 자월도',
  seungbong: '인천 옹진군 승봉도',
  daeijak: '인천 옹진군 대이작도',
  soijak: '인천 옹진군 소이작도',
}
</script>

<template>
  <article v-if="destination" class="destination-page">
    <header class="destination-hero">
      <img v-if="photos?.hero" :src="photos.hero" alt="" />
      <div class="shell destination-hero-copy">
        <nav class="destination-breadcrumb" :aria-label="t('destination.guide')">
          <RouterLink :to="{ name: 'home' }">{{ t('fare.home') }}</RouterLink>
          <span aria-hidden="true">›</span>
          <RouterLink :to="{ name: 'home', hash: '#islands' }">
            {{ t('destination.guide') }}
          </RouterLink>
          <span aria-hidden="true">›</span>
          <span aria-current="page">{{ name }}</span>
        </nav>
        <h1>{{ name }}</h1>
        <p>{{ t(`destination.${destination.key}Intro`) }}</p>
      </div>
    </header>

    <div class="shell destination-content">
      <section class="destination-panel">
        <h2>{{ t('destination.about', { place: name }) }}</h2>
        <p>{{ t(`destination.${destination.key}Body`) }}</p>
      </section>

      <section class="destination-panel">
        <h2>{{ t('destination.attractions') }}</h2>
        <ul v-if="destination.attractions.length" class="destination-attractions">
          <li v-for="place in destination.attractions" :key="place">
            <img
              v-if="photos?.attractions?.[place]"
              class="destination-photo-slot"
              :src="photos.attractions[place]"
              alt=""
              loading="lazy"
              decoding="async"
            />
            <div v-else class="destination-photo-slot" aria-hidden="true"></div>
            <h3>{{ t(`destination.${place}`) }}</h3>
          </li>
        </ul>
        <p v-else class="destination-pending">{{ t('destination.placesPending') }}</p>
      </section>

      <section class="destination-panel">
        <h2>{{ t('destination.map') }}</h2>
        <div class="destination-map-layout">
          <KakaoDestinationMap :keyword="mapKeywords[destination.key]" />
          <div>
            <h3>{{ t('destination.attractions') }}</h3>
            <ul class="destination-map-places">
              <li v-for="place in destination.attractions" :key="place">
                {{ t(`destination.${place}`) }}
              </li>
              <li>{{ name }} · {{ t('destination.terminal') }}</li>
            </ul>
          </div>
        </div>
      </section>
    </div>
  </article>
</template>

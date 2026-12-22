<script setup>
import UiTable from '../../components/ui/UiTable.vue'
import { sampleVoyage as voyage } from '../../constants/sample-voyage'

const ferryImage = import.meta.env.BASE_URL + 'home/ferry.png'
const firstSailing = voyage.sailings[0]
const scheduleColumns = [
  { key: 'trip', label: '구분' }, { key: 'from', label: '출발지' }, { key: 'to', label: '도착지' },
  { key: 'departure', label: '출발 시각' }, { key: 'arrival', label: '도착 시각' }, { key: 'duration', label: '소요 시간' },
]
const schedule = voyage.sailings.map(sailing => ({
  ...sailing, trip: `${sailing.id}항차`, from: voyage.from, to: voyage.to, duration: voyage.duration,
}))
const fareColumns = [
  { key: 'type', label: '구분' }, { key: 'price', label: '일반 요금', numeric: true }, { key: 'note', label: '비고' },
]
const won = new Intl.NumberFormat('ko-KR')
const fares = voyage.fares.map(fare => ({ ...fare, price: won.format(fare.amount) + '원' }))
</script>

<template>
  <div class="voyage-guide">
    <div class="shell voyage-page-body">
      <nav class="fare-breadcrumb" aria-label="현재 위치">
        <RouterLink :to="{ name: 'home' }">홈</RouterLink>
        <span aria-hidden="true">›</span><span>운항 안내</span>
        <span aria-hidden="true">›</span><span aria-current="page">운항 상세</span>
      </nav>
      <header class="guide-heading">
        <h1>운항 상세</h1>
        <p>운항 구간, 시간표와 편도 요금을 한눈에 확인하세요.</p>
      </header>
      <section class="voyage-card voyage-summary" aria-labelledby="guide-vessel">
        <img :src="ferryImage" alt="바다를 운항하는 여객선" width="3840" height="1280" />
        <div>
          <h2 id="guide-vessel">{{ voyage.vessel }}</h2>
          <dl class="voyage-facts">
            <div><dt>운항 구간</dt><dd>{{ voyage.from }} ↔ {{ voyage.to }}</dd></div>
            <div><dt>운항일자</dt><dd><time :datetime="voyage.date">{{ voyage.date }}</time></dd></div>
            <div><dt>출발 시각</dt><dd>{{ firstSailing.departure }} · 도착 예정 {{ firstSailing.arrival }}</dd></div>
            <div><dt>소요 시간</dt><dd>{{ voyage.duration }}</dd></div>
            <div><dt>선박 정보</dt><dd>{{ voyage.capacity }}</dd></div>
          </dl>
        </div>
        <RouterLink class="ui-button ui-button--primary voyage-book-link" :to="{ name: 'booking' }">승선권 예매</RouterLink>
      </section>

      <section class="voyage-card voyage-sections">
        <nav class="voyage-section-nav" aria-label="운항 상세 항목">
          <RouterLink :to="{ hash: '#guide-schedule' }">운항 정보</RouterLink>
          <RouterLink :to="{ hash: '#guide-fares' }">요금 안내</RouterLink>
          <RouterLink :to="{ hash: '#guide-vessel' }">선박 정보</RouterLink>
          <RouterLink :to="{ hash: '#guide-notes' }">유의사항</RouterLink>
        </nav>
        <div class="voyage-content">
          <div class="voyage-tables">
            <section id="guide-schedule">
              <h2>운항 일정</h2>
              <div class="voyage-timeline">
                <div><strong>{{ voyage.from }}</strong><span>출발 {{ firstSailing.departure }}</span></div>
                <span class="voyage-timeline-duration">소요 {{ voyage.duration }}</span>
                <div><strong>{{ voyage.to }}</strong><span>도착 {{ firstSailing.arrival }}</span></div>
              </div>
            </section>
            <section>
              <h2>운항 시간표 <small>{{ voyage.from }} ↔ {{ voyage.to }}</small></h2>
              <UiTable class="timetable-grid" :columns="scheduleColumns" :rows="schedule" />
            </section>
            <section id="guide-fares">
              <h2>요금 안내 <small>편도 기준</small></h2>
              <UiTable class="voyage-fare-grid" :columns="fareColumns" :rows="fares" />
            </section>
          </div>

          <aside class="voyage-sidebar">
            <section class="voyage-panel">
              <h2>운항 상태</h2>
              <p>시간표와 요금은 화면 예시입니다. 실제 운항 여부와 예매 가능 여부는 예매 화면에서 확인해 주세요.</p>
            </section>
            <section class="voyage-panel">
              <h2>운항 구간 안내</h2>
              <div class="guide-route">
                <svg viewBox="0 0 320 70" aria-hidden="true">
                  <path d="M20 26 C115 -16 178 95 300 50" fill="none" stroke="currentColor" stroke-width="2" stroke-dasharray="5 5" />
                  <circle cx="20" cy="26" r="6" /><circle cx="300" cy="50" r="6" />
                </svg>
                <div><strong>{{ voyage.from }}</strong><strong>{{ voyage.to }}</strong></div>
              </div>
              <p>운항 거리 {{ voyage.distance }} · 소요 {{ voyage.duration }}</p>
            </section>
            <section id="guide-notes" class="voyage-panel voyage-notes">
              <h2>유의사항</h2>
              <ul>
                <li>기상과 선박 사정에 따라 운항 시간이 변경될 수 있습니다.</li>
                <li>차량 선적이 필요하면 예매 시 차량 정보를 입력해 주세요.</li>
                <li>승선권의 집결 시간과 터미널을 확인해 주세요.</li>
              </ul>
            </section>
          </aside>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.voyage-guide { background: rgb(var(--v-theme-surface)); }
.voyage-guide .voyage-card { background: rgb(var(--v-theme-background)); }
.voyage-guide :is(.voyage-panel, .voyage-timeline) { background: rgb(var(--v-theme-surface)); }
.guide-heading { margin-block: 24px 28px; }
.guide-heading h1 { margin: 0 0 8px; font-size: clamp(32px, 4vw, 48px); }
.guide-heading p { margin: 0; }
.voyage-content h2 small { margin-inline-start: 4px; font-size: 0.75em; font-weight: 500; }
.voyage-section-nav a:hover { box-shadow: inset 0 -2px currentColor; }
.guide-route { padding-bottom: 12px; border-bottom: 1px solid rgb(var(--v-theme-border)); }
.guide-route svg { width: 100%; max-height: 104px; display: block; }
.guide-route circle { fill: rgb(var(--v-theme-primary)); }
.guide-route div { display: flex; justify-content: space-between; gap: 8px; }
</style>

<script setup>
import { useI18n } from 'vue-i18n'
import VehiclePlacementSummary from '../../components/guidance/VehiclePlacementSummary.vue'

const { t } = useI18n()
// 화면 검토용 고정 예시로 실제 예약 및 번호판을 조회하지 않는다.
const sampleDeck = {
  status: 'APPROVED', deckName: 'MAIN DECK', loadingOrder: 3, unloadingOrder: 2,
  route: [{ portName: '인천' }, { portName: '자월' }, { portName: '승봉' }],
  position: { xMm: 6500, yMm: 12000, rotationDeg: 0 },
  map: { boundary: [{ x: 0, y: 0 }, { x: 12800, y: 0 }, { x: 12800, y: 40000 }, { x: 0, y: 40000 }],
    vehicleLengthMm: 4800, vehicleWidthMm: 1850, longitudinalY: true },
  vehicles: [
    { maskedPlate: '***3456', loadingOrder: 3, unloadingOrder: 2, selected: true,
      position: { xMm: 6500, yMm: 12000, rotationDeg: 0 }, lengthMm: 4800, widthMm: 1850 },
    { maskedPlate: '***6075', loadingOrder: 1, unloadingOrder: 3,
      position: { xMm: 3500, yMm: 6500, rotationDeg: 0 }, lengthMm: 4500, widthMm: 1800 },
    { maskedPlate: '***5678', loadingOrder: 2, unloadingOrder: 1,
      position: { xMm: 9500, yMm: 18000, rotationDeg: 0 }, lengthMm: 5200, widthMm: 2000 },
  ],
}
</script>

<template>
  <main class="personal-boarding shell">
    <header class="personal-heading">
      <h1>고객 차량 안내 미리보기</h1>
      <p>화면 확인용 예시 데이터입니다. 실제 예약 정보는 표시하지 않습니다.</p>
    </header>
    <section class="personal-panel">
      <h2>{{ t('personalBoarding.reservation') }}</h2>
      <dl class="reservation-summary">
        <div><dt>{{ t('personalBoarding.reservationNumber') }}</dt><dd>PREVIEW-001</dd></div>
        <div><dt>{{ t('personalBoarding.vessel') }}</dt><dd>에스트래픽호</dd></div>
        <div><dt>{{ t('personalBoarding.operationDate') }}</dt><dd>2027-01-28</dd></div>
        <div><dt>{{ t('personalBoarding.route') }}</dt><dd>인천 → 자월 → 승봉</dd></div>
      </dl>
    </section>
    <section class="personal-panel">
      <h2>{{ t('personalBoarding.vehicles') }}</h2>
      <article class="vehicle-summary">
        <header><h3>12가3456</h3><strong>{{ t('personalBoarding.guidanceState.APPROVED') }}</strong></header>
        <VehiclePlacementSummary :deck="sampleDeck" plate-number="12가3456" />
      </article>
    </section>
    <RouterLink class="deck-link" to="/booking/lookup">실제 예약 조회로 이동</RouterLink>
  </main>
</template>

<style scoped src="../../styles/pages/guidance/personal-boarding-view.css"></style>

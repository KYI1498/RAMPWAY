<script setup>
// 1. 현장 관리자 화면과 메뉴
import { computed, nextTick, ref, watch, onBeforeUnmount } from 'vue'
import { decideBoarding, listBoardingAlerts } from '../../services/boardingCalls'
import { createBoardingPoller } from './boardingPoller.js'
import { presentBoardingAlerts } from './notificationPresentation.js'

import { useRoute } from 'vue-router'
import AdminLayout from './AdminLayout.vue'
import AdminLiveDashboard from './AdminLiveDashboard.vue'
import FieldBoardingPanel from './FieldBoardingPanel.vue'
import BoardingCallWorkspace from './BoardingCallWorkspace.vue'
import AdminSectionView from './AdminSectionView.vue'
import FieldOnsiteReservationView from './FieldOnsiteReservationView.vue'

import CameraDetectionPreview from './CameraDetectionPreview.vue'

const route = useRoute()
const menu = [
  { id: 'dashboard', label: '대시보드', icon: 'mdi-view-dashboard-outline' },
  { id: 'reservations', label: '예약 관리', icon: 'mdi-calendar-blank-outline' },
  { id: 'boarding', label: '접수·탑승 관리', icon: 'mdi-clipboard-check-outline' },
  { id: 'vehicles', label: '차량 확인', icon: 'mdi-car-outline' },
  { id: 'camera', label: '예약 차량 탐지', icon: 'mdi-cctv' },
  { id: 'onsite', label: '현장 등록 차량', icon: 'mdi-car-plus' },
  { id: 'operations', label: '현장 운영 현황', icon: 'mdi-chart-box-outline' },
]

const notifications = ref([])
const notificationError = ref('')
const rawAlerts = ref([])
const dismissedAlerts = ref(new Set())
const alertDialog = ref(null)
const decisionBusy = ref(false)
const decisionMessage = ref('')
const alertKey = alert => [alert.stopId, alert.current.vehicleId, alert.current.calledAt].join(':')
const nextAlert = computed(() => rawAlerts.value.find(alert => !dismissedAlerts.value.has(alertKey(alert))) ?? null)
watch(nextAlert, async alert => {
  await nextTick()
  if (alert && !alertDialog.value?.open) alertDialog.value?.showModal()
  else if (!alert && alertDialog.value?.open) alertDialog.value.close()
})
function dismissAlert() {
  if (nextAlert.value) dismissedAlerts.value = new Set([...dismissedAlerts.value, alertKey(nextAlert.value)])
}
async function decideAlert(noShow) {
  const alert = nextAlert.value
  if (!alert || decisionBusy.value) return
  decisionBusy.value = true
  decisionMessage.value = ''
  try {
    const result = await decideBoarding(alert.stopId, alert.current.vehicleId, noShow)
    dismissedAlerts.value = new Set([...dismissedAlerts.value, alertKey(alert)])
    decisionMessage.value = result.status === 'REPLAN_FAILED'
      ? '미탑승 처리 완료 · 재배치 실패. 선박 관리자에게 배치 화면 확인을 요청해 주세요.'
      : noShow ? '미탑승 처리 및 재배치안 생성 완료' : '탑승 확인 완료'
    notificationPoller.start()
  } catch (error) {
    decisionMessage.value = error.response?.data?.detail ?? '현장 확인을 처리하지 못했습니다.'
  } finally {
    decisionBusy.value = false
  }
}
const notificationPoller = createBoardingPoller({
  request: listBoardingAlerts, interval: 2000,
  onData(data) {
    rawAlerts.value = Array.isArray(data) ? data : []
    notifications.value = presentBoardingAlerts(data)
    notificationError.value = ''
  },
  onError() { rawAlerts.value = []; notifications.value = []; notificationError.value = '승선 알림을 불러오지 못했습니다.' },
  onDenied() { rawAlerts.value = []; notifications.value = []; notificationError.value = '승선 알림을 조회할 권한이 없습니다.' },
})
notificationPoller.start()
onBeforeUnmount(() => notificationPoller.stop())

const active = computed(() => menu.find(item => item.id === route.query.section) ?? menu[0])

function destination(section) {
  return { name: 'field-admin', query: section === 'dashboard' ? {} : { section } }
}
</script>

<template>
  <AdminLayout role="현장 관리자" :title="active.label" :menu="menu" :active="active.id"
    :notifications="notifications" :notification-error="notificationError"
    notification-source="승선 확인 대상" :destination="destination">
    <dialog ref="alertDialog" class="admin-panel field-decision-dialog" @cancel.prevent="dismissAlert">
      <template v-if="nextAlert">
        <h2>승선 현장 확인</h2>
        <p>{{ nextAlert.current.plateNumber }} · 기항지 {{ nextAlert.stopId }}</p>
        <p>번호판 진입 또는 3회 안내 후 현장 확인이 필요합니다.</p>
        <div class="admin-row-actions">
          <button type="button" class="admin-action" :disabled="decisionBusy" @click="decideAlert(false)">탑승</button>
          <button type="button" class="admin-outline" :disabled="decisionBusy || nextAlert.current.phase !== 'NO_SHOW_ALERTED'"
            @click="decideAlert(true)">미탑승</button>
          <button type="button" class="admin-outline" :disabled="decisionBusy" @click="dismissAlert">나중에</button>
        </div>
        <p v-if="decisionMessage" role="status">{{ decisionMessage }}</p>
      </template>
    </dialog>
    <p v-if="decisionMessage" class="admin-panel" role="status">{{ decisionMessage }}</p>
    <AdminLiveDashboard v-if="active.id === 'dashboard' || active.id === 'operations'" kind="field" :destination="destination" />
    <AdminSectionView v-else-if="active.id === 'reservations'" section="reservations" field-admin />
    <FieldOnsiteReservationView v-else-if="active.id === 'onsite'" />
    <FieldBoardingPanel v-else-if="active.id === 'boarding' || active.id === 'vehicles'"
      :preferred-stop="route.query.stopId" :vehicle-check="active.id === 'vehicles'" />
    <BoardingCallWorkspace v-if="active.id === 'boarding'" :preferred-stop="route.query.stopId" />
    <CameraDetectionPreview v-else-if="active.id === 'camera'" camera-label="현장 카메라" field />
  </AdminLayout>
</template>

<style scoped src="../../styles/pages/admin/field-admin-view.css"></style>

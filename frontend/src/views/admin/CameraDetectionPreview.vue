<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'
import { VIcon } from 'vuetify/components'

defineProps({
  cameraLabel: { type: String, required: true },
  field: Boolean,
})

const video = ref(null)
const cameraOn = ref(false)
const detecting = ref(false)
const detections = ref([])
const cameraError = ref('')
const cameraPending = ref(false)
const cameras = ['차량 진입', '계근대', '대기장 입구', '대기장 출구']
const selectedCamera = ref(0)
const overlays = ref(['차량 박스', '번호판 박스', 'OCR 표시', '신뢰도 표시'])
const recognized = computed(() => detections.value.find(item => item.status === '인식 성공'))
const correctedPlate = ref('')
const editing = ref(false)
const received = ref(false)
const steps = ['번호판 인식', '예매 확인', '현장 접수', '계근', '입차 승인', '대기장 입차', '승선 인계']
let stream
let cameraRequest = 0
let sampleId = 0

const status = computed(() => {
  if (detecting.value) return '예시 인식 실행 중'
  return cameraOn.value ? '로컬 영상 연결됨' : '영상 연결 대기'
})

async function openCamera() {
  cameraPending.value = true
  cameraError.value = ''
  const request = ++cameraRequest
  try {
    const opened = await navigator.mediaDevices.getUserMedia({ video: true })
    if (request !== cameraRequest) {
      opened.getTracks().forEach(track => track.stop())
      return
    }
    stream = opened
    video.value.srcObject = stream
    cameraOn.value = true
  } catch {
    if (request === cameraRequest) cameraError.value = '카메라를 열 수 없어요. 연결 상태와 브라우저 권한을 확인해 주세요.'
  } finally {
    if (request === cameraRequest) cameraPending.value = false
  }
}

function closeCamera() {
  cameraRequest++
  stream?.getTracks().forEach(track => track.stop())
  stream = undefined
  if (video.value) video.value.srcObject = null
  cameraOn.value = false
  cameraPending.value = false
}

function addSample() {
  const id = ++sampleId
  const success = id % 3 !== 0
  detections.value.unshift({
    id,
    plate: success ? '12가 ••••' : '—',
    status: success ? '인식 성공' : '재촬영 필요',
    time: new Date().toLocaleTimeString('ko-KR', { timeZone: 'Asia/Seoul' }),
  })
}

function changeCamera(index) {
  selectedCamera.value = index
  detections.value = []
  correctedPlate.value = ''
  editing.value = false
  received.value = false
  detecting.value = false
}

onBeforeUnmount(closeCamera)
</script>

<template>
  <div class="admin-primary admin-fill-panel">
    <section class="admin-panel">
      <header class="admin-panel-heading">
        <h2>{{ field ? `CAM-0${selectedCamera + 1} · ${cameras[selectedCamera]}` : cameraLabel }}</h2>
        <span class="admin-pill" :class="detecting ? 'green' : 'blue'" role="status">{{ status }}</span>
      </header>
      <div class="camera-preview">
        <video ref="video" v-show="cameraOn" autoplay muted playsinline />
        <div v-if="!cameraOn" class="camera-placeholder">
          <VIcon icon="mdi-video-outline" size="36" aria-hidden="true" />
          <p>로컬 카메라를 연결하면 영상이 표시돼요.</p>
        </div>
        <div v-if="field && recognized" class="detection-overlay" aria-label="예시 탐지 표시">
          <div v-if="overlays.includes('차량 박스')" class="sample-vehicle-box" />
          <div v-if="overlays.includes('번호판 박스')" class="sample-plate-box" />
          <p v-if="overlays.includes('OCR 표시')">{{ correctedPlate || '123가4567' }}</p>
          <p v-if="overlays.includes('신뢰도 표시')">OCR 96.8% · 예시</p>
        </div>
      </div>
      <p v-if="cameraError" role="alert">{{ cameraError }}</p>
      <div class="admin-row-actions">
        <button v-if="!cameraOn" type="button" class="admin-action" :disabled="cameraPending" @click="openCamera">
          {{ cameraPending ? '카메라 연결 중' : '로컬 카메라 연결' }}
        </button>
        <button v-else type="button" class="admin-action" @click="closeCamera">카메라 끄기</button>
      </div>
      <div v-if="field" class="camera-options">
        <label v-for="item in ['차량 박스', '번호판 박스', 'OCR 표시', '신뢰도 표시']" :key="item">
          <input v-model="overlays" type="checkbox" :value="item" /> {{ item }}
        </label>
      </div>
    </section>

    <section v-if="field" class="admin-panel">
      <h2>번호판 인식 결과</h2>
      <p v-if="!recognized">예시 인식을 시작하면 결과와 예매 정보가 표시돼요.</p>
      <template v-else>
        <strong class="preview-plate">{{ correctedPlate || '123가4567' }}</strong>
        <p>OCR 신뢰도 96.8% · 예시</p>
        <h3>촬영 품질 평가</h3>
        <dl class="camera-facts">
          <div><dt>선명도</dt><dd>양호</dd></div><div><dt>밝기</dt><dd>양호</dd></div>
          <div><dt>기울기</dt><dd>양호</dd></div><div><dt>번호판 가림</dt><dd>없음</dd></div>
        </dl>
        <h3>예매 정보 조회</h3>
        <dl class="camera-facts">
          <div><dt>예매번호</dt><dd>RW-20261210-0086</dd></div><div><dt>차종</dt><dd>중형 승용차</dd></div>
          <div><dt>선박명</dt><dd>대부고속페리호</dd></div><div><dt>출항 시간</dt><dd>12:40</dd></div>
          <div><dt>운항 구간</dt><dd>인천 → 대이작</dd></div><div><dt>결제 상태</dt><dd>결제 완료</dd></div>
        </dl>
        <form v-if="editing" class="camera-options" @submit.prevent="editing = false">
          <label>번호판 <input v-model.trim="correctedPlate" maxlength="30" /></label>
          <button class="admin-action" type="submit">적용</button>
        </form>
        <div class="admin-row-actions">
          <button class="admin-outline" type="button" @click="addSample">재판독 요청</button>
          <button class="admin-outline" type="button" @click="editing = true">번호판 수정</button>
          <button class="admin-action" type="button" :disabled="received" @click="received = true">
            {{ received ? '접수 완료' : '현장 접수' }}
          </button>
        </div>
      </template>
      <div class="admin-row-actions">
        <button class="admin-outline" type="button" @click="detecting = !detecting; if (detecting && !recognized) addSample()">
          {{ detecting ? '예시 인식 중지' : '예시 인식 시작' }}
        </button>
      </div>
    </section>
    <section v-if="field" class="admin-panel">
      <h2>카메라 선택</h2>
      <div class="camera-options">
        <button v-for="(item, index) in cameras" :key="item" type="button"
          :class="index === selectedCamera ? 'admin-action' : 'admin-outline'" :aria-pressed="index === selectedCamera"
          @click="changeCamera(index)">CAM-0{{ index + 1 }} · {{ item }}</button>
      </div>
    </section>
    <section v-if="field" class="admin-panel">
      <h2>차량 처리 단계</h2>
      <ol class="camera-steps">
        <li v-for="(step, index) in steps" :key="step" :class="{ done: recognized && index < (received ? 3 : 2) }">
          <VIcon :icon="recognized && index < (received ? 3 : 2) ? 'mdi-check-circle' : 'mdi-circle-outline'" />
          {{ step }}
        </li>
      </ol>
    </section>
    <section v-if="!field" class="admin-panel">
      <h2>번호판 탐지 내역</h2>
      <p>미리보기에서는 예시 인식 결과를 생성해 화면을 확인할 수 있어요.</p>
      <div class="admin-row-actions">
        <button type="button" class="admin-action" @click="detecting = !detecting">
          {{ detecting ? '예시 인식 중지' : '예시 인식 시작' }}
        </button>
        <button v-if="detecting" type="button" class="admin-action" @click="addSample">예시 결과 추가</button>
      </div>
      <p v-if="!detections.length">아직 표시할 인식 결과가 없어요.</p>
      <div v-else class="admin-table-scroll">
        <table aria-label="예시 번호판 탐지 내역">
          <thead><tr><th scope="col">인식 시각</th><th scope="col">번호판</th><th scope="col">상태</th></tr></thead>
          <tbody>
            <tr v-for="item in detections" :key="item.id">
              <td>{{ item.time }}</td>
              <td>{{ item.plate }}</td>
              <td><span class="admin-pill" :class="item.status === '인식 성공' ? 'green' : 'amber'">{{ item.status }}</span></td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>

<style scoped>
.camera-preview {
  position: relative;
  display: grid;
  aspect-ratio: 16 / 9;
  place-items: center;
  margin-bottom: 12px;
  border-radius: 8px;
  background: var(--admin-tint);
}
.camera-preview video {
  width: 100%;
  height: 100%;
  object-fit: contain;
}
.camera-placeholder {
  text-align: center;
}
.camera-options, .camera-steps { display: flex; flex-wrap: wrap; gap: 12px; margin-top: 12px; }
.camera-steps { list-style: none; padding: 0; }
.camera-steps .done { color: var(--admin-link); }
.camera-facts { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; margin: 8px 0 16px; }
.camera-facts dt { color: rgb(var(--v-theme-muted)); font-size: 15px; }
.camera-facts dd { margin: 0; font-weight: 700; }
.preview-plate { display: inline-block; border: 2px solid currentColor; border-radius: 6px; padding: 3px 14px; font-size: 24px; }
.detection-overlay { position: absolute; inset: 0; pointer-events: none; padding: 12px; }
.sample-vehicle-box { position: absolute; inset: 18% 29%; border: 2px solid #1769dc; }
.sample-plate-box { position: absolute; inset: 66% 42% 25%; border: 2px solid #198a49; }
</style>

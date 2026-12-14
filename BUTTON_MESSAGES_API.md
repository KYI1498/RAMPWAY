# RampWay 고객 화면 버튼 번역 API

백엔드 팀 안녕하세요! RampWay **고객 화면 버튼 번역 API** 연동 계약과 필요한 키를 정리했습니다. 고객 화면은 한국어(`ko`), 영어(`en`), 일본어(`ja`), 중국어 간체(`zh`)를 지원하며 기본 언어는 `ko`입니다. **관리자 화면은 한국어 전용**이라 버튼 번역 카탈로그 대상에서 제외합니다.

## 1. 버튼 번역 API 계약

- **메서드·경로** `GET /api/public/messages?locale=ja`
- **인증** 필요 없음
- **쿼리** `locale` 필수. 허용 값은 `ko`, `en`, `ja`, `zh`
- **요청 헤더** `Accept-Language: ja`. 프론트 공통 HTTP 클라이언트가 현재 선택 언어를 보냅니다.
- **성공 응답** `200 OK`. `locale`은 요청 쿼리와 일치하고, `buttons`는 버튼 키를 비어 있지 않은 번역 문자열에 매핑합니다.

아래는 응답 예시입니다. 실제 응답에는 해당 언어의 **53개 키 전체**를 내려주세요.

```json
{
  "locale": "ja",
  "buttons": {
    "login": "ログイン",
    "save": "保存",
    "cancel": "キャンセル"
  }
}
```

프론트는 앱 시작과 언어 전환 시 필요한 카탈로그를 가져오고, 성공한 응답은 언어별로 메모리에 보관합니다. API 연결 전이거나 키가 빠져 있으면 기존 Vue I18n 버튼 문구를 사용합니다. 페이지 제목·메뉴·설명·폼 라벨은 기존 프론트 번역으로 관리합니다.

## 2. 버튼 키 53개

키 이름은 대소문자를 포함해 그대로 사용해 주세요. `next`, `nextPage`, `nextSlide`처럼 문맥이 다른 버튼은 각각 번역해 주세요.

| 사용 영역 | 버튼 키 |
|---|---|
| 공통 동작·이동·표시 **11개** | `back`, `backToList`, `close`, `darkMode`, `download`, `edit`, `lightMode`, `next`, `remove`, `save`, `search` |
| 로그인·가입·계정 복구 **12개** | `backToLogin`, `findId`, `findPassword`, `hidePassword`, `login`, `logout`, `readTerms`, `resetPassword`, `sendCode`, `sendIdEmail`, `sendResetEmail`, `showPassword` |
| 가입 제출 **1개** | `signup` |
| 마이페이지·문의 **9개** | `addVehicle`, `changePassword`, `confirmRemove`, `manageVehicles`, `markRead`, `submitInquiry`, `withdraw`, `writeInquiry`, `myBookings` |
| 예약·운항 **12개** | `bookingDetails`, `bookVoyage`, `cancel`, `cancelBooking`, `lookupBooking`, `lookupVehicle`, `payment`, `requestCancellation`, `searchBookings`, `searchVoyages`, `startBooking`, `viewDetails` |
| 홈·페이지 이동 **8개** | `firstPage`, `lastPage`, `moreNotices`, `moreVoyages`, `nextPage`, `nextSlide`, `previousPage`, `previousSlide` |

현재 `cancel`은 **예매 조회 화면의 예매 취소 버튼**, `cancelBooking`은 **마이페이지의 예매 취소 버튼**, `requestCancellation`은 **취소 확인창에서 요청을 제출하는 버튼**에 사용합니다.

## 3. 오류 응답 형식

기존 오류 다국어 응답은 아래 형태로 확인 부탁드립니다. `code`는 언어에 따라 바뀌지 않는 식별자이고, `message`는 `Accept-Language`에 맞춰 번역된 사용자 표시 문구입니다.

**예시 · HTTP `422 Unprocessable Entity`**

```json
{
  "code": "INVALID_PASSWORD",
  "message": "パスワードの形式を確認してください。"
}
```

프론트는 **HTTP 상태와 `code`로 동작을 분기**하고, 화면에는 응답의 **`message`를 그대로 표시**합니다. 네트워크 연결 실패처럼 서버 응답이 없을 때만 프론트 기본 안내를 사용합니다.

카탈로그 API가 준비되면 **테스트 서버 주소, 네 언어의 응답 샘플, 오류 상태·코드 목록**을 공유 부탁드립니다. 네 언어에서 실제 응답을 확인한 뒤 임시 버튼 번역을 정리하겠습니다.

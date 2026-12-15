<a id="top"></a>

# RampWay API 통합 연동 문서

인증, 고객 예약·환불, 관리자 역할별 API를 한곳에서 확인할 수 있습니다. 구현 전 검토 기록은 [관리자 백엔드 점검](docs/ADMIN_BACKEND_REVIEW.md)에 있습니다.

## 목차

- [이번 요청 범위와 프론트 연동 상태](#frontend-delivery)
- [공통 권한·세션·알림·시간 기준](#common)
- [로그인·비회원 예약](#login) · [계정 복구](#recovery) · [소셜 로그인](#social-login)
- [사이트 관리자](#site-admin) · [현장 관리자](#field-manager) · [선박 관리자](#vessel-manager) · [최고 관리자](#super-admin)
- [고객 환불 요청·조회](#customer-refunds) · [운임·운항 기준정보](#catalog) · [카메라 설정](#camera) · [선박 운영 상세](#vessel-operations) · [비동기 배치](#placement)

<a id="frontend-delivery"></a>

## 이번 요청 범위와 프론트 연동 상태

이 절은 관리자 토스 환불, 회원 알림, 운항·왕복·운임 관리, 도서민 인증 심사 요청의 전달용 요약입니다. 프론트는 각 상세 절의 HTTP 경로와 필드를 사용합니다. 개발 백엔드 주소와 역할별 테스트 계정이 있으면 바로 연결할 수 있으며, DB 초기화 SQL은 백엔드에서 관리합니다.

현재 백엔드는 원본 33개 테이블에서 동작합니다. 예전 42개 테이블 환경은 추가 데이터를 이관·검증한 뒤 별도 정리 절차를 완료해야 물리 테이블 수가 33개가 됩니다. 프론트 요청·응답 계약은 저장 구조와 무관하게 동일합니다. [백엔드 이관 절차](docs/ADMIN_BACKEND_REVIEW.md)

### 기존에 구현되어 있던 기능

| 항목 | 지금 연동할 계약 |
| --- | --- |
| 관리자 토스 환불 | `SUPER_ADMIN`이 `POST /api/admin/refunds/{id}/process`로 승인·반려·재확인합니다. 일반 환불 승인 경로는 예약 → 결제 → 환불 순으로 잠그고 `REQUESTED`를 `PROCESSING`으로 커밋한 뒤 토스를 호출합니다. DB의 `paymentKey`, `refundAmount`로 `cancelAmount`를 명시합니다. 확인된 취소 거래의 키와 시각은 `refundKey`, `refundedAt`에 저장하고, 결제를 `PARTIALLY_REFUNDED` 또는 `REFUNDED`로 함께 갱신합니다. 확정 거절은 환불을 `FAILED`로 바꾸고 결제 상태를 유지합니다. [관리자 결제·환불](#admin-refund-review) |
| 회원 환불 완료 알림 | 최초 `COMPLETED` 전이와 결제 갱신을 저장하는 트랜잭션에서 예약 회원에게 미읽음 `REFUND_COMPLETED` 알림 “환불이 완료됐어요.”를 한 건 생성합니다. 중복 요청·웹훅에도 환불 ID당 한 건이며 비회원 예약은 제외합니다. [회원 알림 API](#member-notification-api) |
| 회원 문의 답변 알림 | `ADMIN`이 `POST /api/admin/inquiries/{id}/answer`로 첫 답변을 저장해 `RECEIVED` → `ANSWERED`로 바꾸면 같은 트랜잭션에서 작성 회원에게 미읽음 `INQUIRY_ANSWERED` 알림 “1:1 문의에 답변이 등록됐어요.”를 한 건 생성합니다. 재등록은 `409`이고, 수정은 `PATCH`를 사용합니다. [문의 답변](#admin-inquiry-answer) |
| 고객 실제 항차·환불 조회 | 공개 `GET /api/voyages`, `GET /api/voyages/{id}/stops`, `GET /api/voyages/{id}/segments`로 실제 항차를 조회합니다. 본인 환불은 `GET /api/payments/{id}/refunds`, `GET /api/refunds/{id}`로 확인합니다. 관리자 예약 상세의 `refunds[]`에서도 같은 `refundId`를 사용합니다. [고객 환불 조회](#customer-refunds) |

환불이 이미 `COMPLETED`면 기존 결과를 반환합니다. `PROCESSING` 재요청은 같은 환불 ID로 토스 거래를 먼저 조회하고, 확인되지 않은 경우 재시도 조건을 충족하면 같은 멱등키로 취소 요청을 다시 보낼 수 있습니다. 신규 심사 건은 환불 ID 기반 키를 사용하며 일부 기존 건은 저장된 키를 재사용합니다. 결과가 불확실하면 `PROCESSING`을 유지합니다. `503 PAYMENT_PROVIDER_UNAVAILABLE`에서는 `refundStatus`, `retryable`을 사용해 안내합니다. 처리 API의 성공 응답은 `refundId`, `paymentId`, `refundAmount`, `status`, `refundedAt`입니다.

### 이번에 추가한 기능

| 항목 | 바로 연동할 관리자 API와 화면 |
| --- | --- |
| 정기 시간표와 실제 항차 연결 | `SUPER_ADMIN`이 `/api/admin/sailing-schedules`에서 선박·적용 기간·요일과 순서가 있는 기항지의 출도착 시각을 관리합니다. `POST /api/voyages` 또는 `PATCH /api/voyages/{id}`에서 `scheduleId`로 실제 항차에 연결합니다. 특정 날짜의 시간·기항지 변경은 실제 항차에 반영합니다. 고객 실제 항차 응답에서 `status`, `statusChangedAt`, `scheduleChangedAt`을 사용할 수 있습니다. [운항·왕복·운임 계약](#operations-catalog) |
| 왕복 예약·결제·환불 통합 조회 | `SUPER_ADMIN`은 `PUT /api/admin/round-trip-orders/{orderNumber}`로 두 예약을 연결합니다. `ADMIN`·`SUPER_ADMIN`은 같은 경로의 `GET`으로 `legs[]`와 각 구간의 결제·환불을 조회합니다. 기존 `reservationId`, `paymentId`, `refundId`를 사용하며 왕복 연결 자체가 취소·결제를 실행하지는 않습니다. [운항·왕복·운임 계약](#operations-catalog) |
| 선박별 운임 관리 | `SUPER_ADMIN`이 `/api/admin/vessel-fares`에서 선박 ID·출발/도착 항구·적용 기간·여객/차량 구분·공차/적재·기본료·톤당 요금·유류할증·고박비를 관리합니다. 대부고속페리호 운임도 해당 선박의 `vesselId`로 등록하고 조회하는 구조입니다. [운항·왕복·운임 계약](#operations-catalog) |
| 도서민 인증 심사 | `ADMIN`·`SUPER_ADMIN` 업무 화면에 심사 탭을 연결했습니다. `/api/admin/island-resident-applications`에서 `PENDING` 신청과 증빙을 조회합니다. `POST /api/admin/island-resident-applications/{memberId}/{applicationId}/decision`은 로그인 세션의 심사자 ID로 DB 함수를 호출합니다. 승인은 `APPROVED`와 `validUntil`, 반려는 `REJECTED`와 `rejectionReason`을 전달합니다. 성공은 `204`입니다. 함수가 `false`를 반환하면 `409 ISLAND_APPLICATION_CHANGED`와 함께 화면이 대기 목록을 갱신합니다. [도서민 인증 심사 계약](#island-resident-review) |

실제 항차 화면은 서버의 `SCHEDULED`, `BOARDING`, `SAILING`, `COMPLETED`와 저장된 `DELAYED`, `CANCELLED`를 표시할 수 있습니다. 구간 상태는 `OPEN`, `CLOSED`, `CANCELLED`입니다. `statusChangedAt`은 상태 전이, `scheduleChangedAt`은 일정 변경 시각입니다. 도입 전 변경 기록은 `null`일 수 있으므로 화면에 변경 시각이 없는 경우를 처리합니다.

### 남은 개발과 운영 합의

| 항목 | 개발·합의 범위 |
| --- | --- |
| 고객 전 노선 현황·정기 시간표 | 사용자 백엔드에서 고객용 정기 시간표와 날짜·노선별 운항 현황의 최종 응답을 확정합니다. 관리자 백엔드에는 항차 전체 결항 등록 경로가 남아 있습니다. 현재 구간 결항은 기존 구간 상태 API로 처리합니다. |
| 고객 왕복 취소·내 환불 내역 | 사용자 백엔드에 고객 소유 왕복 조회·취소와 회원 전체 환불 목록이 필요합니다. 왕복 취소 실행과 관리자·고객 간 중복 방지는 양쪽이 공유하는 취소 처리 경로에서 구현해야 합니다. 부분 이용·결항·출항 이후의 처리 권한, 자동 환불 조건, 수수료·할인 배분은 운영 합의 사항입니다. |
| 고객 선박별 운임표 | 고객 공개 조회와 예약 견적 연동이 남아 있습니다. 대부고속페리호 실운임 등록 여부, 적용 기간 중복 시 우선순위, 공차·적재와 톤당 요금 및 부대비용 계산 기준을 확정해야 합니다. |
| 도서민 인증 운영 | 증빙 종류·제출 및 열람 경로·유효기간 산정·동일 섬의 여러 항구 인정 범위는 운영팀이 확정합니다. 심사 화면은 저장된 증빙을 보여주며, 승인 자격은 신청의 승인 항구 ID를 저장합니다. 운영 공유 DB와 사용자 예약 판정의 연동은 확인이 필요합니다. |

정기 시간표·왕복 조회·선박 운임과 도서민 심사 API는 격리된 PostgreSQL에서 HTTP 검증을 통과했습니다. 도서민 심사 화면은 프론트 빌드도 통과했습니다. 운영 배포와 관리자 화면 전체의 실제 연동은 별도 확인이 필요합니다.

프론트가 관리자 API를 호출하려면 개발 백엔드 주소와 해당 기능의 테스트 계정이 필요합니다. 시간표·선박 운임 등록과 왕복 주문 연결은 `SUPER_ADMIN`, 왕복 주문 조회와 도서민 심사는 `ADMIN` 또는 `SUPER_ADMIN`, 1:1 문의 답변은 `ADMIN` 계정으로 확인합니다. 인증 만료는 `401`, 권한 부족은 `403`으로 처리합니다. 도서민 심사 성공 응답 `204`에는 본문이 없고, 오래된 상세는 `404`, 중복 결정은 `409`이므로 목록을 갱신합니다. 환불 결과 미확인 `503`에서는 서버가 반환한 `refundStatus`와 `retryable`에 따라 같은 환불 ID로 결과를 확인합니다.

사용자 v6와 공통 DB를 사용할 때 문의·알림 저장 위치와 도서민 신청·자격 JSON 형식은 공동 계약으로 확정해야 합니다. 관리자 백엔드는 현재 `members.member_inquiries`와 `members.member_notifications`를 사용하고, 사용자 v6에는 `members.inquiries`와 `members.notifications`가 있습니다. 같은 PostgreSQL에 두 백엔드가 연결돼 있어도 이 차이로 인해 고객 화면에서 결과가 누락될 수 있습니다.

<a id="common"></a>

## 관리자 공통 API

### 로그인과 담당 범위

`POST /api/auth/login`과 `POST /api/auth/social/exchange`는 기존 `accessToken,tokenType,expiresIn`에 `role,scope`를 추가합니다. `GET /api/auth/session`은 `memberId,role,scope`를 반환합니다.

- `scope.vesselIds`는 선박 관리자에게 현재 배정된 선박입니다.
- `scope.voyageStopIds`와 `scope.portIds`는 현장 관리자에게 현재 배정된 운항 기항지와 연결 항구입니다. 항구 ID는 화면 표시용이며, 같은 항구의 모든 운항 기항지에 권한을 부여하지 않습니다.
- `ADMIN,SUPER_ADMIN,USER`의 담당 배열은 빈 배열입니다. 이 역할의 API 접근은 역할 규칙을 따릅니다.

로그인 응답의 범위는 화면 초기화에 사용합니다. 실제 API는 서버가 현재 역할과 활성 배정을 다시 검사합니다.

현재 저장소의 Vite 개발·미리보기 서버는 관리자 및 공개 콘텐츠 API를 같은 프록시를 통해 Spring으로 전달합니다. 백엔드 주소의 기본값은 `http://localhost:8090`이며 `RAMPWAY_BACKEND_URL`로 설정할 수 있습니다.

### 알림

네 관리자 역할이 내 알림을 조회하고 읽음 처리할 수 있습니다.

| API | 계약 |
| --- | --- |
| `GET /api/admin/notifications?unreadOnly=false&page=0&size=20` | 공통 페이지 계약. 항목 `id,eventType,title,message,target,createdAt,readAt` |
| `GET /api/admin/notifications/unread-count` | `{"count":0}` 형식 |
| `PATCH /api/admin/notifications/{id}/read` | 읽음 시각을 기록하고 항목 반환. 같은 요청을 다시 보내면 최초 읽음 시각을 유지 |

`target`은 `type,id`입니다. 관리자 프런트는 `INQUIRY,CANCELLATION_REQUEST,REFUND,VESSEL,VOYAGE_STOP` 유형을 해당 화면으로 연결합니다. 새 문의·취소 요청은 사이트 관리자, 새 환불 요청은 최고 관리자, 기항지·선박 배정은 해당 현장·선박 관리자에게 한국어로 표시합니다. 다른 관리자의 알림 ID는 404를 반환합니다.

`title,message`는 한국어 표시 문구입니다. 프런트는 `eventType,target.type`을 연결 화면을 고르는 값으로 사용합니다.

<a id="member-notification-api"></a>

### 일반 회원 알림

활성 `USER`가 `Authorization: Bearer <accessToken>`으로 본인의 환불 완료와 문의 답변 알림을 확인합니다. 대상 회원은 서버가 토큰에서 확인합니다.

| API | 성공 응답 |
| --- | --- |
| `GET /api/notifications?unreadOnly=false&page=0&size=20` | `200` 및 `content,page,size,totalElements,totalPages`. 최신순이며 `page`는 0부터, `size`는 1~100입니다. |
| `GET /api/notifications/unread-count` | `200` 및 `{"count":2}` 형식 |
| `PATCH /api/notifications/{id}/read` | 본문 없이 요청합니다. `200` 및 읽음 처리한 알림 항목을 반환합니다. 같은 요청에는 최초 `readAt`을 유지합니다. |

`content`의 각 항목과 읽음 처리의 성공 응답은 같은 형식입니다. `readAt`이 `null`이면 미읽음입니다.

```json
{
  "id": 17,
  "eventType": "REFUND_COMPLETED",
  "title": "환불 완료",
  "message": "환불이 완료됐어요.",
  "target": { "type": "REFUND", "id": 42 },
  "createdAt": "2026-12-15T09:00:00+09:00",
  "readAt": null
}
```

문의 답변은 `eventType=INQUIRY_ANSWERED`, `target.type=INQUIRY`이고, `target.id`는 문의 ID입니다. 읽음 처리 경로의 `{id}`에는 `target.id` 대신 알림 항목의 `id`를 사용합니다.

미인증은 `401`, `USER` 이외의 역할은 `403`, 다른 회원의 알림 및 존재하지 않는 알림은 `404 NOTIFICATION_NOT_FOUND`를 반환합니다.

### 시간과 집계

관리자 대시보드의 날짜 기본값은 `Asia/Seoul` 기준입니다. 날짜가 들어가는 API에는 `YYYY-MM-DD`를 사용합니다. 역할별 API 문서의 카드 연결 경로를 사용하면 카드와 목록이 같은 대상 조건을 사용합니다.

- 사이트 관리자의 오늘 예약 목록에는 요약 응답의 `date`를 `createdDate`로 전달합니다. 조회 범위는 한국 시간 해당일 자정부터 다음 날 자정 직전까지입니다.
- 현장 관리자의 대기·탑승 집계는 요약 응답의 담당 기항지별 건수를 합한 값입니다. 목록을 열 때 해당 행의 `voyageId,voyageStopId`와 카드에 대응하는 `queue`를 전달합니다.
- 선박 관리자의 정원 카드는 해당 행의 `voyageId`와 `category`로 조회합니다. 최고 관리자 카드는 역할별 문서의 `status,pending,target` 필터를 그대로 전달합니다.

<a id="login"></a>

## Rampway 로그인 (API-002)

`POST /api/auth/login`은 인증 없이 호출합니다. 요청 본문은 JSON입니다.

```json
{"loginId":"rampuser","password":"Example123!"}
```

활성 Rampway 회원의 자격 증명이 일치하면 `200 OK`와 아래 응답을 반환합니다.

```json
{"accessToken":"<JWT>","tokenType":"Bearer","expiresIn":1800}
```

`expiresIn`은 토큰 유효시간(초)입니다. 인증이 필요한 Rampway API에는 `Authorization: Bearer <JWT>`를 전달합니다. 필수 항목 누락은 `400 Bad Request`, 계정 없음·비밀번호 불일치·비활성 계정은 동일하게 `401 Unauthorized`입니다.

`RAMPWAY_AUTH_JWT_SECRET`으로 Rampway의 64바이트 이상 로컬 비밀 키를 지정할 수 있으며, 미설정 시 기존 `JWT_SECRET`을 사용합니다. Rampway 토큰의 발급자와 종류는 쇼핑몰 토큰과 구분합니다. 기본 유효시간은 1,800초이며 `RAMPWAY_AUTH_ACCESS_TOKEN_VALIDITY`로 조정합니다. 토큰 갱신과 로그아웃은 명세의 API-097·098에서 다룹니다.

### Login session

`GET /api/auth/session` accepts the existing Bearer access token and returns `memberId`, `role`, and `scope` for an active account. Login also returns `role` and `scope` alongside the existing token fields. See [관리자 공통 API](#common) for the scope fields. The login screen restores the token in the same browser tab until it expires. Signing out from that screen clears the tab's token.

### Guest booking

1. Request an email code with `POST /api/auth/guest/challenges` and `{"purpose":"CREATE","email":"guest@example.test"}`. Verify it at `POST /api/auth/guest/challenges/verify` with `challengeId` and the six-digit string `code`.
2. Send `Authorization: Guest <token>` to quote and create with `POST /api/reservations/quote` and `POST /api/reservations`. Include `expectedTotalAmount` when creating. The response returns a new management token for the booking.
3. With the management token, read `GET /api/guest/reservations/me`, start payment with `POST /api/reservations/{id}/payments`, then confirm at `POST /api/payments/{id}/confirm` with the provider's `paymentKey`, `orderId` and `amount`.
4. To retrieve an existing reservation, request a new challenge with `purpose: "MANAGE"`, `email` and `reservationNumber`. The returned management token can be revoked with `DELETE /api/auth/guest/session`.

The guest APIs require the Rampway v4 schema. Configure SMTP with `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` and credentials as needed, and set `RAMPWAY_GUEST_EMAIL_FROM` plus `RAMPWAY_GUEST_CODE_KEY` (minimum 32 bytes). Set `RAMPWAY_PAYMENT_SECRET_KEY` for payment operations. `RAMPWAY_PAYMENT_BASE_URL` defaults to Toss Payments and can target a local mock for integration testing.

<a id="recovery"></a>

## Rampway 계정 복구 API

로그인 화면의 **아이디 찾기** 또는 **비밀번호 찾기**에서 가입 이메일을 입력합니다. 비밀번호 재설정 메일의 링크를 열어 새 비밀번호를 저장한 뒤 로그인 화면으로 돌아갈 수 있습니다.

세 API 모두 로그인 없이 호출하며, 요청 본문은 JSON입니다.

| 요청 | 본문 | 성공 |
|---|---|---|
| `POST /api/auth/recovery/login-id` | `{"email":"member@example.com"}` | `202 Accepted` |
| `POST /api/auth/recovery/password` | `{"email":"member@example.com"}` | `202 Accepted` |
| `POST /api/auth/recovery/password/reset` | `{"token":"메일 링크에서 받은 값","newPassword":"NewRamp123!"}` | `204 No Content` |

메일 요청은 등록 여부와 관계없이 같은 성공 응답을 반환합니다. 활성 계정의 등록 이메일로만 메일을 발송하며, 계정당 같은 유형의 메일은 1분에 한 번 요청할 수 있습니다. 재설정 토큰은 20분간 유효하며 한 번만 사용할 수 있습니다. 새 토큰을 발급하면 이전 토큰은 무효가 됩니다. 잘못된 입력이나 만료된 토큰은 `400 Bad Request`를 반환합니다.

### 실행 설정

- Spring Boot의 `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` 및 SMTP 제공자가 요구하는 인증·TLS 환경 변수를 설정합니다.
- `RAMPWAY_RECOVERY_MAIL_FROM`에 발신 주소를 설정합니다. 메일 설정이 없으면 메일 요청 API는 `503 Service Unavailable`을 반환합니다.
- `RAMPWAY_RECOVERY_RESET_PAGE_URL`에 비밀번호를 입력할 프런트엔드 페이지 주소를 설정합니다. 기본 주소는 `APP_FRONTEND_URL`의 `/reset-password`입니다. 앱은 링크 끝에 `#token=...`을 붙이며, 포함된 재설정 화면이 이 값을 읽고 새 비밀번호와 함께 재설정 API에 제출합니다. 링크가 만료되거나 이미 사용됐으면 화면에 안내합니다.
- [공통 스키마 확장 SQL](src/main/resources/db/schema-extension.sql)이 `members`에 계정 복구 컬럼을 추가합니다. DB에는 원본 토큰 대신 SHA-256 해시를 저장합니다.

<a id="social-login"></a>

## Rampway 소셜 로그인

네이버, Google, 카카오 클라이언트 ID와 시크릿은 기존 Spring OAuth 설정을 통해 `rampway2/.env`의 `NAVER_CLIENT_ID`, `NAVER_CLIENT_SECRET`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `KAKAO_CLIENT_ID`, `KAKAO_CLIENT_SECRET`을 사용합니다.

### 공급자 콜백 설정

`APP_FRONTEND_URL`에는 가입·로그인 화면의 공개 오리진을 설정합니다. 기본값은 `http://127.0.0.1:5174`입니다. OAuth 콜백과 프런트는 세션 쿠키를 공유할 수 있도록 같은 오리진에서 서비스합니다. `RAMPWAY_SOCIAL_PUBLIC_URL`을 명시할 때도 이 공개 오리진을 사용합니다. 주소 끝에 슬래시를 붙이지 않습니다.

공급자 관리 콘솔에 아래 경로의 전체 URL을 각각 등록합니다. 로컬 프런트 개발 서버는 이 경로를 Spring Boot에 프록시합니다.

| 공급자 | 콘솔 항목 | 로컬 개발 콜백 URL |
| --- | --- | --- |
| [네이버](https://developers.naver.com/apps/#/list) | API 설정 → 네이버 로그인 → Callback URL | `http://127.0.0.1:5174/login/oauth2/code/rampway/naver` |
| [Google](https://console.cloud.google.com/auth/clients) | OAuth 클라이언트 → 승인된 리디렉션 URI | `http://127.0.0.1:5174/login/oauth2/code/rampway/google` |
| [카카오](https://developers.kakao.com/console/app) | 앱 → 플랫폼 키 → REST API 키 → Redirect URI | `http://127.0.0.1:5174/login/oauth2/code/rampway/kakao` |

네이버 웹 서비스 URL에는 `http://127.0.0.1:5174`를 사용합니다. 기존 쇼핑몰 콜백이나 운영 콜백이 등록되어 있으면 기존 항목을 유지하고 Rampway 개발 주소를 추가합니다.

배포 시 시작 경로 `/oauth2/rampway/authorization/*`, 콜백 경로 `/login/oauth2/code/rampway/*`와 `/api/auth/*`를 동일 오리진의 백엔드로 전달합니다. OAuth 왕복과 교환은 같은 HTTP 세션에서 진행합니다.

### 사용 및 API

1. 최초에는 일반 회원가입과 로그인을 합니다.
2. 로그인 완료 화면에서 현재 비밀번호를 다시 입력하고 연결할 공급자를 선택합니다. Spring Security가 공급자 OAuth 응답의 상태값을 확인하고, Rampway는 공급자와 공급자 계정 식별자로 연결을 저장합니다.
3. 이후에는 로그인 화면에서 연결한 공급자 버튼을 선택합니다. 브라우저로 전달되는 일회용 교환 티켓은 60초 동안 같은 세션에서만 사용할 수 있으며, 교환 시 일반 로그인과 동일한 액세스 토큰 응답을 반환합니다.

| 메서드 및 경로 | 요청 |
| --- | --- |
| `GET /oauth2/rampway/authorization/{provider}` | 네이버(`naver`), Google(`google`), 카카오(`kakao`) 인증 시작 |
| `POST /api/auth/social/link` | Rampway Bearer 토큰, `{"provider":"naver","password":"현재 비밀번호"}` |
| `POST /api/auth/social/exchange` | OAuth 왕복에 사용한 세션, `{"ticket":"콜백으로 받은 티켓"}` |

연결 정보는 `rampway_social_accounts`에 저장합니다. 신규 소셜 계정의 자동 가입과 이메일 기반 자동 연결은 사용하지 않습니다.

<a id="site-admin"></a>

## 사이트 관리자 API

v4.1의 API-007 및 API-072~089는 원본에 명시된 메서드·경로·권한을 사용합니다. 원본에 별도로 정의되지 않은 사이트 관리자 화면용 API의 계약은 이 문서에 기록합니다.

### 공통

- 요청 본문은 JSON입니다. 파일 등록은 multipart를 사용합니다.
- 목록 응답은 `content,page,size,totalElements,totalPages`입니다. 기본값은 `page=0,size=20`, 최대 크기는 100입니다.
- 관리 화면에는 Bearer 액세스 토큰이 필요합니다. 관리자 데이터 조회 응답은 캐시하지 않습니다.

### 회원과 예약

| 메서드·경로 | 권한 | 요청과 응답 |
| --- | --- | --- |
| `GET /api/admin/members` | ADMIN, SUPER_ADMIN | 기존 `role,status,keyword,page,size`와 회원 목록 응답 유지. ADMIN은 `USER`만 조회 |
| `GET /api/admin/members/{id}` | ADMIN | `id,loginId,name,email,phoneNumber,role,status`. 일반 회원만 조회 |
| `GET /api/admin/members/{id}/reservations` | ADMIN | 회원으로 제한한 예약 목록. `page,size` |
| `GET /api/admin/members/{id}/inquiries` | ADMIN | 회원으로 제한한 문의 목록. `page,size` |
| `GET /api/admin/reservations` | ADMIN, SUPER_ADMIN | `keyword,bookerType,status,createdDate,memberId,page,size`. 목록 항목은 `id,reservationNumber,bookerType,memberId,bookerName,voyageId,status,createdAt` |
| `GET /api/admin/reservations/{id}` | ADMIN, SUPER_ADMIN | 목록 항목과 `boardingStopId,alightingStopId,passengers,vehicles,payments,refunds` |

예약 검색의 키워드는 예약번호와 예약자 이름에 적용됩니다. `bookerType`은 `MEMBER` 또는 `GUEST`이고, 비회원 예약의 `memberId`는 null입니다. 상세의 여객은 `id,name,status`, 차량은 `id,plateNumber,status`, 결제는 `paymentId,amount,status,paidAt`, 환불은 `refundId,paymentId,refundAmount,status,refundedAt`을 반환합니다.

### 대시보드와 처리 대기

ADMIN의 `GET /api/admin/dashboard/summary?date=YYYY-MM-DD` 응답에는 `role,date,timezone,counts,recentReservations,recentNotices,recentFaqs`가 포함됩니다. 날짜 생략 시 한국 시간 기준 오늘을 사용합니다. 최근 목록은 각 화면의 목록 항목 형식으로 최대 5건을 반환합니다.

| 집계 필드 | 클릭 후 조회 |
| --- | --- |
| `todayReservations` | `GET /api/admin/reservations?createdDate={date}`. 한국 시간의 날짜 시작 이상, 다음 날짜 시작 미만의 예약 생성 시각 |
| `pendingCancellationRequests` | `GET /api/admin/cancellation-requests?status=REQUESTED`. 현재 취소 요청 가능한 예약의 요청 |
| `pendingRefunds` | `GET /api/admin/refunds/pending`. 환불 상태 `REQUESTED` |
| `unansweredInquiries` | `GET /api/admin/inquiries?status=RECEIVED` |

취소 요청 목록 항목은 `id,reservationId,status,reason,requestedAt`입니다. `POST /api/reservations/{id}/cancellation-requests`에 `reason`을 보내면 본인 예약에 요청을 등록합니다. 회원은 USER 토큰, 비회원은 해당 예약의 Guest MANAGE 토큰을 사용합니다. 최초 접수는 201, 대기 중 재요청은 기존 요청과 200을 반환합니다. ADMIN의 승인·반려와 실제 환불 연결은 운영 범위 합의 후 확정합니다. 실제 환불 실행 API-058은 SUPER_ADMIN 전용입니다.

대기 환불 목록 항목은 `refundId,paymentId,refundAmount,status,refundedAt,requestedAt`입니다.

### 공지·FAQ·자료실 및 첨부

| v4.1 | 메서드·경로 | 권한 |
| --- | --- | --- |
| API-072~076 | `GET/POST /api/notices`, `GET/PATCH/DELETE /api/notices/{id}` | 조회 PUBLIC, 변경 ADMIN/SUPER_ADMIN |
| API-077~081 | `GET/POST /api/faqs`, `GET/PATCH/DELETE /api/faqs/{id}` | 조회 PUBLIC, 변경 ADMIN/SUPER_ADMIN |
| API-082~086 | `GET/POST /api/resources`, `GET/PATCH/DELETE /api/resources/{id}` | 조회 PUBLIC, 변경 ADMIN/SUPER_ADMIN |
| API-087 | `POST /api/attachments` | ADMIN/SUPER_ADMIN |
| API-088 | `GET /api/attachments/{id}/download` | 공개된 글은 PUBLIC, 초안·숨김 글은 ADMIN/SUPER_ADMIN |
| API-089 | `DELETE /api/attachments/{id}` | ADMIN/SUPER_ADMIN |

- 목록 필터는 `status,keyword,page,size`입니다. 관리자 상태는 `DRAFT,PUBLISHED,HIDDEN`이며, 공개 조회는 `PUBLISHED`만 반환합니다.
- 공지·자료실 등록은 `title,content`, FAQ 등록은 `question,answer`가 필요합니다. `category,status`는 선택이며 기본값은 `GENERAL,DRAFT`입니다. PATCH는 보내는 필드만 수정합니다.
- 공통 응답 필드는 `id,category,status,authorId,createdAt,updatedAt`입니다. 목록은 공지·자료실의 `title` 또는 FAQ의 `question`을 더합니다. 상세는 `content` 또는 `answer`와 `attachments`를 추가합니다.
- 첨부는 `file`과 `noticeId,faqId,resourceId` 중 하나를 보냅니다. 최대 1 MiB이며 응답 필드는 `id,fileName,contentType,sizeBytes`입니다. 파일은 DB에 저장하고 다운로드 시 바이너리로 전송합니다. 기존 외부 경로 방식의 파일은 저장소 확인 후 별도 이관이 필요합니다.
- 등록 201, 조회·수정 200, 삭제 204를 반환합니다. 게시물과 첨부 삭제는 삭제 시각을 기록합니다.

<a id="admin-inquiry-answer"></a>

### 1:1 문의

| 메서드·경로 | 권한 | 요청과 응답 |
| --- | --- | --- |
| `POST /api/inquiries` | USER | `title,body`로 본인 문의를 등록하고 상세와 201 반환 |
| `GET /api/admin/inquiries` | ADMIN | `status,memberId,keyword,page,size`. 상태는 `RECEIVED,ANSWERED`. 기존 필터 `UNANSWERED`도 `RECEIVED`로 조회 |
| `GET /api/admin/inquiries/{id}` | ADMIN | 목록 항목과 `body,answer` 반환 |
| `POST /api/admin/inquiries/{id}/answer` | ADMIN | `body`로 답변 등록 후 상세와 201 반환. 기존 답변이 있으면 409 |
| `PATCH /api/admin/inquiries/{id}/answer` | ADMIN | `body`로 기존 답변 본문을 수정하고 상세와 200 반환. 첫 답변자·시각을 유지하며 알림은 처음 등록할 때만 저장. 미답변 상태면 409 |

문의 목록 항목은 `id,memberId,title,status,createdAt`입니다. `answer`는 미답변 시 null이고, 답변 후 `body,answeredAt,answeredBy`를 반환합니다.

<a id="island-resident-review"></a>

### 도서민 인증 심사

`ADMIN`과 `SUPER_ADMIN`은 내 업무 화면의 **도서민 인증 심사**에서 신청을 확인하고 결정합니다.

| API | 계약 |
| --- | --- |
| `GET /api/admin/island-resident-applications` | `page`, `size`로 `PENDING` 신청을 조회합니다. 항목은 `memberId`, `applicantName`, `applicationId`, `portId`, `portName`, `submittedAt`, `evidence`, `status`입니다. 신청 ID와 항구 ID는 문자열로 반환합니다. |
| `GET /api/admin/island-resident-applications/{memberId}/{applicationId}` | 현재 심사 대기 중인 신청과 저장된 증빙을 반환합니다. 처리됐거나 신청이 변경되면 `404 ISLAND_APPLICATION_NOT_FOUND`를 반환합니다. |
| `POST /api/admin/island-resident-applications/{memberId}/{applicationId}/decision` | 승인에는 `{"decision":"APPROVED","validUntil":"2027-12-31"}`, 반려에는 `{"decision":"REJECTED","rejectionReason":"증빙에서 거주 주소를 확인할 수 없습니다."}`를 보냅니다. 성공은 `204`입니다. DB 함수가 `false`를 반환하면 `409 ISLAND_APPLICATION_CHANGED`로 응답하며 화면은 목록을 갱신합니다. |

심사자 ID는 로그인 세션에서 가져옵니다. 심사 결정은 `decide_island_resident_application`에서 처리합니다. 승인 시 신청 상태와 `members.island_resident_verification`을 같은 트랜잭션에서 저장하고, 반려 시 현재 승인 자격을 유지합니다. 신청은 `members.island_resident_application`에 있습니다. 로컬 기본 스키마에는 두 JSONB 컬럼과 함수가 추가되며, 공유 DB에 이미 있는 함수는 교체하지 않습니다. 기본 신청 JSON은 `applicationId`, `portId`, `status`, 선택 필드 `submittedAt`, `evidence`를 사용합니다.

증빙 종류·제출 경로·유효기간 산정과 한 섬의 여러 항구 인정 범위는 운영팀 확정 사항입니다. 저장되는 기본 자격은 신청에서 승인된 항구 ID에 한정합니다.

<a id="field-manager"></a>

## 현장 관리자 API

v4.1의 API-049~051, API-060~061을 기준으로 구현했습니다. 요청마다 `FIELD_MANAGER` 권한과 활성 `stop_assignments`를 검사합니다. 같은 항구의 다른 운항 기항지에도 별도 배정이 필요합니다.

### 대시보드

`GET /api/admin/dashboard/summary?date=YYYY-MM-DD`는 `role,date,timezone,counts,stops`를 반환합니다. `date`를 생략하면 한국 시간 기준 오늘입니다. 담당 기항지의 예정 출항 시각을 기준으로 조회하며, 취소된 출항은 제외합니다. 완료된 출항도 선택한 날짜의 현황에 포함합니다.

| `counts` 필드 | 기준과 기항지별 목록 조회 |
| --- | --- |
| `departures` | 해당 날짜에 출항 예정인 담당 기항지 수. 목록은 응답의 `stops` |
| `checkInPending` | 승선 기항지의 `RESERVED` 차량. API-049 `queue=CHECK_IN_PENDING` |
| `vehicleVerificationPending` | 접수를 끝냈지만 실측 중량이 없는 `CHECKED_IN` 차량. API-049 `queue=VERIFICATION_PENDING` |
| `awaitingBoarding` | 출항 전 `RESERVED` 여객. 여객 목록 `queue=AWAITING_BOARDING` |
| `noShow` | `NO_SHOW` 여객과 출항 후에도 `RESERVED`인 여객. 여객 목록 `queue=NO_SHOW` |
| `boarded` | `BOARDED` 또는 `ALIGHTED` 여객. 여객 목록 `queue=BOARDED` |

`stops` 항목은 `voyageId,voyageStopId,portName,voyageNumber,stopStatus,scheduledDepartureAt,actualDepartureAt,reserved,checkedIn,loaded,unloaded,vehicleVerificationPending,awaitingBoarding,noShow,boarded`를 반환합니다.

### 운항별 예약과 승하선

| API | 요청 | 응답 |
| --- | --- | --- |
| API-049 `GET /api/admin/voyages/{id}/reservations` | 필수 `voyageStopId`, 선택 `plateNumber` 또는 `plateLogId`, `queue,page,size` | 기존 예약 차량 페이지. 대기장·계근·선적 상태 포함 |
| API-049 예약 목록 보기 | 위 경로에 `view=BOOKINGS`와 `voyageStopId,page,size` | 차량 없는 예약 포함. `reservationId,reservationNumber,bookerType,bookerName,status,boardingStopId,alightingStopId,passengerCount,vehicleCount` |
| `GET /api/admin/voyages/{id}/passengers` | 필수 `voyageStopId`, 선택 `queue,page,size` | 여객 ID·예약 번호·승하선 기항지·상태·처리 시각이 포함된 페이지 |
| API-050 `PATCH /api/passengers/{id}/boarding` | JSON `voyageStopId` | `eventId,voyageStopId,actorId,eventType,occurredAt,details`. `RESERVED → BOARDED`, 이벤트 `BOARD` |
| API-051 `PATCH /api/passengers/{id}/alighting` | JSON `voyageStopId` | 같은 이벤트 응답. `BOARDED → ALIGHTED`, 이벤트 `ALIGHT` |

여객의 예약 기항지와 실제 정박·승하선 가능 상태를 확인한 뒤 여객 상태와 이벤트를 한 트랜잭션에서 기록합니다. 담당 범위에서 완료된 같은 요청을 다시 보내면 기존 이벤트를 반환합니다. 본인 확인과 여객 접수를 독립 기록하는 상태나 API는 현재 계약에 없습니다. 대시보드의 미탑승 계산은 여객 상태를 바꾸지 않습니다.

### 차량 접수와 계근

| API | 요청 |
| --- | --- |
| API-060 `PATCH /api/reservation-vehicles/{id}/check-in` | JSON `voyageStopId`, 선택 `plateLogId` |
| API-061 `PATCH /api/reservation-vehicles/{id}/weight` | JSON `voyageStopId,weightKg` |

두 요청 모두 `Idempotency-Key`가 필요합니다. 응답 필드는 `eventId,vehicleId,voyageStopId,actorId,eventType,measuredWeightKg,occurredAt,details`입니다. 상태 변경과 이벤트를 같은 트랜잭션에서 처리합니다. 접수는 `RESERVED → CHECKED_IN`이고, 계근은 접수된 현장 차량의 실측 중량을 저장합니다.

번호판 인식 원본과 보정 번호는 기존 `plate_logs`에 저장됩니다. 접수 시 `plateLogId`를 보내면 같은 운항·기항지의 사용 가능한 인식 기록인지, 예약 차량 번호와 일치하는지 검사하고 `vehicle_events.plate_log_id`에 연결합니다. 번호판 인식 기록 생성·보정은 별도 API 범위입니다.

### 대기장과 계근대

| API | 요청 |
| --- | --- |
| API-303~305 `POST /api/reservation-vehicles/{id}/yard-entry`, `yard-exit`, `reentry` | `voyageStopId`와 `Idempotency-Key`. 입차·일시 출차·재입장 이벤트를 저장 |
| API-306 `POST /api/reservation-vehicles/{id}/scale-assignment` | `voyageStopId,code`와 `Idempotency-Key`. `code`는 항구 장비 설정의 계근대 코드 |
| API-328 `POST /api/reservation-vehicles/{id}/scale-release` | `voyageStopId`와 `Idempotency-Key` |
| API-326 `GET /api/voyage-stops/{id}/yard` | `page,size`. `voyageStopId,portId,yardSpaceCodes,scaleCodes,vehicles` |
| API-327 `PATCH /api/reservation-vehicles/{id}/yard-space` | `voyageStopId,code`. `code=null`로 자리 해제 |
| API-329 `GET /api/reservation-vehicles/{id}/events` | 현장 관리자는 `voyageStopId` 필수. 담당 기항지의 차량 이벤트 목록 |
| API-330 `GET /api/passengers/{id}/events` | 현장 관리자는 `voyageStopId` 필수. 담당 기항지의 여객 승하선 이벤트 |

대기장 및 계근대 배정은 현재 항구 설정과 점유 상태를 확인합니다. 차단기 제어와 번호판 재판독은 별도 장비 연동 범위입니다.

<a id="vessel-manager"></a>

## 선박 관리자 API

선박 운영 API는 활성 `VESSEL_MANAGER` 계정과 활성 선박 배정을 검증합니다. 명단과 위치는 배정된 선박의 해당 운항·기항지로 제한합니다.

### 대시보드

`GET /api/admin/dashboard/summary?date=YYYY-MM-DD`는 `role,date,timezone,voyages,nextDeparture`와 기존 `system,stops` 필드를 반환합니다. 날짜를 생략하면 한국 시간 기준 오늘을 사용합니다.

- `voyages`는 선택한 운항일의 배정 선박 운항 목록입니다. 항목은 `voyageId,vesselId,vesselName,voyageNumber,status,scheduledDepartureAt,scheduledArrivalAt,passengerCapacity,vehicleCapacity,boardedPassengers,waitingPassengers,loadedVehicles,waitingVehicles`입니다.
- `nextDeparture`는 한국 시간 기준 오늘 자정 이후의 예정 출항 중 실제 출항 전인 첫 기항지입니다. 항목은 `voyageId,voyageStopId,vesselId,voyageNumber,portName,scheduledDepartureAt`이고, 대상이 없으면 null입니다. 오늘 지연된 미출항도 포함합니다.
- 정원은 선박 등록값을 사용합니다. 탑승·적재 수는 현재 `BOARDED` 여객과 `LOADED` 차량 수입니다. 대기는 이미 출항하거나 취소된 기항지를 제외한 `RESERVED` 여객과 `RESERVED/CHECKED_IN` 차량 수입니다.

카드를 누르면 `GET /api/admin/voyages/{id}/occupancy?category={category}&page=0&size=20`으로 같은 조건의 목록을 조회합니다.

| 대시보드 필드 | `category` |
| --- | --- |
| `boardedPassengers` | `BOARDED_PASSENGERS` |
| `waitingPassengers` | `WAITING_PASSENGERS` |
| `loadedVehicles` | `LOADED_VEHICLES` |
| `waitingVehicles` | `WAITING_VEHICLES` |

목록 응답은 `content,page,size,totalElements,totalPages`이며, 항목은 `id,nameOrPlateNumber,status,reservationId,reservationNumber,boardingStopId,alightingStopId`입니다. 항목 ID는 카테고리에 따라 여객 또는 예약 차량 ID입니다.

### 명단·처리·이력

| 기능 | 메서드·경로 | 계약 |
| --- | --- | --- |
| 예약 차량 명단 API-049 | `GET /api/admin/voyages/{id}/reservations?voyageStopId={stopId}` | 차량 접수·계근·선적·하선 정보, 계획 좌표와 처리 시각. `view=BOOKINGS`는 차량 없는 예약도 포함 |
| 여객 명단 | `GET /api/admin/voyages/{id}/passengers?voyageStopId={stopId}` | 여객 상태, `boardedAt,alightedAt` |
| 승선·하선 API-050~051 | `PATCH /api/passengers/{id}/boarding`, `PATCH /api/passengers/{id}/alighting` | `voyageStopId`를 보내고 이벤트와 `occurredAt`을 받습니다 |
| 선적·하선 API-062~063 | `PATCH /api/reservation-vehicles/{id}/load`, `PATCH /api/reservation-vehicles/{id}/unload` | `voyageStopId`와 `Idempotency-Key`. 승인 배치안·계근 및 차량 상태 등 기존 조건을 검사 |
| 처리 이력 | `GET /api/passengers/{id}/events`, `GET /api/reservation-vehicles/{id}/events` | 각각 여객 이벤트 배열과 차량 이벤트 페이지. `eventType,actorId,occurredAt` 포함 |

### 2.5D 화면 데이터

`GET /api/voyage-stops/{id}/placement-scene?planId={planId}`는 장면에 필요한 데이터를 한 번에 반환합니다. `planId`를 생략하면 해당 기항지의 승인안을 사용합니다. 승인안이 없으면 `plan`과 각 차량의 `plannedPosition`은 null입니다. 명시한 배치안은 조회 기항지에 속해야 합니다.

- `decks`에 갑판 ID·이름, `lengthMm,widthMm,heightMm,layoutData`가 있습니다. `layoutData`의 경계·장애물·통로·램프는 저장된 값을 그대로 반환합니다.
- `vehicles`에 예약 차량 ID인 `id`, 상태, 차체 치수, 중량과 `plannedPosition,actualPosition`이 있습니다. 위치 필드는 `deckId,xMm,yMm,rotationDeg`이며, 기록 전에는 null일 수 있습니다. 과거 데이터의 일부 좌표 키가 비어 있으면 화면에서 미기록으로 처리합니다.
- `plan`은 `id,status,revision,executionMode`입니다. 차량 상태와 실제 위치는 현재 조회값이며 이 API는 과거 시점의 장면을 복원하지 않습니다.
- `coordinateSystem`은 갑판 로컬 좌표와 길이 단위 mm, 회전 단위 deg, 회전 범위 0~359를 명시합니다. 화면에서 m/radian이 필요하면 각각 1,000으로 나누고 π/180을 곱합니다. 시각적 원점, 축 방향, 0°가 가리키는 방향과 양의 회전 방향은 프런트와 합의 후 확정합니다.
- 실제 위치의 기존 API는 `GET/POST /api/reservation-vehicles/{id}/actual-positions`입니다. 등록 시 `Idempotency-Key`와 `voyageStopId,deckId,xMm,yMm,rotationDeg`가 필요합니다. 실제 위치 저장과 배치안 충돌 검증은 기존 경로를 사용합니다.

<a id="super-admin"></a>

## 최고 관리자 API

권한은 `SUPER_ADMIN`입니다. v4.1의 API-058, API-314~321 경로와 기존 성공 응답을 유지합니다. 원본에 없는 관리 화면 전용 목록·상세는 아래 계약을 사용합니다.

### 대시보드

`GET /api/admin/dashboard/summary`는 기존 `role,system,stops,statistics`에 `counts,recentActivity`를 추가합니다. 최근 활동은 통합 활동 로그와 같은 항목을 최근 순으로 최대 10개 반환합니다.

| 집계 | 목록 링크와 조건 |
| --- | --- |
| `totalVoyages` | `GET /api/admin/voyages`. 전체 운항 |
| `totalReservations` | `GET /api/admin/reservations`. 회원·비회원 예약 전체 |
| `delayedVoyages` | `GET /api/admin/voyages?status=DELAYED`. 지연으로 기록된 운항 |
| `pendingRefunds` | `GET /api/admin/refunds?pending=true`. `REQUESTED,PROCESSING` |
| `unassignedVessels` | `GET /api/admin/assignment-gaps?target=VESSEL`. 활성 선박 중 활성 선박 담당 배정이 없는 건 |
| `unassignedStops` | `GET /api/admin/assignment-gaps?target=STOP`. 진행 가능한 운항의 미출항 승하선 기항지 중 활성 현장 담당 배정이 없는 건 |

목록은 `content,page,size,totalElements,totalPages`를 사용합니다. 기본 `page=0,size=20`, 최대 크기는 100입니다. 운항 항목은 `voyageId,voyageNumber,vesselId,operationDate,status,scheduledDepartureAt,scheduledArrivalAt`입니다. 미배정 선박은 `vesselId,vesselName`, 기항지는 `voyageStopId,voyageId,portId,portName,voyageNumber,scheduledDepartureAt`를 반환합니다.

<a id="admin-refund-review"></a>

### 결제 및 환불

| API | 계약 |
| --- | --- |
| `GET /api/admin/payments` | `keyword,status,reservationId,page,size`. 키워드는 주문번호·예약번호를 검색합니다. 항목은 `paymentId,reservationId,reservationNumber,bookerType,orderNumber,provider,paymentMethod,amount,status,requestedAt,paidAt` |
| `GET /api/admin/payments/{id}` | 결제 항목에 `failureReason,refunds` 추가. 환불 요약은 `refundId,refundAmount,status,requestedAt,refundedAt` |
| `GET /api/admin/refunds` | 기존 `status,page,size`와 항목 유지. 선택 필터 `pending,paymentId,keyword` 추가. 키워드는 주문번호·예약번호 검색 |
| `GET /api/admin/refunds/{id}` | `refundId,paymentId,reservationId,orderNumber,reservationNumber,requestedBy,refundAmount,cancellationAmount,cancellationFee,status,reason,requestedAt,refundedAt,decision,reviewReason,retryable,lastUnconfirmedAt` |
| API-058 `POST /api/admin/refunds/{id}/process` | `{"decision":"APPROVE"}` 또는 `{"decision":"REJECT","reason":"반려 사유"}`. 본문 없이 보내면 일반 환불을 승인하거나 기존 비회원 취소 환불 결과를 다시 확인합니다. 성공 응답 `refundId,paymentId,refundAmount,status,refundedAt` |

결제사가 결과를 확인하지 못하면 HTTP 503과 `code=PAYMENT_PROVIDER_UNAVAILABLE,refundId,refundStatus,retryable`을 반환합니다. 상태는 결제사 확인을 받을 때까지 기존 `REQUESTED` 또는 `PROCESSING`을 유지합니다. 동일 환불 ID와 결정을 재호출하면 저장된 결제사 키를 다시 사용하며, 완료·반려가 이미 저장된 동일 결정은 기존 결과를 반환합니다. 반대 결정은 409입니다. 결제사 인증 키와 요청 중복 방지 키는 화면 응답에 포함하지 않습니다.

### 관리자 계정·배정

| API | 계약 |
| --- | --- |
| `GET /api/admin/managers` | `role,status,keyword,page,size`. 일반 회원을 제외한 계정 목록 |
| `GET /api/admin/managers/{id}` | `id,loginId,name,email,phoneNumber,role,status` |
| `POST /api/admin/managers` | `loginId,name,email,phoneNumber,role`로 `ADMIN,FIELD_MANAGER,VESSEL_MANAGER` 등록. 201과 관리자 항목 반환. 로그인 비밀번호는 기존 이메일 비밀번호 재설정으로 설정 |
| API-314 `PATCH /api/admin/members/{id}/role` | `role` 변경. 역할에 맞지 않게 되는 운영 배정은 같은 트랜잭션에서 종료하고 감사 이력 기록 |
| API-315~317 | `GET/POST /api/admin/vessel-assignments`, `DELETE /api/admin/vessel-assignments/{id}`. 등록 `memberId,vesselId` |
| API-318~320 | `GET/POST /api/admin/stop-assignments`, `DELETE /api/admin/stop-assignments/{id}`. 등록 `memberId,voyageStopId` |

최고 관리자 계정의 생성·승격과 다른 최고 관리자 계정의 역할·상태 변경은 보호합니다. 기존 `POST /api/admin/members`도 관리자 등록을 계속 지원합니다.

### 감사 로그

- API-321 `GET /api/admin/access-audits`는 기존 권한·상태·배정 이력과 응답을 제공합니다.
- `GET /api/admin/activities?targetType=MEMBER|REFUND|VOYAGE&targetId={id}&action={action}`는 통합 목록입니다. 필터는 선택입니다. 응답 항목은 `id,targetType,targetId,actorId,action,before,after,createdAt`입니다.
- 통합 목록은 기존 계정 감사 기록과 새로 기록하는 환불 심사·완료·결제사 미확인, 운항 생성·수정·기항지 구성·마감·구간 상태·현장 운항 전이를 포함합니다. 기능 추가 전에 저장된 환불·운항 변경 기록은 새 로그로 역이관하지 않았습니다.

#### 토스 환불 웹훅

토스 개발자센터에 `POST /api/payments/webhooks/toss`를 등록하고 `PAYMENT_STATUS_CHANGED`를 선택합니다. 비동기 해외 간편결제를 사용하는 상점은 `CANCEL_STATUS_CHANGED`도 등록할 수 있습니다. 서버의 `TOSS_WEBHOOK_SECURITY_KEY`에는 토스 개발자센터의 웹훅 서명 검증용 보안 키를 설정합니다.

웹훅은 서명을 검증한 뒤 토스에서 취소 거래를 다시 조회합니다. 이미 처리 중인 환불의 거래와 금액이 일치하면 관리자 처리와 동일한 완료 트랜잭션으로 반영합니다.

#### 처리 중인 환불 자동 확인

백엔드는 기본 1분 간격으로 `PROCESSING` 상태의 토스 환불을 조회합니다. 취소가 확인되면 관리자 처리와 같은 완료 트랜잭션에서 결제 상태와 회원 알림을 저장합니다. 자동 확인은 `TOSS_SECRET_KEY`로 토스를 조회합니다.

환경에 따라 `rampway.payment.refund-reconciliation.interval`에 ISO 8601 기간을 설정할 수 있습니다. 자동 확인을 끄려면 `rampway.payment.refund-reconciliation.enabled=false`를 설정합니다.

<a id="operations-catalog"></a>

### 정기 시간표·왕복 주문·선박별 운임

| 경로 | 권한 | 입력 및 응답 |
|---|---|---|
| `GET /api/admin/sailing-schedules`, `GET /api/admin/vessel-fares` | SUPER_ADMIN | `vesselId`, `effectiveOn`, `page`, `size`로 조회합니다. `effectiveOn`은 적용 기간의 양 끝을 포함합니다. 개별 조회는 `/{id}`입니다. |
| `POST /api/admin/sailing-schedules`, `PATCH /api/admin/sailing-schedules/{id}` | SUPER_ADMIN | `vesselId`, `effectiveFrom`, `effectiveTo`, `daysOfWeek`(`MON`~`SUN`), `stops[]`를 저장합니다. |
| `POST /api/voyages`, `PATCH /api/voyages/{id}` | SUPER_ADMIN | `scheduleId`로 실제 항차를 정기 시간표에 연결합니다. 연결 시 선박·운항일·요일이 일치해야 합니다. |
| `PUT /api/admin/round-trip-orders/{orderNumber}` | SUPER_ADMIN | `outboundReservationId`, `returnReservationId`를 연결합니다. 같은 연결은 재요청할 수 있고 다른 주문에 연결된 구간은 409를 반환합니다. |
| `GET /api/admin/round-trip-orders/{orderNumber}` | ADMIN, SUPER_ADMIN | `orderNumber`와 `legs[]`를 반환합니다. 각 구간은 `direction`, `reservationId`, 기존 관리자 예약 상세인 `reservation`을 포함합니다. |
| `POST /api/admin/vessel-fares`, `PATCH /api/admin/vessel-fares/{id}` | SUPER_ADMIN | 선박·항구 방향·적용 기간별 운임을 등록하거나 수정합니다. |

정기 시간표의 기항지는 배열 순서로 등록하며 응답의 `stopOrder`는 1부터 시작합니다. 항목의 필드는 `portId`, `arrivalTime`, `departureTime`, `arrivalDayOffset`, `departureDayOffset`입니다. 현지 시각을 저장하고 자정을 넘긴 시각에는 일자 오프셋을 지정합니다. 출발·도착 항구는 첫 번째·마지막 기항지입니다. 연결된 실제 항차의 일정과 기항지는 기존 항차 API에서 수정합니다. 템플릿 연결은 자동 항차 생성이나 기존 항차의 일괄 변경을 수행하지 않습니다. `GET /api/voyages/{id}`는 `scheduleId`, `statusChangedAt`, `scheduleChangedAt`을 반환합니다. 도입 전 변경 시각은 `null`일 수 있습니다.

왕복 주문의 구간은 `OUTBOUND`, `RETURN`입니다. 회원은 회원 ID, 비회원은 저장된 예약 이메일로 동일 예약자를 확인합니다. 두 구간은 역방향이어야 하며 오는 편 출항일시가 가는 편보다 늦어야 합니다. 각 구간의 예약 상세에서 기존 `paymentId`, `paymentOrderNumber`, `refundId`를 조회하고, 왕복 주문번호는 결제 주문번호와 별도로 관리합니다. 연결 시 결제나 환불 거래를 새로 생성하지 않습니다.

선박별 운임은 `vesselId`, `departurePortId`, `arrivalPortId`, `effectiveFrom`, `effectiveTo`, `fareType`(`PASSENGER`, `VEHICLE`), `category`, `loadCondition`(`EMPTY`, `LOADED`, `NOT_APPLICABLE`), `baseFare`, `perTonFare`, `fuelSurcharge`, `fuelSurchargeUnit`, `lashingFee`, `lashingFeeUnit`, `status`(`ACTIVE`, `INACTIVE`)를 관리합니다. 금액은 KRW 정수이며 기본료는 여객 1인 또는 차량 1대 기준입니다. 부대비용 단위는 해당 항목에 따라 `PER_PERSON`, `PER_VEHICLE`, `PER_TON`을 사용합니다. 선박별 운임을 선택해 기존 예약 견적에 적용하는 기준은 별도 합의 항목입니다. 이번 관리 API는 기간이 겹친 운임의 우선순위나 합산 규칙을 정하지 않습니다.

<a id="catalog"></a>

## 기본 운임·운항 기준정보

회원·관리자는 `Authorization: Bearer <accessToken>`으로 호출합니다. 아래 변경 API는 활성 `SUPER_ADMIN` 계정에 허용됩니다. 차량 모델과 운임 조회는 공개 API입니다.

| 기능 | API | 요청 또는 응답 |
|---|---|---|
| 차량 모델 | `GET/POST /api/vehicle-models`, `GET/PATCH /api/vehicle-models/{id}` | 등록 시 `manufacturer`, `modelName`, `vehicleType`, `lengthMm`, `widthMm`, `heightMm`, `curbWeightKg`가 필요합니다. |
| 운임 | `GET/POST /api/fares`, `GET/PATCH /api/fares/{id}` | 예시 `{"departurePortId":1,"arrivalPortId":2,"fareType":"PASSENGER","category":"ADULT","amount":1200}`. 운임을 수정해도 이미 예약에 저장된 금액은 유지됩니다. |
| 기항지 예약·승선 마감 | `PATCH /api/voyage-stops/{id}/deadlines` | 예시 `{"reservationDeadlineAt":"2027-01-25T09:00:00+09:00","boardingDeadlineAt":"2027-01-25T09:30:00+09:00"}`. 하나만 보내면 다른 값은 유지됩니다. 변경 전후 값과 수행자를 기록합니다. |
| 운항 구간 판매 상태 | `PUT /api/voyages/{id}/segments` | 예시 `{"segments":[{"id":21,"status":"OPEN"},{"id":22,"status":"CLOSED"}]}`. 해당 운항편 구간을 전부 보내야 합니다. 구간 ID와 기항지 연결은 유지되며, 상태는 `OPEN`, `CLOSED`, `CANCELLED`입니다. |

차량 모델·운임 목록의 기본 페이지는 0, 크기는 20이고 최대 크기는 100입니다. 페이지 응답은 `content`, `page`, `size`, `totalElements`, `totalPages`를 포함합니다. 새 목록 API를 Vite에서 상대 경로로 호출하는 경우 팀의 프런트 프록시에 `/api/vehicle-models`와 `/api/fares`를 전달하도록 설정합니다.

<a id="customer-refunds"></a>

## 일반 환불 요청과 심사

| 기능 | API | 요청·응답 |
|---|---|---|
| 본인 결제 환불 요청 | `POST /api/payments/{id}/refunds` | `Idempotency-Key: <UUID>`와 `{"amount":5000,"reason":"운임 조정 요청"}`을 보냅니다. 성공 시 `201`과 `REQUESTED` 상태를 반환합니다. |
| 본인 환불 조회 | `GET /api/payments/{id}/refunds`, `GET /api/refunds/{id}` | 응답 필드는 `refundId`, `paymentId`, `refundAmount`, `status`, `refundedAt`입니다. |

회원은 Bearer 토큰을 사용하고, 비회원은 해당 예약의 `Authorization: Guest <guestToken>`을 사용합니다. 같은 요청을 다시 보내면 동일한 UUID를 사용합니다. 일반 환불은 이미 승인된 Toss 결제의 금액 조정이며 예약과 승객·차량 상태는 유지됩니다. 수수료는 0으로 기록하고, 환불 금액과 현재 잔액을 서버에서 확인합니다. 결제사 결과가 불명확하면 `503`을 반환하고 `PROCESSING`을 유지하므로 같은 환불 ID로 승인 요청을 다시 보낼 수 있습니다.

관리자 심사와 비회원 취소 환불 재처리는 [최고 관리자 API](#super-admin)의 결제 및 환불 절을 참고하세요.

<a id="camera"></a>

## 카메라 설정

| 기능 | API | 요청·응답 |
|---|---|---|
| 최고관리자 목록 | `GET /api/admin/cameras?portId=1&page=0&size=20` | `portId`는 선택이며 목록은 `content`에서 읽습니다. |
| 카메라 등록 | `POST /api/admin/ports/{portId}/cameras` | `{"cameraId":"CAM-01","name":"선적장 카메라"}`. 새 장비는 두 활성화 설정이 모두 꺼진 상태로 등록됩니다. |
| 설정 변경 | `PATCH /api/cameras/{cameraId}/settings` | `{"name":"선적장 카메라","enabled":true,"recognitionEnabled":true}` 중 변경할 값만 보냅니다. 응답에는 `portId`, `cameraId`, `name`, `enabled`, `recognitionEnabled`가 포함됩니다. |

카메라 ID는 영문·숫자·하이픈·밑줄 1~64자입니다. 설정은 항구의 `equipment_config.cameras`에서 카메라 ID를 키로 저장합니다. 장비 제어·영상·OCR 동작은 별도 장비 연동의 범위입니다. 프런트의 상대 경로 호출을 사용하는 경우 `/api/cameras`를 백엔드 프록시에 추가합니다.

<a id="vessel-operations"></a>

## 선박관리자 운영 API

다음 API는 활성 `VESSEL_MANAGER` 계정과 담당 선박 배정이 필요합니다. 조회 경로는 운영 데이터 ID를 사용합니다.

| 기능 | API | 요청·응답 |
|---|---|---|
| 기항지 여객 목록 | `GET /api/admin/voyages/{id}/passengers?voyageStopId=108&page=0&size=20` | 해당 기항지 승선·하선 대상, 예약번호, 승객 이름, 승하선 상태·시각을 페이지로 반환합니다. |
| 여객 승선·하선 | `PATCH /api/passengers/{id}/boarding`, `PATCH /api/passengers/{id}/alighting` | `{"voyageStopId":108}`. 예약에 지정된 현재 기항지에서만 처리하며, 재요청 시 기존 완료 이벤트를 반환합니다. |
| 여객 이력 | `GET /api/passengers/{id}/events` | 승하선 이벤트를 배열로 반환합니다. |
| 차량 이력 | `GET /api/reservation-vehicles/{id}/events?page=0&size=20` | 담당 선박의 차량 이벤트를 페이지로 조회합니다. |
| 차량 실제 위치 | `GET`·`POST /api/reservation-vehicles/{id}/actual-positions` | 등록은 `Idempotency-Key`와 `{"voyageStopId":108,"deckId":3,"xMm":1200,"yMm":800,"rotationDeg":0}`. 현재 정박 중인 기항지에서 선적 완료 차량만 기록합니다. |

실제 위치 등록은 담당 갑판과 좌표의 범위를 확인해 관측값과 변경 이력을 저장합니다. 충돌·동선 검증은 배치안 검증 API의 책임입니다. 여객이 하선해야 하는 기항지에서 미하선 상태라면 출항 또는 운항 종료가 거절됩니다.

<a id="placement"></a>

## 선택형 비동기 배치 작업

`RAMPWAY_PLACEMENT_QUEUE_ENABLED=true`로 작업 실행기를 활성화하고 `RAMPWAY_PLACEMENT_ENGINE_URL`을 설정합니다. 기존 동기 추천 호출도 그대로 사용할 수 있습니다. 비동기는 `POST /api/voyage-stops/{id}/placement-jobs?mode=FINAL&async=true`로 요청하며, `202`와 작업 ID를 반환합니다. `GET /api/placement-jobs/{id}/result`에서 상태와 후보를 확인하고 `POST /api/placement-jobs/{id}/cancel`로 `QUEUED`·`RUNNING` 작업을 취소할 수 있습니다. 실행 중 취소는 외부 HTTP 요청을 강제로 중단하지 않으며 완료된 응답을 배치안으로 저장하지 않습니다.

프런트에서 상대 경로를 호출할 때는 기존 관리자·차량·배치 프록시에 더해 `/api/passengers`를 Spring 백엔드로 전달합니다.

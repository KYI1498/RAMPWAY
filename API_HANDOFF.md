# RAMPWAY 프론트엔드 API 인계

백엔드 팀 안녕하세요! RAMPWAY 프론트 연동에 필요한 API를 **v4.1에 있는 API**와 **신규 제안 API**로 나눠 정리했습니다. 기존 API는 구현 여부와 테스트 가능한 정보를 확인 부탁드리고, 신규 API는 아래 초안을 기준으로 경로와 DTO를 협의하고 싶습니다.

## 1. 기존 명세에 있는 API — 구현 및 연동 확인

| 기능 | v4.1 API | 확인 요청 |
|---|---|---|
| 회원가입·인증 | API-001, 002, 097, 098 | 가입 약관 유형과 버전, 로그인 응답, 토큰 또는 쿠키 전달, 세션 갱신·로그아웃 방식 |
| 마이페이지 | API-003~006, 034~037 | 내 정보 조회·수정, 비밀번호 변경, 탈퇴, 차량 등록·수정·삭제 DTO |
| 운항 조회 | API-017, 021, 022, 025, 029, 313 | 날짜·출발지·도착지 검색 필드, 항구·기항지 ID, 운항 상태와 잔여 수용량 |
| 운임·예매 | API-042~048 | 구간별 견적, 할증·할인, 예약 생성·조회·취소, 여객·차량 상세 DTO |
| 비회원 예매 | API-104~109 | 이메일 인증 발송·검증·재발송, 세션 전달 방식, 예약 조회 및 취소 권한 |
| 결제·환불 | API-052~057 | 토스페이먼츠 결제 요청·승인, 결제 성공·실패 복귀, 중복 요청 처리, 환불 상태 |
| 공지사항·FAQ·자료실 | API-072~073, 077~078, 082~083, 088 | 프론트 호출 코드가 있습니다. 검색·페이징 파라미터와 작성자·게시일·첨부파일 응답 필드를 대조하고 싶습니다. |
| 왕복 예매 | API-339 | 조건부 API입니다. 두 편도의 통합 결제와 비회원 왕복 조회·취소 권한을 확정해야 합니다. |

예매 상세에서 **예약 상태·결제 상태·환불 상태**를 각각 확인할 수 있으면 좋겠습니다. SQL에서도 예약 `CONFIRMED`, 결제 `PAID`, 환불 `REQUESTED`가 별도 상태로 관리됩니다.

## 2. 신규 제안 API — 메서드·경로·DTO 초안

JSON 필드는 `camelCase`, 날짜·시각은 시간대가 포함된 ISO 8601로 제안합니다. 목록 응답은 기존 화면과 맞춰 `content`, `page`, `size`, `totalElements`, `totalPages`, `first`, `last`를 사용하면 좋겠습니다. `page`는 0부터 시작합니다.

### 계정 복구

아래 세 경로는 현재 프론트에서 호출하는 경로입니다.

| 메서드·경로 | 요청 | 응답 |
|---|---|---|
| `POST /api/auth/recovery/login-id` | `name`, `email` | `202` `{ accepted: true }` |
| `POST /api/auth/recovery/password` | `loginId`, `email` | `202` `{ accepted: true }` |
| `POST /api/auth/recovery/password/reset` | `token`, `newPassword` | `204` 본문 없음 |

아이디 찾기와 재설정 메일 요청은 계정 존재 여부와 관계없이 같은 응답을 반환해 주세요. 아이디 안내와 재설정 링크는 이메일로 전달하고, 재설정 토큰은 일회용으로 처리하는 방식입니다. 프론트에서 처리할 오류 코드로 `INVALID_RESET_TOKEN`, `INVALID_PASSWORD`가 필요하며, 발송 제한은 `429`로 제안합니다.

### 소셜 로그인

`{provider}`는 `google`, `naver`, `kakao` 중 하나입니다.

| 메서드·경로 | 요청 | 응답 |
|---|---|---|
| `GET /api/auth/social/{provider}/authorize` | 경로 `provider` | `302` 공급자 인증 화면으로 이동 |
| `GET /api/auth/social/{provider}/callback` | 공급자 콜백 쿼리 `code`, `state` 또는 `error` | 성공 시 회원 세션을 설정하고 프론트로 `302` 이동. 실패 시 프론트로 이동하면서 `errorCode` 전달 |

위 표는 쿠키 세션 기준 초안입니다. 일반 로그인과 세션 방식을 맞추고, 기존 가입 이메일과 겹치는 경우의 계정 연결 정책과 신규 가입 시 약관 동의 흐름을 함께 확정하고 싶습니다.

### 1:1 문의

회원 인증이 필요하며, 조회는 본인 문의로 제한합니다.

| 메서드·경로 | 요청 | 응답 |
|---|---|---|
| `POST /api/members/me/inquiries` | `category`, `title`, `content` | `201` `{ id, category, title, status, createdAt }` |
| `GET /api/members/me/inquiries` | 쿼리 `page`, `size`, `status?` | `200` 페이지 응답. `content[]` 항목은 `{ id, category, title, status, createdAt, answeredAt }` |
| `GET /api/members/me/inquiries/{id}` | 경로 `id` | `200` `{ id, category, title, content, status, createdAt, answeredAt, answer }`. `answer`는 답변 전 `null`, 답변 후 `{ content, createdAt }` |

상태는 우선 `RECEIVED`(접수), `ANSWERED`(답변 완료)로 제안합니다. 관리자 답변 등록 경로는 관리자 쪽 명세와 함께 확정 부탁드립니다.

### 회원 알림

회원 인증이 필요합니다.

| 메서드·경로 | 요청 | 응답 |
|---|---|---|
| `GET /api/members/me/notifications` | 쿼리 `page`, `size`, `unreadOnly?` | `200` 페이지 응답 + `unreadCount`. `content[]` 항목은 `{ id, type, title, message, createdAt, readAt, targetType, targetId }` |
| `GET /api/members/me/notifications/unread-count` | 없음 | `200` `{ unreadCount }` |
| `PATCH /api/members/me/notifications/{id}/read` | 경로 `id` | `200` `{ id, readAt, unreadCount }` |
| `PATCH /api/members/me/notifications/read-all` | 없음 | `200` `{ updatedCount, unreadCount }` |

`readAt`은 읽기 전 `null`이며, 연결할 화면이 없는 알림은 `targetType`, `targetId`를 `null`로 제안합니다.

### 고객용 번호판 기반 차종 조회

| 메서드·경로 | 요청 | 응답 |
|---|---|---|
| `POST /api/booking/vehicle-lookup` | `{ plateNumber }` | `200` `{ matched, vehicleModelId, modelName, fareClassCode }`. 조회 결과가 없으면 `matched: false`와 나머지 필드 `null` |

회원과 비회원 예매 화면 모두에서 사용할 수 있도록 접근 조건을 정해야 합니다. 응답에는 차종과 운임 분류만 포함하고, **실제 운임은 API-042 견적에서 계산**하는 구조를 제안합니다. `fareClassCode`는 견적 API에서 사용하는 차량 운임 분류와 맞춰 주세요. 내부 AI용 번호판 매칭 API-059는 고객 화면에서 호출하지 않습니다.

연동 가능한 항목부터 **테스트 서버 주소, 인증 방식, 요청·응답 샘플, 오류 응답 형식**을 공유 부탁드립니다. 신규 제안은 이미 구현된 API나 팀에서 쓰는 DTO가 있으면 그 계약에 맞춰 프론트를 연결하겠습니다.

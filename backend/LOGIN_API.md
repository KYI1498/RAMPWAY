# Rampway 로그인 (API-002)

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

## Login session

`GET /api/auth/session` accepts the existing Bearer access token and returns `memberId` and `role` for an active account. The login screen restores the token in the same browser tab until it expires. Signing out from that screen clears the tab's token.

## Guest booking

1. Request an email code with `POST /api/auth/guest/challenges` and `{"purpose":"CREATE","email":"guest@example.test"}`. Verify it at `POST /api/auth/guest/challenges/verify` with `challengeId` and the six-digit string `code`.
2. Send `Authorization: Guest <token>` to quote and create with `POST /api/reservations/quote` and `POST /api/reservations`. Include `expectedTotalAmount` when creating. The response returns a new management token for the booking.
3. With the management token, read `GET /api/guest/reservations/me`, start payment with `POST /api/reservations/{id}/payments`, then confirm at `POST /api/payments/{id}/confirm` with the provider's `paymentKey`, `orderId` and `amount`.
4. To retrieve an existing reservation, request a new challenge with `purpose: "MANAGE"`, `email` and `reservationNumber`. The returned management token can be revoked with `DELETE /api/auth/guest/session`.

The guest APIs require the Rampway v4 schema. Configure SMTP with `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` and credentials as needed, and set `RAMPWAY_GUEST_EMAIL_FROM` plus `RAMPWAY_GUEST_CODE_KEY` (minimum 32 bytes). Set `RAMPWAY_PAYMENT_SECRET_KEY` for payment operations. `RAMPWAY_PAYMENT_BASE_URL` defaults to Toss Payments and can target a local mock for integration testing.

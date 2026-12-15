# Rampway 백엔드

Java 21, Gradle, PostgreSQL 기반의 Spring Boot API입니다. 신규 로컬 DB에 [v4 스키마](db/RAMPWAY_v4.sql)를 먼저 적용합니다. 기존 데이터가 있는 DB에는 전체 초기화 SQL을 다시 실행하기 전에 적용된 스키마 버전을 확인합니다. 앱 시작 시 `schema-extension.sql`과 기존 데이터 이관 SQL이 실행됩니다. 기존 42개 테이블 환경을 정리할 때는 백업 및 [이관 절차](docs/ADMIN_BACKEND_REVIEW.md#원본-33개-테이블-기준으로-전환)를 따릅니다.

`backend/`에서 Windows는 `gradlew.bat bootRun`, macOS·Linux는 `./gradlew bootRun`을 사용합니다. 기본 포트는 `8090`입니다. DB 환경변수는 `SPRING_DATASOURCE_URL`, `USER_NAME`, `PASSWORD`를 사용합니다. JWT 발급에는 최소 64바이트의 `JWT_SECRET` 또는 `RAMPWAY_AUTH_JWT_SECRET`을 설정합니다.

## 프런트 연동

프런트에서 상대 경로 `/api/...`를 사용하려면 Vite 또는 배포 프록시가 API를 백엔드로 전달해야 합니다. 소셜 로그인을 사용할 때는 `/oauth2/rampway/**`와 `/login/oauth2/code/rampway/**`도 전달합니다.

- 회원과 관리자는 `Authorization: Bearer <accessToken>`으로 호출합니다. 비회원 예약과 결제는 `Authorization: Guest <guestToken>`을 사용합니다.
- Controller의 `ResponseEntity`는 HTTP 상태와 헤더를 정합니다. 성공 본문은 각 API의 DTO를 직접 반환합니다. `204`는 본문이 없고, 비회원 인증번호 발송의 `202`는 `challengeId`와 `expiresIn`을 반환합니다.
- 오류 응답은 일반적으로 `status`, `code`, `detail`, `errors`를 제공합니다. 비밀번호 재설정 실패 등 일부 응답에는 `code`가 없으므로 화면은 `detail`이나 기본 문구로 처리합니다.
- 페이지 목록은 `{"content":[],"page":0,"size":20,"totalElements":0,"totalPages":0}` 형태입니다. 기항지·운항 구간 목록은 배열을 직접 반환합니다.

### 화면별 요청 예시

| 기능 | API | JSON 또는 응답 규칙 |
|---|---|---|
| 로그인 | `POST /api/auth/login` | 요청 `{"loginId":"user01","password":"…"}`, 성공 `{"accessToken":"…","tokenType":"Bearer","expiresIn":1800}` |
| 계정·역할 확인 | `GET /api/auth/session` | 응답 예시 `{"memberId":12,"role":"FIELD_MANAGER"}` |
| 관리자 대시보드 | `GET /api/admin/dashboard/summary` | `SUPER_ADMIN`은 `system`, 선박·현장관리자는 담당 기항지별 `stops` 사용 |
| 회원 목록 | `GET /api/admin/members?page=0&size=20` | 페이지 응답의 `content` 사용 |
| 담당 배정 | `POST /api/admin/vessel-assignments` 또는 `POST /api/admin/stop-assignments` | `{"memberId":12,"vesselId":4}` 또는 `{"memberId":12,"voyageStopId":108}` |
| 차량 진행 | `GET /api/admin/voyages/{id}/reservations?voyageStopId=108` | 운항편 ID와 운항편별 기항지 ID를 함께 전달 |
| 선적·하선 완료 | `PATCH /api/reservation-vehicles/{id}/load` 또는 `/unload` | `{"voyageStopId":108}`과 `Idempotency-Key` 헤더. 동일 작업 재시도에는 같은 키 사용 |

비회원 인증·예약·결제, 소셜 로그인, 계정 복구 및 관리자 연동은 [통합 API 명세서](ADMIN_API.md)를 참고합니다. 배치 추천·검증에는 `RAMPWAY_PLACEMENT_ENGINE_URL` 설정이 필요합니다.

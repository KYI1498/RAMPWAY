# Rampway 계정 복구 API

로그인 화면의 **아이디 찾기** 또는 **비밀번호 찾기**에서 가입 이메일을 입력합니다. 비밀번호 재설정 메일의 링크를 열어 새 비밀번호를 저장한 뒤 로그인 화면으로 돌아갈 수 있습니다.

세 API 모두 로그인 없이 호출하며, 요청 본문은 JSON입니다.

| 요청 | 본문 | 성공 |
|---|---|---|
| `POST /api/auth/recovery/login-id` | `{"email":"member@example.com"}` | `202 Accepted` |
| `POST /api/auth/recovery/password` | `{"email":"member@example.com"}` | `202 Accepted` |
| `POST /api/auth/recovery/password/reset` | `{"token":"메일 링크에서 받은 값","newPassword":"NewRamp123!"}` | `204 No Content` |

메일 요청은 등록 여부와 관계없이 같은 성공 응답을 반환합니다. 활성 계정의 등록 이메일로만 메일을 발송하며, 계정당 같은 유형의 메일은 1분에 한 번 요청할 수 있습니다. 재설정 토큰은 20분간 유효하며 한 번만 사용할 수 있습니다. 새 토큰을 발급하면 이전 토큰은 무효가 됩니다. 잘못된 입력이나 만료된 토큰은 `400 Bad Request`를 반환합니다.

## 실행 설정

- Spring Boot의 `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` 및 SMTP 제공자가 요구하는 인증·TLS 환경 변수를 설정합니다.
- `RAMPWAY_RECOVERY_MAIL_FROM`에 발신 주소를 설정합니다. 메일 설정이 없으면 메일 요청 API는 `503 Service Unavailable`을 반환합니다.
- `RAMPWAY_RECOVERY_RESET_PAGE_URL`에 비밀번호를 입력할 프런트엔드 페이지 주소를 설정합니다. 기본 주소는 `APP_FRONTEND_URL`의 `/reset-password`입니다. 앱은 링크 끝에 `#token=...`을 붙이며, 포함된 재설정 화면이 이 값을 읽고 새 비밀번호와 함께 재설정 API에 제출합니다. 링크가 만료되거나 이미 사용됐으면 화면에 안내합니다.
- [회원 DB 초기화 SQL](src/main/resources/db/members-auth.sql)이 `members`에 계정 복구 컬럼을 추가합니다. DB에는 원본 토큰 대신 SHA-256 해시를 저장합니다.

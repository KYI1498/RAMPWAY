# Rampway 소셜 로그인

네이버, Google, 카카오 클라이언트 ID와 시크릿은 기존 Spring OAuth 설정을 통해 `rampway2/.env`의 `NAVER_CLIENT_ID`, `NAVER_CLIENT_SECRET`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `KAKAO_CLIENT_ID`, `KAKAO_CLIENT_SECRET`을 사용합니다.

## 공급자 콜백 설정

`APP_FRONTEND_URL`에는 가입·로그인 화면의 공개 오리진을 설정합니다. 기본값은 `http://127.0.0.1:5174`입니다. OAuth 콜백과 프런트는 세션 쿠키를 공유할 수 있도록 같은 오리진에서 서비스합니다. `RAMPWAY_SOCIAL_PUBLIC_URL`을 명시할 때도 이 공개 오리진을 사용합니다. 주소 끝에 슬래시를 붙이지 않습니다.

공급자 관리 콘솔에 아래 경로의 전체 URL을 각각 등록합니다. 로컬 프런트 개발 서버는 이 경로를 Spring Boot에 프록시합니다.

| 공급자 | 콘솔 항목 | 로컬 개발 콜백 URL |
| --- | --- | --- |
| [네이버](https://developers.naver.com/apps/#/list) | API 설정 → 네이버 로그인 → Callback URL | `http://127.0.0.1:5174/login/oauth2/code/rampway/naver` |
| [Google](https://console.cloud.google.com/auth/clients) | OAuth 클라이언트 → 승인된 리디렉션 URI | `http://127.0.0.1:5174/login/oauth2/code/rampway/google` |
| [카카오](https://developers.kakao.com/console/app) | 앱 → 플랫폼 키 → REST API 키 → Redirect URI | `http://127.0.0.1:5174/login/oauth2/code/rampway/kakao` |

네이버 웹 서비스 URL에는 `http://127.0.0.1:5174`를 사용합니다. 기존 쇼핑몰 콜백이나 운영 콜백이 등록되어 있으면 기존 항목을 유지하고 Rampway 개발 주소를 추가합니다.

배포 시 시작 경로 `/oauth2/rampway/authorization/*`, 콜백 경로 `/login/oauth2/code/rampway/*`와 `/api/auth/*`를 동일 오리진의 백엔드로 전달합니다. OAuth 왕복과 교환은 같은 HTTP 세션에서 진행합니다.

## 사용 및 API

1. 최초에는 일반 회원가입과 로그인을 합니다.
2. 로그인 완료 화면에서 현재 비밀번호를 다시 입력하고 연결할 공급자를 선택합니다. Spring Security가 공급자 OAuth 응답의 상태값을 확인하고, Rampway는 공급자와 공급자 계정 식별자로 연결을 저장합니다.
3. 이후에는 로그인 화면에서 연결한 공급자 버튼을 선택합니다. 브라우저로 전달되는 일회용 교환 티켓은 60초 동안 같은 세션에서만 사용할 수 있으며, 교환 시 일반 로그인과 동일한 액세스 토큰 응답을 반환합니다.

| 메서드 및 경로 | 요청 |
| --- | --- |
| `GET /oauth2/rampway/authorization/{provider}` | 네이버(`naver`), Google(`google`), 카카오(`kakao`) 인증 시작 |
| `POST /api/auth/social/link` | Rampway Bearer 토큰, `{"provider":"naver","password":"현재 비밀번호"}` |
| `POST /api/auth/social/exchange` | OAuth 왕복에 사용한 세션, `{"ticket":"콜백으로 받은 티켓"}` |

연결 정보는 `rampway_social_accounts`에 저장합니다. 신규 소셜 계정의 자동 가입과 이메일 기반 자동 연결은 사용하지 않습니다.

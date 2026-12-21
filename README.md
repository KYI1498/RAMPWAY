# RAMPWAY V7.4 통합

Spring Boot 백엔드와 Vue/Three.js 프론트엔드의 통합 소스입니다. STERN_40 합성 형상을 대상으로 합니다. 실제 선박 적용 승인은 별도 검증이 필요합니다.

## 실행

JDK 21과 Node.js 20.19 이상을 준비합니다. PostgreSQL 연결값은 실행 환경의 비밀 관리 방식으로 주입합니다. 저장소에 .env나 비밀번호를 넣지 않습니다.

- 백엔드 필수 변수는 DB_URL, DB_USERNAME, DB_PASSWORD입니다. 인증에 필요한 RAMPWAY_TOKEN_SECRET 및 외부 서비스 설정은 application.yml에서 확인합니다.
- Hibernate는 validate, SQL 자동 초기화는 never로 유지합니다.
- 배치 엔진은 RAMPWAY_PLACEMENT_ENGINE_MODE=v74를 사용합니다. 형상 계약에 맞지 않는 선박은 거부됩니다.
- 기본 백엔드 포트는 8091입니다. 다른 주소를 쓸 때는 프론트의 RAMPWAY_API_PROXY_TARGET을 설정합니다.

백엔드 디렉터리에서 실행합니다.

~~~powershell
.\gradlew.bat bootRun
.\gradlew.bat regressionTest
~~~

프론트 디렉터리에서 실행합니다.

~~~powershell
npm ci
npm test
npm run build
npm run dev
~~~

개발 화면은 http://localhost:5174 입니다. 기존 관리자 인증을 사용합니다.

## 검증 자료

- backend-fin/src/test/resources/fixtures에 Plan 100과 102의 입력 및 기준 좌표가 있습니다. 숫자 ID는 재현용 식별자이며 예약자 개인정보는 포함하지 않습니다.
- PlanReferenceRegressionTest는 기준 좌표의 정적 제약과 새 탐색 결과의 경로 검증을 수행합니다.
- tests/fixtures/stern40-deck-geometry.json은 합성 시험 형상입니다. 운영 DB에 자동 적용하지 않습니다.
- [16대 시험 SQL 및 정리 절차](tests/fixtures/README.md)는 별도 격리 DB에서만 수동 실행합니다.
- db/README.md에 수동 마이그레이션과 개발 전용 SQL 사용 범위가 있습니다.
- docs/stowage-inventory.md에 운영 코드와 검토 대상 목록이 있습니다.
- docs/integration-baseline.md에 기준 버전과 검증 범위가 있습니다.

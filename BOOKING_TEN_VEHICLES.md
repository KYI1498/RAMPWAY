# 고객 차량 예약·결제 연동 안내 (2026-12-27 최신)

이 절이 아래 과거 기록보다 우선합니다. 고정 10대 제한은 해제되었으며 실제 선박 잔여 공간·중량과 승객/운전자 조건으로 검사합니다.

- 받을 브랜치: `backend-junwon`. 백엔드는 저장소 루트의 `backend-fin/`을 사용합니다. API 경로와 고객 JSON 필드는 유지했습니다.
- SQL: 별도 전달하는 최신 **`RAMPWAY_FINAL.sql`** 전체를 **새 빈 PostgreSQL 18+ DB**에 한 번 실행합니다. 이 파일은 원본 사용자/예약 데이터가 포함되어 있어 공개 저장소에 추가하지 않습니다. Git의 과거 SQL과 혼동하지 마세요.
- SQL SHA256: `f661c9dbe0ff6271528c79be1ad37c313938b386be85420e074c97dcd9d33e0e`.
- 위 FINAL에는 예약 수정과 테스트 일반 항차가 포함되어 있습니다. `booking_ten_vehicles_migration.sql`을 추가 실행할 필요가 없습니다. 기존 데이터가 있는 DB에 FINAL을 덮어 실행하지 마세요.
- `backend-fin/.env`의 `DB_URL`을 새 DB로 지정하고 본인 DB 계정 및 기존 인증 설정을 넣은 뒤 백엔드를 재시작합니다. 실제 `.env`와 결제 키는 Git에 포함하지 않습니다.

테스트 방법:

1. 기존 일반 회원으로 로그인한 뒤 승선권 예매에서 **인천 → 자월 / 2026-12-29 / 1명·차량 1대**를 조회합니다.
2. **07:50 출발 / 09:05 도착** 항차를 선택하고 차량 번호 **`DEMO20261229`**를 입력합니다. 가상 소형차 모델이 조회됩니다. 원래 13종 차량의 미입력 최대중량을 임의로 채우지 않았습니다.
3. 승객/운전자 정보를 입력하고 견적 → 배치 확인 → 예약 생성 → 결제 주문 순서로 진행합니다. 현재 기본 운임은 성인 10,000원 + 차량 30,000원 = **40,000원**입니다. 실제 운임은 API 응답을 사용합니다.
4. 실제 토스 결제창은 백엔드 `TOSS_PAYMENTS_SECRET_KEY`와 **같은 상점의 테스트** `VITE_TOSS_PAYMENTS_CLIENT_KEY`를 프런트 `.env`에 설정하고 프런트를 재시작해야 합니다. SQL에 결제 키나 승인 완료 테스트 예약을 넣지 않았습니다.
5. 결제 복귀 후 `POST /api/payments/{paymentId}/confirm`을 호출해 `PAID`, 예약 상세에서 `CONFIRMED`를 확인합니다. 화면 복귀만으로 결제 완료로 처리하지 않습니다.

주의:

- 일반 항차 번호는 `DEMO-BOOKING-20261229-IC-JW`이며 실제 운항이 아닌 화면 연동용 가상 항차입니다. 예약 마감은 **2026-12-29 06:50 한국 시간**입니다. 이후에는 정상적으로 신규 예약이 차단됩니다.
- 항차 ID와 승선/하선 기항지 ID는 조회 응답을 사용합니다. 항구 ID와 기항지 ID를 혼동하거나 개발자 DB의 숫자를 고정하지 않습니다.
- 예약 생성의 응답이 유실되면 같은 요청을 무조건 다시 보내지 말고 생성 여부를 조회합니다. `previewId`는 입력을 바꾸지 않고 한 번만 사용합니다.
- 테스트 차량 제원은 가상 데이터입니다. 실제 차량은 승인된 모델 최대중량이 필요하고, 선박 공간·중량 검사도 그대로 적용됩니다.
- 백엔드 자동 검증의 토스 응답은 모의 응답입니다. 실제 토스 결제창/카드 인증까지 검증한 결과와 구분합니다.

이번 백엔드 변경은 다중 차량 배치 검증의 `plan.placements[].vesselDeckId` 전달 수정, 사용자·관리자 결제 처리 통일, 관리자 담당 범위 검사 및 승인 재시도/중복 결제 방지, 테스트 차량 조회 설정을 포함합니다. 기존 파일의 DTO·레포지토리·서비스·컨트롤러 구조를 사용합니다. 프런트·AI·별도 배치 엔진 변경은 포함하지 않습니다.

게시 코드 검증: `bootJar` 성공, 예약·차량·보안 회귀 **86개 통과/조건부 1개 제외**, 기존 DB 예약·결제 통합 **32개 통과**, 실제 배치 엔진을 사용하는 고객 예약·결제 API **3개 통과**. 토스 승인 응답만 모의 응답을 사용했습니다.

---

## 아래는 과거 작업 기록입니다

# 온라인·현장 최대 10대 예약 구현 및 검증

검토·구현일: 2026-12-27. 기준은 저장소의 `db/RAMPWAY_261223_final.sql`과 추가 마이그레이션이다. 다운로드 폴더 SQL은 사용하지 않았다. 실사용 DB는 읽기 전용 집계만 수행했고, 스키마·예약 데이터는 변경하지 않았다.

## Git 병합 전 실행 준비

### 추가 DTO 계층 정리

차량 교체, 편도·왕복 일정 변경, 여객 감소의 서비스 내부 HTTP 요청·응답과 컨트롤러 내부 차량 일정 변경 요청을 기존 `ReservationChangeDtos`로 이동했다(13개). 외부 응답에 포함되는 `SegmentRevision`은 기존 `ReservationDtos`로, 관리자 공간 조회 응답 `WhitelistSpaceStatus`·`PoolSummary`·`AreaSummary`는 기존 `PlacementDtos`로 이동했다. 총 17개 타입을 이동했으며 내부 업무 계산용 `Prepared`, `Draft`, `PreparedMove`, `Route`, 판정 검증용 입력 등은 서비스에 유지한다. 신규 소스·테스트 파일은 만들지 않았다.

이동 전후 모든 컨트롤러의 API 매핑과 17개 타입의 필드명·타입·검증 어노테이션을 대조했다. JSON의 `reservationVehicleId`, `batchPreviewId`, `segmentId`, `revision` 등은 유지되며 프런트 호출 변경은 필요하지 않다. 업무 로직은 변경하지 않았다. 기존 테스트 파일에 JSON 직렬화/역직렬화 및 왕복 입력의 중첩 검증 회귀를 추가했다.

DTO 이동 후 최종 검증: 실행 JAR `bootJar` 빌드 성공, 회귀 테스트 183개 중 181개 통과·기존 DB 조건부 2개 제외, 별도 PostgreSQL 예약 통합 테스트 19개 전부 통과. 신규 생성·개별 차량 교체·전체 일정 변경·왕복·합산 결제 주문·취소·현장 재시도·동시 접수·전체 롤백을 포함한다. 실사용 DB·운영 중량 데이터·프런트는 변경하지 않았고 실제 결제사 거래는 수행하지 않았다.

이번 병합 전 재검증 결과: `bootJar` 성공, 전체 로컬 회귀 182개 중 180개 통과·기존 DB 조건부 2개 제외, 별도 PostgreSQL의 차량 예약 통합 테스트 19개 전부 통과. 기존 17개에 온라인·현장 2대 예약과 현장 11대/변경 운임 거절 검증을 추가했고, 기존 현장 재시도 테스트에 같은 키·다른 본문 충돌 검증을 보강했다. 실제 결제사 승인 거래는 실행하지 않았다.

- 백엔드는 Java 21, 로컬 PostgreSQL을 사용한다. `backend-fin/.env.example`을 `.env`로 복사해 DB·토큰·프런트 출처를 설정한다. `.env`는 Git 제외 상태다. 브라우저의 실제 출처(프로토콜·호스트·포트)를 `CORS_ORIGINS`에 지정한다. 현장 생성의 `Idempotency-Key` 헤더는 CORS 허용 목록에 이미 포함돼 있다.
- 배치 엔진 기본값은 `RAMPWAY_PLACEMENT_ENGINE_MODE=v74`이며 백엔드 내장 엔진을 사용하므로 별도 AI 서버 URL이 필수는 아니다. 외부 엔진을 선택할 때만 `external`과 URL·토큰을 지정한다. 이 설정 예시와 중량 설정을 기존 `.env.example`에 추가했다. 선박 중량 예시는 기존 설정 기본값이며 운영 승인값을 의미하지 않는다.
- 공용 DB 담당자가 예약 쓰기를 중지한 상태에서 `db/booking_ten_vehicles_migration.sql`을 먼저 적용해야 한다. 이번 작업에서 공용/실사용 DB에는 적용하지 않았다.
- 차량 13종 최대중량은 승인값 입력이 필요하다. 운영값을 임의로 채우지 않았다. 별도 통합 테스트에서는 테스트 안에서만 합성 모델·운임·항차·관리자 배정 데이터를 생성하고 정리한다. 테스트 통과가 프런트용 공용 테스트 데이터가 준비됐다는 뜻은 아니다.
- Git에 예약 관련 기존 변경 파일과 함께 신규 배치 서비스, 통합 테스트, 마이그레이션, 스키마 추출 스크립트가 빠지지 않아야 한다. `build/`, `.env`, IDE 파일과 이번 예약 작업과 무관한 변경을 일괄 추가하지 않는다.

로컬 빌드·회귀 테스트:

```powershell
cd backend-fin
.\gradlew.bat bootJar regressionTest --offline --no-daemon
```

의존성을 처음 받는 팀원은 `--offline`을 빼고 실행한다. 실제 PostgreSQL 예약 테스트는 아래 「검증 재실행」에 따라 별도 빈 테스트 DB에 스키마와 마이그레이션을 먼저 설치한 뒤 실행한다. 일반 `rampway` DB를 통합 테스트 대상으로 지정하면 안 된다.

프런트 테스트 전 남은 준비는 공용 DB 마이그레이션, 승인된 모델 제원·유효한 운임·항차·공간 정책, 테스트 계정/현장 기항지 배정이다. 이메일 인증과 결제까지 테스트하려면 메일·결제사 테스트 키도 별도로 주입해야 한다. 온라인 생성 중복 방지 키 확장과 실제 결제사 승인 E2E는 이번 병합 전 설정·테스트 보강에 포함하지 않았다.

## 구현한 동작

- 온라인 견적·생성 DTO와 화면을 예약 1건당 0~10대로 확장했다. 왕복은 각 편당 최대 10대다.
- 현장 DTO·서비스는 최대 10대로 제한하고 현장 관리자 접수 화면에 신규 예약 폼을 연결했다.
- 차량마다 서로 다른 번호판·운전자를 요구한다. 차량 전체를 포함한 배치 추천과 검증을 모두 통과해야 예약한다. 최대 10대는 신청 상한이며 잔여 대수·공간·중량·차종 제한을 면제하지 않는다.
- 온라인 다중 차량은 `POST /api/reservations/placement-preview/batch`에 `leg`, `passengers`(인원수), `vehicles` 배열을 보내 하나의 `previewId`를 받는다. 기존 생성 API에 이 ID와 같은 전체 차량 배열을 보낸다. 기존 단일 차량 availability/preview API는 유지했다.
- 배치 판정은 차량 전체 입력·인증 세션·모델 제원·선택 공간 풀·현재 구간 점유와 버전에 묶이고, 저장 트랜잭션에서 한 번만 소비한다.
- 이전 신규 차량이 차지한 공간·보호 중량·차종별 대수를 다음 차량 검사에 누적한다. 온라인과 현장은 같은 모델 최대중량·설정된 여객 기준 중량을 사용한다. 현장 신고 중량은 요청 이력으로 보존하고 예약 용량은 모델 최대중량으로 확보한다.
- 각 차량 행에 모델 ID와 공간 풀, 필요 시 화이트리스트 차량 ID·확인 시각을 저장한다. 다중 차량 운임은 `fare_snapshot.vehicles[]`에 저장한다.
- 여러 대 예약의 개별 차량 교체는 `reservationVehicleId`로 대상을 선택한다. 일정 변경은 차량 전체를 다시 검사하며 차액 대기 중에도 전체 차량 대수·중량을 확보한다.
- 전체 취소·합산 결제는 기존 예약 단위 흐름을 사용한다. 현장 유료 신규 예약 화면은 `PENDING` 생성까지 연결하며, 결제 확정은 기존 현장 결제 API를 사용한다. 실제 토스 승인 거래는 이번에 실행하지 않았다.
- 현장 예약은 기존 비회원 접수 정책을 유지한다. 기관 화이트리스트는 등록된 자격으로 확인하며, 회원 도서민 자격을 현장 비회원 예약에 임의 부여하지 않는다.

## DB 마이그레이션

적용 파일: `db/booking_ten_vehicles_migration.sql`. 기존 덤프를 변경하는 대신 그 다음에 실행하는 트랜잭션형 마이그레이션으로 작성했다.

1. 예약당 1대 유일 인덱스를 제거하고 부모 예약 행 잠금으로 최대 10대를 강제한다. 예약 내 번호판·운전자 중복도 제한한다.
2. 기존 모델 ID를 예약 스냅샷·등록 차량·현장 요청 이력에서 복구한다. 과거 공간 풀 누락은 `GENERAL`로 보정한다. 원본이 없는 모델 ID는 추정하지 않는다.
3. 신규 차량에는 모델 ID와 유효한 최대중량을 요구한다. 예약 시 제원이 현재 모델과 다르면 전체 저장을 거절한다. 차량 모델 교체 시 모델 제원을 동기화한다.
4. 차종 그룹은 차량 행의 모델을 우선 참조한다. 모델만 바꾸거나 예약 항차·구간·유효 상태를 바꾸는 경우도 제한을 재검사한다. 모델·구간 변경은 이전 배치 판정의 버전을 무효화한다.
5. 명시한 온라인 마감 시각을 보존한다. 미설정 기본값은 **출항 1시간 전**이다. 기본값을 사용하는 항차의 출항 시각이 바뀌면 마감도 함께 이동한다. 출항 이후 마감은 거절한다.
6. 기존 미래 항차의 자정 마감은 과거 강제 기본값으로 보고 출항 1시간 전으로 보정한다. 자정을 의도적으로 지정했던 미래 항차가 있다면 적용 후 원하는 마감으로 다시 지정해야 한다. 자정 이외의 명시된 값은 보존한다.

배포는 예약 쓰기를 중지한 상태에서 마이그레이션을 먼저 적용하고 새 백엔드·프런트를 시작해야 한다. 기본 덤프만 설치한 DB에는 새 다중 차량 코드를 연결하면 안 된다.

```powershell
psql -X -v ON_ERROR_STOP=1 -d <적용할_DB> -f db/booking_ten_vehicles_migration.sql
```

## 실제 데이터 준비에서 발견한 차단 요인

저장소 덤프와 현재 연결된 로컬 DB 모두 차량 모델은 13종이며, **13종 모두 `max_weight_kg`가 NULL**이다. `db/demo_voyages.sql`이 참조하는 모델 16·17도 없다. 승인된 최대중량이나 누락 모델의 제원을 임의로 만들지 않았다.

따라서 코드·마이그레이션은 구현됐지만, 현재 실제 모델 데이터 그대로는 신규 차량 예약을 통과시키지 않는다. 승인된 최대중량이 입력되어야 실제 데이터 예약을 진행할 수 있다. 검토용 빈 입력표는 `db/vehicle_model_capacity_review.csv`에 작성했다. 이 CSV 자체는 DB를 변경하지 않는다.

시연 SQL에는 모델 존재·최대중량 사전 검사를 추가했다. 공간 정책 스냅샷도 생성하고 차량 제원은 모델에서 읽는다. 기존 덤프 복제본에서 시연 SQL의 누락 모델 차단을 확인했으며, 기존 예약 수가 그대로 유지됨을 확인했다. **현재 데이터로 시연 데이터 생성에 성공했다는 의미는 아니다.**

## 검증 결과

- 별도 PostgreSQL DB `rampway_codex_it_20261227_10`에 저장소 스키마와 마이그레이션을 설치했다. 테스트 데이터의 모델 중량은 명시적인 합성값이며 운영 기준으로 사용하지 않는다.
- DB 통합 테스트: 10대 생성·합산 결제 주문·전체 취소, 11대 및 번호판/운전자 중복 거절, 누적 공간·중량·차종 한도, 입력 변조·불완전 배치 거절, 차량별 화이트리스트, 온라인 마감 이후 현장 접수, 요청 재시도, 개별 차량 교체, 전체 일정 변경, 왕복 연결, SQL 직접 11대 삽입·모델만 변경하는 경로, 마감 시각 보존, 온라인/현장 동시 접수, 두 번째 차량 저장 실패 시 전체 롤백과 판정 소비 롤백을 검증했다.
- DB 통합 테스트의 배치 추천·검증 응답은 결정적인 테스트 대역이다. 별도로 실제 배치 탐색기의 10대 완전 배치와 승하선 재생 검증을 실행했다. DB부터 외부 엔진·결제사까지 연결한 실거래 E2E 검증은 아니다.
- 관련 백엔드 회귀: 84개 중 83개 통과, 기존 DB 조건부 테스트 1개 제외. 프런트 테스트 100개 통과. 프런트 production build 통과. 기존 대형 번들 경고는 남아 있다.
- 별도 복제 DB `rampway_codex_it_20261227_11`에 기존 데이터가 포함된 덤프를 복원하고 마이그레이션 및 재실행을 확인했다. 기존 예약·차량은 각각 410건이며 공간 풀 누락은 0건이다. 모델 ID 원본이 없는 82건은 모두 취소된 예약·차량이고, 활성 예약의 모델 ID 누락은 없다.

통합 테스트는 외부 DB 상태가 바뀌면 반드시 다시 실행되도록 Gradle의 up-to-date 생략을 해제했다. 테스트 대상은 이름이 `rampway_codex_it_`로 시작하는 별도 DB로 제한한다.

## 검증 재실행

기본 덤프에는 `CREATE DATABASE`와 `\connect rampway`가 들어 있다. 테스트 DB에 그대로 실행하지 말고 아래 도구로 데이터·DB 전환문을 제외한 스키마를 추출한다.

```powershell
python backend-fin/scripts/prepare-booking-test-schema.py
# 별도의 빈 rampway_codex_it_<숫자와_밑줄> DB를 준비한 다음:
psql -X -1 -v ON_ERROR_STOP=1 -d <테스트_DB> -f backend-fin/build/booking-it/schema.sql
psql -X -v ON_ERROR_STOP=1 -d <테스트_DB> -f db/booking_ten_vehicles_migration.sql
cd backend-fin
$env:DB_URL = 'jdbc:postgresql://127.0.0.1:5432/<테스트_DB>'
.\gradlew.bat isolatedDbTest --offline --no-daemon --tests 'com.project.rampway.TenVehicleBookingIntegrationTest'
```

이 테스트는 선박 ID 1을 자체 생성하므로 빈 테스트 스키마에서 실행해야 한다. 생성한 fixture는 트랜잭션 롤백 또는 해당 fixture만 지우는 정리 코드로 제거한다.

## 파일 추가 없는 JPA 계층 리팩터링

2026-12-27 추가 요청에 따라 신규 백엔드 소스·테스트·스크립트 파일을 만들지 않고 기존 파일만 수정했다.

- 단일·다중 배치 미리보기의 외부 요청과 응답을 기존 `ReservationDtos`로 이동했다. API 경로와 JSON 필드는 유지했다.
- 판정 잠금 조회·소비를 `PlacementPlanRepository`와 기존 `PlacementPreviewVerifier`로 모았다. 단일·다중 판정은 같은 소비 메서드를 사용한다.
- 차종 분류, 자격·공간 점유 조회, 일정 변경의 FK 지연·배치 버전 갱신을 기존 JPA 레포지토리로 이동했다. PostgreSQL JSONB·DB 함수·잠금이 필요한 쿼리는 레포지토리의 네이티브 `@Query`로 유지한다.
- `BatchVehicleBookingService`, `PlacementPreviewVerifier`, `ReservationSpacePolicy`, `ReservationScheduleChangeService`에는 직접 `JdbcTemplate` 접근을 남기지 않았다.
- 등록 차량의 소유권·모델 확인은 기존 `VehicleService`, 제원 검증·스냅샷 생성은 기존 `ReservationVehicle.Specifications`에서 공유한다. 엔진 입력 생성, 여객 운임 스냅샷, 예약 만료 시각, 차량 행 생성, 단일·다중 일정 변경 적용 루프도 중복을 줄였다.
- 서비스의 `Prepared`, `Vehicle` 등 중간 계산 상태는 내부 업무 모델로 유지했다. HTTP 요청·응답 DTO와 구분한다.
- 검증: 실제 PostgreSQL 통합 테스트 17개 통과, 관련 백엔드 회귀 84개 통과·기존 조건부 1개 제외, 프런트 테스트 100개 통과. 도서민 자격·공간 집계, JPA 판정 소비 가시성·재사용 거절, 공통 차량 소유권·제원 검증 테스트를 기존 테스트 파일에 추가했다.
- 실사용 DB와 차량 최대중량 데이터는 변경하지 않았다. 앞서 확인한 승인 최대중량 미입력 문제는 별도로 남아 있다.

## 프런트 담당자 전달용 API 연동 안내

현재 컨트롤러·DTO 기준이다. 아래 ID·번호판·운임·중량·시간·토큰은 형식 설명용 예시이며 실제 DB의 유효한 값으로 바꿔야 한다. 특히 중량 예시는 운영 승인값이 아니다. JSON 응답은 대표 예시이고 오류 응답은 별도 처리한다.

### 공통 계약과 연동 전 준비

- 온라인·현장 모두 예약 1건(왕복은 각 편)당 차량 0~10대다. 최대 10대를 항상 수용한다는 뜻은 아니다. 잔여 정원·공간·중량·차종별 정책·배치 검사를 모두 통과해야 한다.
- 차량마다 서로 다른 운전자가 필요하다. 10대면 승객도 최소 10명이다. `driverPassengerIndex`는 해당 요청 `passengers` 배열의 **0부터 시작하는 위치**이며 DB 승객 ID가 아니다. 승객 배열을 재정렬하면 운전자 연결도 함께 갱신하고 다시 판정한다.
- 번호판 중복은 서버 정규화 기준으로 거절된다. 화면에서도 중복 선택을 막는다. 모델 제원·공간 풀·예약 금액을 클라이언트가 임의로 정하지 않는다.
- JSON 요청은 `Content-Type: application/json`, 인증이 필요한 요청은 `Authorization: Bearer <accessToken>`을 보낸다. 현장은 담당 승선 기항지가 배정된 `FIELD_MANAGER` 계정으로 호출한다.
- 먼저 `db/booking_ten_vehicles_migration.sql` 적용과 승인된 모델 최대중량·제원, 운임·공간 정책·항차 데이터 준비가 필요하다. 실사용 DB에는 이번 작업에서 마이그레이션을 적용하지 않았다. 기존 확인 시 모델 13종의 최대중량이 모두 NULL이므로 현 데이터 그대로는 신규 차량 예약이 차단된다.
- 온라인 여객 유형은 정수 코드이며 현재 견적 정책에서 지원하는 값은 성인 `0`, 소아 `3`이다. 차량 `rate`는 현재 기본 요율 `0`을 사용한다. DTO의 숫자 허용 범위가 곧 모든 운임 지원을 뜻하지 않는다. 현장 여객 유형은 문자열을 사용하고 유효한 해당 유형 운임이 필요하다.

### 온라인 호출 순서

| 순서 | API | 화면에서 할 일 |
|---|---|---|
| 1 | `GET /api/voyages?date=2027-01-10&departurePortId=1&arrivalPortId=2&page=0` | 항차 선택. 선택 항차의 승하선 기항지 ID를 확보한다. |
| 2 | `GET /api/voyages/{id}/stops`, `GET /api/vehicle-models?page=0` | 실제 기항지 ID와 모델 정보 확인. 항구 ID와 기항지 ID는 다르다. 모델 목록은 페이지 단위다. |
| 3 | 회원 로그인 또는 비회원 이메일 인증 | 예약에 사용할 인증 세션을 확보한다. |
| 4 | `POST /api/booking/vehicle-lookup` | 번호판으로 승인된 모델 확인. 조회 실패 시 임의 모델로 진행하지 않는다. |
| 5 | `POST /api/reservations/quote` | 선택 명단 전체의 예상 운임 표시. |
| 6 | `POST /api/reservations/placement-preview/batch` | 차량 전체의 배치 가능 여부와 `previewId` 확보. |
| 7 | `POST /api/reservations` | 같은 입력과 `previewId`로 예약 생성. |
| 8 | `POST /api/reservations/{id}/payments` → 결제창 → `POST /api/payments/{paymentId}/confirm` | 서버 주문으로 결제하고 서버 승인 결과를 확인한다. |
| 9 | `GET /api/reservations/{id}` | 최종 예약 상태 표시. |

차량 0대는 배치 판정 없이 `vehicles: []`로 생성한다. 배치 API는 1~10대를 지원한다. 기존 프런트의 1대 흐름을 유지한다면 `/api/reservations/availability` → `/api/reservations/placement-preview`를 사용한다. 이 기존 availability에 `vehicles: 10`을 보내면 안 된다. 단일 판정에서는 availability 응답의 `previewContext.inputFingerprint`를 다음 preview 요청에 그대로 전달한다.

비회원은 먼저 아래 두 API를 사용한다.

```http
POST /api/auth/guest/challenges
```
```json
{"email":"booker@example.com","purpose":"CREATE"}
```
```json
{"challengeId":"11111111-1111-4111-8111-111111111111","expiresAt":"2027-01-10T00:10:00Z"}
```
```http
POST /api/auth/guest/challenges/verify
```
```json
{"challengeId":"11111111-1111-4111-8111-111111111111","code":"123456"}
```
```json
{"accessToken":"<CREATE_TOKEN>","session":{"purpose":"CREATE","email":"booker@example.com","reservationId":null,"expiresAt":"2027-01-10T00:20:00Z"}}
```

재전송은 `POST /api/auth/guest/challenges/resend`에 `challengeId`를 보낸다. 예약 생성 성공 후에는 응답의 `guestToken.accessToken`(MANAGE)을 저장하고 이후 결제·조회에 사용한다. 이미 소비된 CREATE 토큰을 계속 쓰면 안 된다. 예약자 이메일은 회원 정보 또는 인증된 비회원 세션을 기준으로 처리된다.

번호판 조회 예시:

```http
POST /api/booking/vehicle-lookup
```
```json
{"plateNumber":"12가3456"}
```
```json
{"matched":true,"vehicleModelId":1,"modelName":"승인 모델명","fareClassCode":"PASSENGER_CAR"}
```

이 API는 등록·승인된 데이터 조회이며 모든 번호판에 대해 외부 차량 정보를 자동 조회하는 API가 아니다. 회원의 `savedVehicleId`는 본인 소유이며 번호판·모델도 일치해야 한다.

견적 요청·응답 예시(2대):

```http
POST /api/reservations/quote
```
```json
{
  "trips":[{"voyageId":1001,"boardingStopId":10011,"alightingStopId":10012,"date":"2027-01-10"}],
  "passengerTypes":[0,0],
  "vehicles":[{"vehicleModelId":1,"rate":0},{"vehicleModelId":1,"rate":0}]
}
```
```json
{"passengers":2000,"vehicles":4000,"total":6000,"legs":[{"passengers":2000,"vehicles":4000,"vehicleAmounts":[2000,2000],"discountAmount":0,"surchargeAmount":0}]}
```

배치 요청·응답 예시:

```http
POST /api/reservations/placement-preview/batch
Authorization: Bearer <MEMBER_OR_CREATE_TOKEN>
```
```json
{
  "leg":{"voyageId":1001,"boardingStopId":10011,"alightingStopId":10012},
  "passengers":2,
  "vehicles":[
    {"plateNumber":"12가3456","vehicleModelId":1,"driverPassengerIndex":0,"rate":0},
    {"plateNumber":"34나5678","vehicleModelId":1,"driverPassengerIndex":1,"rate":0}
  ]
}
```
```json
{"available":true,"previewId":"22222222-2222-4222-8222-222222222222"}
```

여기의 `passengers`는 인원수다. 다음 생성 API에서는 실제 승객 배열이다. 10대도 같은 구조에서 차량 10개·서로 다른 운전자 인덱스 0~9·최소 10명의 승객으로 요청한다. 차량별로 예약 생성 API를 10번 호출하지 않는다.

생성 요청·응답 예시:

```http
POST /api/reservations
Authorization: Bearer <SAME_MEMBER_OR_CREATE_TOKEN>
```
```json
{
  "leg":{"voyageId":1001,"boardingStopId":10011,"alightingStopId":10012},
  "booker":{"name":"홍길동","phoneNumber":"01012345678","email":"booker@example.com"},
  "passengers":[
    {"name":"홍길동","birthDate":"1990-01-01","passengerType":0},
    {"name":"김영희","birthDate":"1992-02-02","passengerType":0}
  ],
  "vehicles":[
    {"plateNumber":"12가3456","vehicleModelId":1,"driverPassengerIndex":0,"rate":0},
    {"plateNumber":"34나5678","vehicleModelId":1,"driverPassengerIndex":1,"rate":0}
  ],
  "previewId":"22222222-2222-4222-8222-222222222222"
}
```
```json
{
  "id":5001,
  "reservationNumber":"EXAMPLE-5001",
  "reservationStatus":"PENDING",
  "totalAmount":6000,
  "expiresAt":"2027-01-10T00:15:00Z",
  "guestToken":null
}
```

HTTP 201이며 위 응답은 회원 예시다. 비회원은 `guestToken`에 해당 예약의 MANAGE 토큰이 담긴다. 입력 금액을 보내지 않으며 서버가 최종 금액을 다시 계산한다. `PENDING`은 결제 전 상태다. `expiresAt`은 실제 응답값으로 카운트다운하며 고정 15분을 가정하지 않는다.

온라인 결제 예시:

```http
POST /api/reservations/5001/payments
Idempotency-Key: <결제시도별로-유지할-키>
```
```json
{"paymentMethod":"CARD"}
```
```json
{"id":7001,"reservationId":5001,"orderId":"EXAMPLE_ORDER_5001","orderName":"예약 결제","amount":6000,"paymentStatus":"PENDING","purpose":"INITIAL","requestedAt":"2027-01-10T00:01:00Z"}
```

새 주문은 HTTP 201, 동일 주문 재응답은 200이다. 이 응답의 `orderId`, `amount`로 기존 결제창을 연다. 결제사 성공 복귀 후 다음을 호출한다.

```http
POST /api/payments/7001/confirm
```
```json
{"paymentKey":"<PAYMENT_PROVIDER_KEY>","orderId":"EXAMPLE_ORDER_5001","amount":6000}
```

성공 시 Payment Detail의 `paymentStatus`와 예약 재조회 상태를 확인한다. 결제창 성공 화면만으로 예약 확정을 표시하지 않는다. 결제 금액은 서버 주문값을 사용한다.

왕복은 각 편의 별도 `previewId`를 받은 뒤 `POST /api/reservations/round-trip`에 `{"outbound": <가는편 Create>, "inbound": <오는편 Create>}`를 보낸다. 응답은 `roundTripRootId`, `outbound`, `inbound`, `totalAmount`, `expiresAt`, `guestToken`이다. 각 편당 최대 10대이며 두 편은 함께 저장/롤백된다. 결제는 root 예약 ID로 합산 주문 1건을 만든다. 비회원 관리 토큰은 최상위 `guestToken`에서 읽는다.

### 현장 호출 순서와 예시

현장은 관리자 인증 → 담당 항차·기항지·활성 운임 선택 → availability → 생성 → 현장 결제 순서다. 온라인의 배치 `previewId`를 받거나 전달하지 않으며 서버가 전체 차량 판정을 수행한다.

```http
POST /api/admin/onsite-reservations/availability
Authorization: Bearer <FIELD_MANAGER_TOKEN>
```
```json
{
  "voyageId":1001,
  "boardingStopId":10011,
  "disembarkingStopId":10012,
  "bookerName":"홍길동",
  "bookerPhone":"01012345678",
  "bookerEmail":"booker@example.com",
  "passengers":[
    {"name":"홍길동","birthDate":"1990-01-01","passengerType":"ADULT","fareId":101},
    {"name":"김영희","birthDate":"1992-02-02","passengerType":"ADULT","fareId":101}
  ],
  "vehicles":[
    {"plateNumber":"12가3456","vehicleModelId":1,"registeredVehicleId":null,"driverPassengerIndex":0,"fareId":201,"declaredWeightKg":2000},
    {"plateNumber":"34나5678","vehicleModelId":1,"registeredVehicleId":null,"driverPassengerIndex":1,"fareId":201,"declaredWeightKg":2000}
  ]
}
```
```json
{
  "voyageId":1001,"boardingStopId":10011,"disembarkingStopId":10012,
  "totalAmount":6000,
  "lineItems":[
    {"category":"ADULT","fareId":101,"amount":1000},
    {"category":"ADULT","fareId":101,"amount":1000},
    {"category":"PASSENGER_CAR","fareId":201,"amount":2000},
    {"category":"PASSENGER_CAR","fareId":201,"amount":2000}
  ]
}
```

`fareId`와 금액은 선택한 선박·구간·날짜·유형의 실제 운임으로 바꾼다. `declaredWeightKg`는 신고 중량으로 양수이며 공차중량 이상·모델 최대중량 이하여야 한다. 모델 최대중량을 대신 설정하는 필드가 아니다. 용량 확보에는 모델 최대중량을 사용한다. 현장 신규 접수는 비회원 정책이므로 `registeredVehicleId`로 회원 차량을 연결하지 않는다.

생성은 **위 요청 본문에 `"expectedTotalAmount": 6000`을 추가**해 보낸다. 이 값은 availability 응답값이다.

```http
POST /api/admin/onsite-reservations
Authorization: Bearer <FIELD_MANAGER_TOKEN>
Idempotency-Key: 33333333-3333-4333-8333-333333333333
Content-Type: application/json
```
```json
{"reservationId":5002,"reservationNumber":"EXAMPLE-5002","amount":6000,"status":"PENDING"}
```

생성 응답은 HTTP 201이다. 온라인과 달리 `reservationId`, `amount`, `status`를 읽는다. 유료는 PENDING, 0원 예약은 CONFIRMED다. `Idempotency-Key`는 필수이며 출력 가능한 ASCII 1~100자(예: UUID)를 쓴다.

현장 결제 준비:

```http
POST /api/admin/onsite-reservations/5002/payments
Authorization: Bearer <FIELD_MANAGER_TOKEN>
```

본문은 없다. 응답의 `paymentId`, `orderId`, `amount`, `status`, `reservationId`를 사용한다. 결제사 처리 이후 다음 API로 승인 확인한다.

```http
POST /api/admin/onsite-reservations/5002/payments/confirm
```
```json
{"paymentKey":"<PAYMENT_PROVIDER_KEY>"}
```

현장 승인 요청은 온라인과 달리 `paymentKey`만 보낸다. 성공 시 결제 `status`는 PAID이며 예약이 확정된다. 이번 신규 현장 화면 연결 범위는 유료 예약 PENDING 생성까지다. 현장 결제 API는 존재하지만 결제 UI 연결·실제 결제사 거래 검증은 별도로 필요하다.

### 오류·재시도·상태 처리

- preview는 자리 확보가 아니다. 기본 유효시간 600초, 1회 소비이며 같은 인증 세션·항차·인원·차량 목록/순서·운전자 정보에 묶인다. 입력 변경·만료·동시 접수로 무효화되면 새 판정이 필요하다. `available=true`와 `previewId`를 확인하고 HTTP 오류도 처리한다.
- 온라인 생성에는 현장과 같은 중복 방지 키 계약이 없다. 타임아웃·502·504 등 결과 미확정 시 버튼을 잠그고 예약 조회/서버 확인 후 재접수한다. 새 preview를 받아 무조건 재생성하면 중복 예약 위험이 있다. 특히 비회원은 응답 유실 시 관리 토큰도 못 받았을 수 있다.
- 현장 생성의 통신 재시도에는 **동일 관리자·동일 키·동일 본문**을 유지한다. 새 키로 재시도하지 않는다. 같은 키에 다른 본문은 409 충돌이다. 사용자가 입력을 바꾸어 새 접수를 시작하면 재조회 후 새 키를 쓴다.
- 운임이나 정책이 바뀐 오류를 무한 자동 재시도하지 않는다. 운임 재조회 또는 새 판정으로 돌아가 사용자에게 변경 내용을 확인시킨다.
- 오류는 HTTP 상태와 `code`, `detail`을 기준으로 처리한다. 관리자 필드 오류는 `errors: [{"field":"...","message":"..."}]`도 반환한다. 모든 오류에 같은 부가 필드가 있다고 가정하지 않는다.
- `VEHICLE_PREVIEW_INVALID`는 다시 판정, `FARE_CHANGED`·`ONSITE_INPUT_CHANGED`는 현장 조회 갱신, `IDEMPOTENCY_KEY_CONFLICT`는 요청 키/본문 충돌 처리다. `CAPACITY_POLICY_UNAVAILABLE`·`VEHICLE_PREVIEW_UNAVAILABLE`는 정책·판정 서비스 확인 불가이므로 단순히 “만석”으로 표시하지 않는다.
- 온라인 마감 이후 현장 접수가 가능하더라도 승선/출항 마감·담당 기항지 권한·잔여 용량 검사는 유지된다. 온라인 마감과 PENDING 예약 결제 만료는 서로 다른 시간이다.
- `Instant` 응답의 `Z`는 UTC다. 시간대 변환 후 표시하며 서버 응답에 임의로 9시간을 더해 다시 전송하지 않는다. 원화 금액은 서버 정수 금액을 사용한다.

### 백엔드 변경을 쉽게 설명하면

1. 예약 하나에 차량 목록 최대 10대를 담도록 확장했다. 여러 차량을 별도 예약으로 쪼개지 않고 한 번에 접수·합산 결제·전체 취소한다.
2. 차량 전체가 함께 들어갈 수 있는지 확인한다. 대수뿐 아니라 차량 크기·최대중량·공간 자격·차종별 제한을 누적 검사하며, 한 차량이라도 실패하면 전체 저장을 롤백한다.
3. 조회 후 저장 사이에 다른 예약이 들어오는 경우도 다시 확인한다. 판정 입력과 버전을 검증하고 저장 잠금·DB 제약을 함께 사용한다.
4. 여러 차량 중 하나를 교체할 때는 `reservationVehicleId`로 대상을 구분한다. 일정 변경은 전체 차량을 다시 검사한다.
5. 온라인 마감은 명시값을 보존하고 미설정 기본값을 출항 1시간 전으로 수정했다. 출항 시각 변경 시 기본 마감도 따라간다. 현장은 별도 승선 마감 기준을 적용한다.
6. JPA 계층에 맞춰 기존 DTO·레포지토리·서비스에 정리했다. HTTP 계약은 DTO, DB 접근은 기존 레포지토리, 업무 검사는 서비스에 두었다. 공통 소유권·제원·금액 스냅샷·판정 소비 등의 중복을 줄였고, 리팩터링에서 신규 백엔드 파일을 추가하지 않았다.
7. 구현한 백엔드의 요청 필드·정책·재시도·상태 전환에 팀원이 볼 수 있는 주석을 추가했다.

직전 검증: PostgreSQL 통합 테스트 17개 통과, 관련 백엔드 회귀 84개 통과·기존 조건부 1개 제외, 프런트 테스트 100개 통과. 실제 배치 엔진의 10대 배치도 별도 확인했다. 통합 테스트에서는 배치 엔진 응답에 테스트 대역을 사용했고 실제 결제사 승인 거래는 수행하지 않았다. 이번 안내 작성에서는 API 계약을 소스와 대조했으며 기능 코드는 변경하지 않았다.

## backend-junwon 업로드 파일 목록

원격 대상은 `backend-junwon`이다. 최신 `main`의 통합 구조(`ai/`, `backend-fin/`, `db/`, `frontend/`)를 기준으로 기존 브랜치 이력을 보존한다. 로컬 AI·프런트·별도 배치 엔진 수정은 포함하지 않는다. 원본 SQL 덤프는 최신 main에 이미 있어 새로 추가하지 않는다.

차량 예약 기능 커밋 메시지:

```text
feat: 온라인·현장 차량 최대 10대 예약 및 JPA DTO 계층 정리
```

기능 변경 파일 53개(통합 구조 기준 커밋과 구분):

```text
BOOKING_TEN_VEHICLES.md
backend-fin/.env.example
backend-fin/build.gradle
backend-fin/scripts/prepare-booking-test-schema.py
backend-fin/src/main/java/com/project/rampway/members/repository/MemberRepository.java
backend-fin/src/main/java/com/project/rampway/placement/admin/controller/PlacementAreaSummaryController.java
backend-fin/src/main/java/com/project/rampway/placement/admin/controller/PlacementController.java
backend-fin/src/main/java/com/project/rampway/placement/admin/dto/PlacementDtos.java
backend-fin/src/main/java/com/project/rampway/placement/admin/service/PlacementService.java
backend-fin/src/main/java/com/project/rampway/placement/repository/PlacementPlanRepository.java
backend-fin/src/main/java/com/project/rampway/reservations/admin/controller/AdminReservationController.java
backend-fin/src/main/java/com/project/rampway/reservations/admin/controller/OnsiteReservationController.java
backend-fin/src/main/java/com/project/rampway/reservations/admin/dto/OnsiteBooking.java
backend-fin/src/main/java/com/project/rampway/reservations/admin/service/AdminReservationQueries.java
backend-fin/src/main/java/com/project/rampway/reservations/admin/service/OnsiteFareService.java
backend-fin/src/main/java/com/project/rampway/reservations/admin/service/OnsiteReservationService.java
backend-fin/src/main/java/com/project/rampway/reservations/admin/service/OnsiteReservationStore.java
backend-fin/src/main/java/com/project/rampway/reservations/controller/CustomerPlacementPreviewController.java
backend-fin/src/main/java/com/project/rampway/reservations/controller/ReservationChangeRestController.java
backend-fin/src/main/java/com/project/rampway/reservations/controller/ReservationRestController.java
backend-fin/src/main/java/com/project/rampway/reservations/dto/ReservationChangeDtos.java
backend-fin/src/main/java/com/project/rampway/reservations/dto/ReservationDtos.java
backend-fin/src/main/java/com/project/rampway/reservations/entity/ReservationVehicle.java
backend-fin/src/main/java/com/project/rampway/reservations/repository/ReservationRepository.java
backend-fin/src/main/java/com/project/rampway/reservations/repository/ReservationVehicleRepository.java
backend-fin/src/main/java/com/project/rampway/reservations/service/BatchVehicleBookingService.java
backend-fin/src/main/java/com/project/rampway/reservations/service/CustomerPlacementPreviewService.java
backend-fin/src/main/java/com/project/rampway/reservations/service/PassengerReductionService.java
backend-fin/src/main/java/com/project/rampway/reservations/service/PlacementPreviewVerifier.java
backend-fin/src/main/java/com/project/rampway/reservations/service/ReservationAvailabilityQueryService.java
backend-fin/src/main/java/com/project/rampway/reservations/service/ReservationAvailabilityService.java
backend-fin/src/main/java/com/project/rampway/reservations/service/ReservationCreationService.java
backend-fin/src/main/java/com/project/rampway/reservations/service/ReservationScheduleChangeService.java
backend-fin/src/main/java/com/project/rampway/reservations/service/ReservationSpacePolicy.java
backend-fin/src/main/java/com/project/rampway/reservations/service/ReservationVehicleChangeService.java
backend-fin/src/main/java/com/project/rampway/security/AccessScopes.java
backend-fin/src/main/java/com/project/rampway/security/SecurityConfig.java
backend-fin/src/main/java/com/project/rampway/vehicles/dto/VehicleDtos.java
backend-fin/src/main/java/com/project/rampway/vehicles/repository/VehicleModelRepository.java
backend-fin/src/main/java/com/project/rampway/vehicles/repository/VehicleRepository.java
backend-fin/src/main/java/com/project/rampway/vehicles/service/VehicleService.java
backend-fin/src/main/java/com/project/rampway/voyages/admin/service/AdminVoyageService.java
backend-fin/src/main/java/com/project/rampway/voyages/dto/VoyageDtos.java
backend-fin/src/main/java/com/project/rampway/voyages/entity/Voyage.java
backend-fin/src/main/java/com/project/rampway/voyages/repository/VoyageRepository.java
backend-fin/src/main/java/com/project/rampway/voyages/repository/VoyageSegmentRepository.java
backend-fin/src/test/java/com/project/rampway/TenVehicleBookingIntegrationTest.java
backend-fin/src/test/java/com/project/rampway/reservations/service/CustomerPlacementPreviewServiceTest.java
backend-fin/src/test/java/com/project/rampway/reservations/service/ReservationCreationServiceTest.java
backend-fin/src/test/java/com/project/rampway/reservations/service/ReservationSpacePolicyTest.java
backend-fin/src/test/java/com/project/rampway/vehicles/service/BookingVehicleLookupTest.java
db/booking_ten_vehicles_migration.sql
db/vehicle_model_capacity_review.csv
```

통합 후 업로드 코드 검증: 최신 main의 배치 엔진·외형 모델 키 변경을 보존한 상태에서 JAR 빌드 성공, 예약·차량·권한 관련 회귀 86개 통과·DB 조건부 1개 제외, PostgreSQL 예약 통합 19개 통과. 최신 main 엔티티가 요구하는 nullable `vehicle_models.visual_model_key` 컬럼을 기존 마이그레이션의 `ADD COLUMN IF NOT EXISTS`로 준비하며 값을 추정하지 않는다. 마이그레이션은 격리 테스트 DB에서 적용·재실행했고 실사용 DB는 변경하지 않았다.

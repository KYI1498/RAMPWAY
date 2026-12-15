# RampWay 관리자 백엔드 점검

점검 기준은 현재 Java 코드, PostgreSQL 초기화 SQL, 이 저장소의 프런트 소스와 Vite 프록시, 다운로드 폴더의 `RAMPWAY_API_v4.1.md`입니다. 저장소에 팀에서 갱신했다는 `docs/RAMPWAY_API_v4.1.md`와 관리자 화면 소스는 포함되어 있지 않습니다. 실제 선적 배치는 요청 메시지의 최신 흐름을 기준에 포함했습니다.

## 역할별 연동

| 화면 | 백엔드와 연결할 계약 | 별도 결정 또는 확인이 필요한 부분 |
| --- | --- | --- |
| 사이트 관리자 | [ADMIN API](../ADMIN_API.md#site-admin). 대시보드, 예약·회원 조회, 게시판과 첨부, 1:1 문의, 취소 요청 접수·조회 | ADMIN 취소 승인·반려 및 실제 환불 연결. 외부 저장소 방식의 기존 첨부 이관 |
| 현장 관리자 | [FIELD_MANAGER API](../ADMIN_API.md#field-manager). 담당 범위, 운항 예약·여객, 접수·계근, 대기장·계근대, 기항지별 이력 | 여객 본인 확인·현장 접수를 승선과 별도로 기록할 운영 정의 |
| 선박 관리자 | [VESSEL_MANAGER API](../ADMIN_API.md#vessel-manager). 운항 일정·탑승/적재 현황, 명단, 처리·이력, 2.5D 화면 데이터 | 갑판 원점·축, 차량 좌표 기준점, 0° 방향과 회전 부호를 화면과 합의 |
| 최고 관리자 | [SUPER_ADMIN API](../ADMIN_API.md#super-admin). 운영·매출/예약/결제/AI 통계, 결제·환불, 관리자 계정·배정, 통합 활동 | 이전 환불·운항 이벤트의 신규 감사 로그 이관 여부와 운영 결제사 검증 |
| 공통 | [공통 API](../ADMIN_API.md#common). 역할과 담당 범위, 요청별 재검증, 한국어 알림, 읽음 처리, 한국 시간 집계 | 관리자 화면의 실제 HTTP 호출·응답 바인딩과 화면 내 한국어 문구 검수 |

## 실제 선적 배치

- API-308~310은 담당 선박의 활성 배정을 확인합니다. FINAL·REARRANGEMENT는 현재 기항지에서 접수·계근을 마치고 현장에 있는 차량과 이후 기항지까지 계속 선적되는 차량을 입력으로 사용합니다. 계속 선적되는 차량은 기록된 실제 위치에 고정합니다.
- API-066~069 및 API-337은 후보 조회, 위치·순서 수정, 버전 관리와 미배치 사유를 제공합니다. 기존 저장값에 엔진 사유가 없으면 접수 대기, 계근 대기, 임시 출차 또는 배치안 미포함을 구분합니다. 엔진이 후보의 `unplacedVehicles`에 `reservationVehicleId,reasonCode,details`를 보내면 해당 차량·사유를 검증하고 저장합니다.
- 동기 추천 및 API-311 검증은 DB 입력을 짧은 트랜잭션에서 읽고 잠금을 해제한 뒤 FastAPI를 호출합니다. 저장·승인 전 다시 잠가 버전, 권한, 최신 차량·갑판 조건을 확인합니다. 입력이 변하면 `409 PLACEMENT_INPUT_CHANGED`로 응답합니다. 비동기 작업도 저장 직전에 확인하며, 이미 취소된 작업의 결과는 저장하지 않습니다.
- 충돌·갑판 경계·중량·하선 동선의 최종 판정은 연결된 FastAPI 엔진의 `validate` 계약에 의존합니다. API-070은 검증을 통과한 실제 계획만 승인하고, 같은 트랜잭션에서 이전 승인안을 `SUPERSEDED`로 바꿉니다. API-071은 반려 사유를 기록합니다.
- 사용자 공개 API-313과 API-043의 VIRTUAL 재검증 연동은 사용자 reservations 단계입니다. 현재 비회원 생성 API는 CREATE 토큰과 운항편에 잠금을 걸고 최신 구간 수용량과 요금을 확인합니다. 사전 조회는 자리를 확보하지 않습니다.

## 기능별 상태

| 기능 | 현재 상태 |
| --- | --- |
| 번호판 실시간 인식·재판독 | 같은 기항지의 기존 `plate_logs` 검색, 접수 매칭 검증과 이벤트 연결까지 가능. 수집·재판독·보정·SSE 전용 HTTP API와 실제 OCR 연동은 별도 |
| 계근·대기장 | 접수·계근, 입차·임시 출차·재입장, 계근대 배정·해제, 대기장 자리와 운영 이력 API 제공 |
| 차단기 | API-336과 장비 응답 처리 미구현. 장비 프로토콜과 연결 환경 필요 |
| 현장 예약 접수 | API-312 미구현. 회원/비회원 식별·이메일 검증 예외·결제 주체 및 사용자 예약 정책과 함께 확정 |
| 관리자 결제·환불 | 전체 검색·상세, 최고 관리자 승인/반려·재처리, 결제사 결과 미확인 안내와 감사 기록 구현 |
| 공지·FAQ·자료실·1:1 문의 | CRUD/첨부와 관리자 1:1 문의 응답 구현. 별도 공개형 Q&A 게시판 계약은 없음 |
| 최고 관리자 통계 | 기존 `statistics.revenue,reservations,payments,aiJobs`와 신규 운영 카드 제공 |

## 개발 표준과 디렉터리

- 조회 서비스는 가능하면 클래스에서 `readOnly = true`를 선언합니다. 여러 번 읽는 권한·목록·건수에는 읽기 스냅샷을 사용하고, 상태 변경 메서드만 쓰기 트랜잭션으로 재정의합니다. 배정·승하선·선적·취소처럼 상태 일관성이 필요한 조회 잠금은 변경 트랜잭션에서만 유지합니다.
- 서비스 내부의 Spring Data `Page`는 JPA 조회와 페이지 계산에 사용합니다. 프런트로 반환하는 페이지는 `AdminPage`의 `content,page,size,totalElements,totalPages`입니다. 성공은 API별 DTO와 HTTP 상태를 유지합니다. 관리 API 보안 오류와 업무 오류는 `application/problem+json`의 `status,code,detail,errors`를 기준으로 처리합니다. 전체 API의 과거 오류 코드와 영어 업무 메시지는 개별 계약 검토가 필요합니다.
- 고정 구조는 record DTO를 우선 사용합니다. 갑판 `layoutData`, 엔진 후보/검증 응답, 감사의 전후 값처럼 구조가 유동적인 필드는 `JsonNode`를 유지합니다. 동적 SQL 식별자는 고정 enum 값만 사용합니다.
- Java 코드는 업무별 패키지 아래 `controller,service,repository,dto,domain`을 사용합니다. 이번 정리에서 `siteadmin`의 컨트롤러, 대시보드 서비스, 게시판 정의, 조회 SQL을 분리했습니다. 비동기 배치 워커가 실행하던 작업 확보·실패 SQL은 `PlacementJobRepository`로 옮겼습니다. 서비스에 남은 업무 SQL은 HTTP 및 트랜잭션 계약을 확인하면서 기능별로 분리할 항목입니다.
- DB 초기화는 `src/main/resources/db`, 배치 회귀 테스트는 `src/test/java/com/project/rampway/placement/service`, 연동 검토서는 `docs`에 둡니다. 역할별 API 계약은 [통합 API 문서](../ADMIN_API.md)에 있습니다.

### 주요 코드 위치

| 디렉터리 | 책임 |
| --- | --- |
| `access/{controller,service,repository,domain,dto}` | 관리자 계정 화면, 담당 배정, 접근 감사 및 알림 |
| `siteadmin/{controller,service,repository,domain}` | 사이트 관리자 조회, 콘텐츠와 문의, 대시보드 집계 |
| `operation/{controller,service,repository,domain,dto}` | 담당 범위의 접수·계근·승하선·적재·운항 상태 변경 |
| `placement/{controller,service,repository,dto}` | 배치 입력·작업·계획과 승인 상태 |
| `placement/gateway`, `placement/worker` | FastAPI HTTP 호출과 비동기 배치 작업 실행 |
| `payment/{controller,service,gateway,dto}` | 결제·환불 조회와 처리, 외부 결제사 연동 |
| `catalog/controller/OperatingCatalogController.java` | 최고 관리자 정기 시간표·선박별 운임 경로와 입력 검증 |
| `siteadmin/controller`, `siteadmin/service` | 왕복 주문 연결·조회와 도서민 인증 심사 |
| `frontend/src/features/admin/island-resident` | 관리자 업무 화면의 도서민 인증 심사 |
| `security`, `common/security` | API 역할 규칙, 액세스 토큰 검증, 요청 제한 |
| `social` | 같은 패키지 내부에서 공유하는 소셜 인증 세션·계정 연동 구성 |

컨트롤러의 경로 주석은 담당 범위와 응답 의미를 설명합니다. 변경 서비스의 주석은 잠금, 재시도, 상태 변경 조건을 기록합니다. 상시 스키마 확장은 `schema-extension.sql`에 업무별 주석으로 구분하고 기존 데이터 이관은 `migrate-supplemental-records.sql`로 분리합니다.

## 사용자 백엔드와 공유할 규칙

- 회원 액세스 JWT는 HS512, 발급자 `rampway`, 유형 `RAMPWAY_ACCESS`, 회원 ID `sub`, `version`, 만료 시각을 사용합니다. 기본 유효기간은 30분입니다. 검증 후 DB의 활성 상태·현재 토큰 버전·역할을 읽습니다. 비회원 예약 토큰은 별개의 CREATE/MANAGE 계약입니다.
- 공유 상태값은 API와 PostgreSQL CHECK 제약을 기준으로 맞춥니다. 예약·차량 상태 변경을 REST 경로 밖에서 직접 처리하는 서비스도 기존 운항편 잠금과 상태 전이 규칙을 따라야 합니다. 외부 결제·배치 호출을 DB 잠금 안에 넣지 않습니다.
- 현재 앱은 실행 시 기존 스키마 보완 SQL을 적용합니다. 사용자·관리자 서버를 같은 DB에 배포할 때는 DB 변경 스크립트의 소유 팀과 실행 주체를 먼저 정합니다. UI 역할은 DB DDL 권한과 별개입니다.

## 검증과 남은 테스트

- 로컬 PostgreSQL과 테스트 결제·배치 엔진으로 역할별 담당 범위, 접수·계근·대기장, 승하선·선적·하선, 결제·환불, 가상 배치 승인 차단 및 비동기 취소를 HTTP로 검증했습니다. 추천 요청이 FastAPI를 기다리는 동안 계근 변경이 완료되고, 이전 입력의 후보가 409로 저장되지 않는 것도 확인했습니다. 관리자 UI 바인딩, 실장비와 운영 결제사는 별도 검증이 필요합니다.
- 저장소에 외부 호출의 트랜잭션 경계와 갑판 변경, 승인 검증 중 revision 변경, VIRTUAL 승인 차단의 세 가지 배치 회귀 테스트와 두 가지 JWT 테스트를 추가했습니다. 다음 CI 단계는 역할별 401/403/404, 담당 해제 직후 접근 차단, 동일 차량 동시 처리, 동일 배치안 동시 승인, 환불 중간 실패 복구를 PostgreSQL 테스트 DB에서 반복 실행하는 것입니다.

## 부록 · 사이트 관리자 구현 전 검토 기록

이 문서는 구현 전 검증 기록입니다. 구현된 경로와 필드는 [사이트 관리자 API](../ADMIN_API.md#site-admin)를 확인하세요.

검증 범위는 1번 `ADMIN`과 해당 화면에 적용되는 공통 조건입니다. 현재 체크아웃의 Spring 라우팅, 서비스, 보안 설정을 확인했습니다. [ADMIN_API.md](../ADMIN_API.md)는 기존 관리자 연동 문서이며, 이 체크아웃에는 v4.1 원본과 관리자 프런트 화면이 없어 API 번호, 요청·응답의 화면 일치 여부, 실행 환경의 응답은 검증 전입니다.

### 구현과 권한

| 요구 | 현재 구현 | ADMIN 접근 |
| --- | --- | --- |
| 대시보드 4개 집계와 최근 예약·공지·FAQ | `GET /api/admin/dashboard/summary`는 최고·현장·선박 관리자 요약만 구현 | 보안 필터에서 403. 서비스에도 ADMIN 분기가 필요 |
| 회원·비회원 예약 통합 검색 | 사이트 관리자 검색 API 없음. `GET /api/admin/voyages/{id}/reservations`는 현장·선박용 | 운항별 API도 ADMIN에는 403 |
| 예약 상세·탑승객·차량·결제·환불 상태 | `GET /api/reservations/{id}` 및 하위 `passengers`, `vehicles`는 비회원 예약 인증을 사용. 결제·환불은 고객용 조회와 최고관리자 환불 목록이 존재 | 관리자 통합 상세 없음. 비회원 인증 경로에 ADMIN 조회 권한이 없고 최고관리자 환불 목록은 403 |
| 취소 요청 조회·처리 | `POST /api/reservations/{id}/cancel`은 비회원 예약 취소 흐름. ADMIN용 취소 요청 큐 없음 | ADMIN 처리 범위 협의 필요 |
| 공지·FAQ·자료실 관리 | Spring 관리 API 없음. 등록·수정·삭제, 초안·숨김 조회, 첨부파일 관리 모두 필요 | 접근 대상 API 없음 |
| 1:1 문의 | Spring 목록·상세·답변·미답변 조회 API 없음 | 접근 대상 API 없음 |
| 회원 목록(API-007로 제시됨) | `GET /api/admin/members` 구현. 선택 필터 `role,status,keyword,page,size`. 항목 `id,loginId,name,email,phoneNumber,role,status` | `ADMIN`은 `USER`만 조회하며 다른 역할 필터는 403. `SUPER_ADMIN`은 기존처럼 전체 역할을 조회 |
| 회원 상세·예약·문의 이력 | 회원 목록과 회원 변경 경로는 있으나, ADMIN용 상세와 이력 조회 API 없음 | 접근 대상 API 없음 |

403은 활성 회원의 유효한 ADMIN 토큰을 기준으로 코드에서 판정한 값입니다. 활성 회원의 역할은 요청마다 DB에서 읽어 `ROLE_*` 권한으로 변환됩니다. 회원 목록의 ADMIN 권한은 GET에 적용됩니다.

### 경로·필드 초안

아래 경로는 v4.1 원본과 관리자 프런트 호출부 대조를 거쳐 확정합니다. 표에서 `/api/admin`은 경로 앞에 공통으로 붙습니다. 목록은 기존 `AdminPage`와 같은 `content,page,size,totalElements,totalPages`를 사용하고, 기본 `page=0,size=20`, 최대 `size=100`을 제안합니다. 변경 성공은 등록 201, 수정 200, 삭제 204를 제안합니다.

| 기능 | 메서드·경로 | 요청 필드 | 응답 필드 |
| --- | --- | --- | --- |
| ADMIN 대시보드 | `GET /dashboard/summary` | 선택 `date` (한국 날짜, 기본 오늘) | `role,date,timezone,counts,recentReservations,recentNotices,recentFaqs`. `counts`는 `todayReservations,pendingCancellationRequests,pendingRefunds,unansweredInquiries`. 최근 항목은 각 목록 DTO를 사용 |
| 예약 통합 검색 | `GET /reservations` | `keyword,bookerType,status,createdDate,memberId,page,size` | 예약 목록. 항목 `id,reservationNumber,bookerType,memberId,bookerName,voyageId,status,createdAt`. 비회원 `memberId=null` |
| 예약 상세 | `GET /reservations/{id}` | `id` | 예약 목록 항목 + `boardingStopId,alightingStopId,passengers,vehicles,payments,refunds`. 여객 `id,name,status`, 차량 `id,plateNumber,status`, 결제 `paymentId,amount,status,paidAt`, 환불 `refundId,paymentId,refundAmount,status,refundedAt` |
| 취소 요청 목록 | `GET /cancellation-requests` | `status,page,size` | `id,reservationId,status,reason,requestedAt`. 별도 취소 요청을 도입하는 경우의 후보 |
| 대기 환불 조회 | `GET /refunds` | 기존 `status,page,size` | 기존 환불 목록 계약 재사용 후보. ADMIN에는 조회 권한만 부여하고 화면에 필요한 필드 범위 확인 |
| 게시판 목록·상세 | `GET /boards/{type}/posts[/{id}]` | `type=NOTICE/FAQ/RESOURCE`, 목록에 `status,keyword,page,size` | 목록 `id,type,title,status,createdAt,updatedAt`. 상세는 `body,attachments` 추가 |
| 게시판 등록·수정·삭제 | `POST /boards/{type}/posts`, `PATCH/DELETE /boards/{type}/posts/{id}` | 등록·수정 `title,body,status`. 상태 후보 `DRAFT/PUBLISHED/HIDDEN` | 등록·수정은 게시판 상세, 삭제는 본문 없음 |
| 첨부파일 관리 | `POST /boards/{type}/posts/{id}/attachments`, `GET/DELETE /boards/{type}/posts/{id}/attachments/{attachmentId}` | 업로드 `multipart/form-data`의 `file` | 업로드 `id,fileName,contentType,sizeBytes`, 조회 파일 본문, 삭제는 본문 없음 |
| 문의 목록·상세 | `GET /inquiries[/{id}]` | 목록 `status,memberId,keyword,page,size` | 목록 `id,memberId,title,status,createdAt`. 상세는 `body,answer` 추가. 미답변 후보 `UNANSWERED` |
| 문의 답변 등록 | `POST /inquiries/{id}/answer` | `body` | `id,status,answer`. 답변 `body,answeredAt,answeredBy`. 최초 답변 전용이면 중복 등록에 409 반환 |
| 회원 상세·이력 | `GET /members/{id}`, `GET /members/{id}/reservations`, `GET /members/{id}/inquiries` | `id`, 이력 `page,size` | 상세는 기존 회원 목록 항목 재사용. 이력은 해당 회원으로 제한한 예약·문의 목록 응답 |

### 연동 전에 합의할 조건

- 오늘 예약은 예약 생성일 기준을 초안으로 잡았습니다. 화면이 출항일을 기준으로 하면 날짜 필터를 함께 조정합니다. 날짜 범위는 `Asia/Seoul` 자정 이상, 다음 날 자정 미만으로 계산합니다.
- 카드와 목록은 공통 조회 조건을 사용합니다. 오늘 예약은 `createdDate`, 미답변은 `status=UNANSWERED`를 제안합니다. 환불 대기는 기존 `REQUESTED`를 후보로 두고 `PROCESSING` 포함 여부를 확인합니다. 취소 요청 카드는 별도 요청 상태가 정해진 후 연결합니다.
- ADMIN의 취소 접수·승인·반려 범위와 환불 연계는 합의 후 계약을 정합니다. 기존 실제 환불 처리 API의 현재 권한은 `SUPER_ADMIN`입니다.
- 관리자 화면과 알림 문구는 한국어 조건을 적용합니다. 로그인 담당 범위, 관리자 알림, 나머지 세 역할의 세부 검증은 공통 및 후속 역할 검증 항목입니다.

## 원본 33개 테이블 기준으로 전환

새 DB는 원본 `RAMPWAY_v4.sql`을 적용한 뒤 앱을 시작합니다. 초기화 SQL은 기존 테이블을 확장하고, 조회·쓰기 계약을 제공하는 뷰와 시퀀스를 생성합니다. 회원 행에는 소셜 연결·문의·운영 감사·알림을, 예약 행에는 취소 요청을, 선박 행에는 시간표·선박별 운임을 보관합니다. 왕복 주문번호는 가는 편 예약에 저장하고 오는 편은 원본 `round_trip_root_id`로 연결합니다. 기존 예약·결제·환불 ID와 고객 견적용 `fares` 조회는 기존과 동일합니다.

기존 환경 전환 시 배포 전 DB 백업을 준비하고 이전 버전 및 새 버전의 업무 쓰기를 중지합니다. 앱 초기화의 `migrate-supplemental-records.sql`은 이전 테이블이 있으면 값을 복사하고 행 단위로 대조합니다. 예약의 기존 왕복 연결과 충돌하거나 시간표 참조가 맞지 않으면 이관 트랜잭션을 중단합니다. 이관 완료 표식이 기록돼 있어 다음 시작에서 재복사하지 않습니다. 이관 중에는 기존 테이블을 보존합니다.

격리 복제 DB에서 데이터·API 검증을 마친 후, 실제 전환에서는 새 업무 쓰기를 시작하기 전에 [검증된 레거시 테이블 정리 SQL](RAMPWAY_remove_verified_legacy_tables.sql)을 수동 실행합니다. 정리 SQL은 원본과 이관 결과를 다시 대조하고, 차이가 있거나 외부 의존성이 남아 있으면 삭제를 롤백합니다. 테이블을 정리하고 나서 이전 버전으로 되돌리려면 정리 전 백업과 새 버전에서 발생한 변경분의 복구 계획이 필요합니다.

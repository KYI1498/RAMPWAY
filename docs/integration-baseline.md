# 통합 기준과 검증 범위

기준 저장소는 codex/v74-integrated-20261220의 통합 트리입니다. 정리 전 HEAD는 ca1d92d8b6d2a0ca7158c43b729af37c7e784617입니다.

- 통합에 사용한 프론트 참조는 a1d06740c8495fe118388617041fbc598e9fb9b9입니다.
- 백엔드 참조는 4d6e5f684c7d0b6f6f5f661cb256b6f81cf31aa3입니다.
- 이전 clean 스냅샷의 프론트 0eb48fd5bb9a314973ac5ec34547f702af0068fe와 백엔드 5e7b6ce9f70b1b53c949d48bee7802a90895480c는 각각 위 참조의 조상입니다.
- integrated의 app 트리와 비교했으며 최근 탐색·좌표 정밀도·UI 수정은 현재 통합 트리를 기준으로 유지했습니다. clean의 별도 변경을 덮어쓰지 않았습니다.

## 회귀 범위

Plan 100은 4대 기준, Plan 102는 16대 기준입니다. 저장된 입력과 좌표를 fixture로 보존했습니다. 기준 좌표의 정적 제약과 새 후보의 독립 경로 재현을 자동 검사합니다. 과거 실제 UI 검증에서는 Plan 102가 16대 DRAFT로 저장되고 검증을 통과했습니다. Plan 97·99·100을 승인하지 않았습니다.

regressionTest는 DB 접속을 차단하고 아래 네 클래스를 제외합니다. 별도 격리 DB에서 실행하기 전에는 통과로 간주하지 않습니다.

- EquipmentPlateIntegrationTest
- AdminCustomerCareIntegrationTest
- FrontendContractPersistenceTest
- MemberEmailChangePersistenceTest

SQL은 별도 임시 PostgreSQL의 최소 스키마에 두 번 적용해 확인했습니다. 전체 서비스 스키마 및 운영 DB에 적용 검증한 결과는 아닙니다.

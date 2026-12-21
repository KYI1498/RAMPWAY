# 격리 PostgreSQL 통합 테스트

네 테스트는 실제 PostgreSQL 스키마가 필요합니다. 기존 rampway DB에서 실행하지 않습니다.

1. 별도 데이터베이스를 rampway_codex_it_ 뒤에 숫자와 밑줄만 붙여 생성합니다.
2. 대상 애플리케이션 스키마를 데이터 없이 복원합니다. 필요한 마이그레이션은 db/migrations의 수동 절차를 따릅니다.
3. backend-fin/src/test/resources/fixtures/isolated-db-integration-seed.sql을 해당 격리 DB에만 실행합니다.
4. DB_URL, DB_USERNAME, DB_PASSWORD와 테스트용 RAMPWAY_TOKEN_SECRET, RAMPWAY_RESIDENT_EVIDENCE_KEY를 실행 환경에 설정합니다.
5. backend-fin에서 .\gradlew.bat isolatedDbTest를 실행합니다.

작업은 DB_URL이 localhost 또는 127.0.0.1의 5432와 격리 DB 이름 패턴에 맞는지 검사합니다. 결과 XML의 skipped 값도 확인합니다. 스키마와 시험 행은 자동 생성되지 않습니다. 시험 DB의 보존 또는 제거는 관리자가 별도로 결정합니다.

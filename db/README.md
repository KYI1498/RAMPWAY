# 수동 DB 마이그레이션

이 SQL은 애플리케이션 시작이나 테스트에서 자동 실행되지 않습니다. 대상 DB와 백업을 확인한 뒤 관리자가 별도 승인 절차로 실행합니다. 기존 데이터베이스에는 이번 정리 작업에서 적용하지 않았습니다.

1. migrations/001_equipment_config.sql은 vessels와 ports의 JSONB NOT NULL 엔티티 매핑을 준비합니다. 기존 호환 컬럼과 기본값은 변경하지 않습니다.
2. migrations/002_plate_camera_columns.sql은 plate_logs의 nullable varchar(50) 카메라 컬럼을 준비합니다. 실제 카메라 값을 임의로 채우지 않습니다.
3. migrations/003_exact_placement_coordinates.sql은 vehicle_placements의 숫자 좌표에 소수 mm를 보존하도록 정밀도 제한을 확장합니다. 이미 제한 없는 numeric이면 변경하지 않습니다.

호환되지 않는 타입이나 필수 테이블 누락은 오류로 중단합니다. PostgreSQL에서 ON_ERROR_STOP을 사용해 파일별로 실행하고 Hibernate validate로 확인합니다. 기존 스키마와 데이터에 대한 백업 및 복구 절차를 먼저 마련합니다.

## 개발 시험 전용

16대 재현 및 정리 SQL은 [시험 자료 문서](../tests/fixtures/README.md)를 참조합니다.
아래 시험 SQL은 운영 마이그레이션 실행 대상에 포함하지 않습니다.

tests/fixtures/dev-only-synth16-reservations.sql은 예약·승객·차량 합성 데이터를 추가하는 수동 시험 스크립트입니다. 운영 마이그레이션에 포함하지 않습니다. 이름이 rampway_v74_fixture인 별도 시험 DB와 세션 설정 rampway.allow_test_seed=on을 모두 요구합니다. 시험 운항 1, 기항지 1·2, 운임 1·2, 차량 모델 1과 관련 제약조건을 먼저 준비해야 합니다. 해당 예약 번호가 있으면 건너뜁니다. 일부만 생성된 기존 행은 수동 점검합니다.

geometry JSON은 시험 선박 제원과 layout_data, protected_vehicle_zones의 참조 자료입니다. 물리적 실측값이나 실제 운항 승인 자료로 사용하지 않습니다.

# 수동 DB 마이그레이션

이 SQL은 애플리케이션 시작이나 테스트에서 자동 실행되지 않습니다. 대상 DB와 백업을 확인한 뒤 관리자가 별도 승인 절차로 실행합니다. 기존 데이터베이스에는 이번 정리 작업에서 적용하지 않았습니다.

1. migrations/001_equipment_config.sql은 vessels와 ports의 JSONB NOT NULL 엔티티 매핑을 준비합니다. 컬럼을 새로 추가할 때만 기존 행을 채우는 임시 기본값을 사용하고 제거합니다. 이미 존재하는 호환 컬럼의 기본값은 변경하지 않습니다.
2. migrations/002_plate_camera_columns.sql은 plate_logs의 nullable varchar(50) 카메라 컬럼을 준비합니다. 실제 카메라 값을 임의로 채우지 않습니다.
3. migrations/003_exact_placement_coordinates.sql은 vehicle_placements의 숫자 좌표에 소수 mm를 보존하도록 정밀도 제한을 확장합니다. 이미 제한 없는 numeric이면 변경하지 않습니다.

호환되지 않는 타입이나 필수 테이블 누락은 오류로 중단합니다. PostgreSQL에서 ON_ERROR_STOP을 사용해 파일별로 실행하고 Hibernate validate로 확인합니다. 기존 스키마와 데이터에 대한 백업 및 복구 절차를 먼저 마련합니다.

## 개발 시험 전용

16대 재현 및 정리 SQL은 [시험 자료 문서](../tests/fixtures/README.md)를 참조합니다.
아래 시험 SQL은 운영 마이그레이션 실행 대상에 포함하지 않습니다.

tests/fixtures/dev-only-synth16-reproduce.sql은 예약·승객·차량 합성 데이터를 추가하는 수동 시험 스크립트입니다. 운영 마이그레이션에 포함하지 않습니다. 이름이 rampway_v74_fixture인 별도 시험 DB와 세션 설정 rampway.allow_test_seed=on을 모두 요구합니다. 시험 운항 1, 기항지 1–5, 운임 1·2·3·8·13·17, 차량 모델 1–3과 관련 제약조건을 먼저 준비해야 합니다. 해당 예약 번호가 있으면 건너뜁니다. 일부만 생성된 기존 행은 수동 점검합니다.

geometry JSON은 시험 선박 제원과 layout_data, protected_vehicle_zones의 참조 자료입니다. 물리적 실측값이나 실제 운항 승인 자료로 사용하지 않습니다.

## Shared branch SQL package

The psql entry files at this directory root are the supported application order. They call the existing migration and fixture files rather than copying their SQL bodies.

### Changes identified against the fetched `origin/main`

The latest fetched main at the time of this inventory has no tracked `db/` SQL files. The shared branch migrations add the following schema changes:

1. `vessels.equipment_config` and `ports.equipment_config`: required JSONB columns with safe empty defaults used only while adding the columns; the migration removes those defaults after creation.
2. `plate_logs.camera_id` and `plate_logs.camera_code`: nullable `varchar(50)` fields. No camera IDs are backfilled.
3. `vehicle_placements.x_mm` and `vehicle_placements.y_mm`: unbounded PostgreSQL `numeric` columns, preserving fractional millimetres.
4. `vessels.depth_mm`: nullable integer plus a positive-value check. Hull depth is separate from the deck height limit.

`01_schema_update.sql` runs migrations 001–004 in order. Each migration checks the target type and is safe to re-run when the requested state is already present; incompatible schema stops with an exception.

`02_master_data_update.sql` runs the guarded `scripts/005_target_vessel.sql`. It changes only vessel ID 1 / code `seedc5e2914dd3`, from the known prior hull dimensions 65,000 × 14,000 mm with unknown depth to 56,470 × 13,500 × 3,000 mm. It verifies the existing MAIN DECK ID 1 is 50,200 × 12,800 × 4,500 mm with profile `STERN_40`. It does not rewrite deck geometry, plans, or vehicle coordinates. `scripts/rollback_vessel1_hull.sql` is the guarded rollback for this hull-only update.

The live `rampway` DB currently has vessel 1 and deck 1 configured with the verified STERN_40 layout: centered X boundary ±6,400 mm, Z 0–50,200 mm; parking X ±5,800 mm, Z 6,600–49,600 mm; open zone to Z=30,120 mm at 4,500 mm and stern zone Z=30,120–50,200 mm at 3,000 mm; bow-center ramp and center casing exclusion. This layout is already present in the DB. No separate committed SQL that originally wrote this JSON was found, so the update package verifies the deck profile/dimensions but deliberately does not replace `layout_data` or protected zones.

### Apply order

1. Take a backup of the destination DB.
2. From the repository root, apply schema and the guarded master update with `psql -X -v ON_ERROR_STOP=1 -d <database> -f db/01_schema_update.sql`, then `db/02_master_data_update.sql`.
3. Only in a separately prepared `rampway_v74_fixture` database with the documented voyage/stop/model/fare reference contract, run `psql -X -v ON_ERROR_STOP=1 -d rampway_v74_fixture -f db/03_dummy_data.sql`.
4. The dummy-data runner reuses `tests/fixtures/dev-only-synth16-reproduce.sql`. It adds 16 synthetic reservation/passenger/vehicle records with `.invalid` email domains, checks references and conflicts, and creates no placement plan. Use the placement API to create a DRAFT after seeding. Do not run this file against the development `rampway` DB.

The fixture depends on voyage 1 / stops 1–5, vehicle models 1–3 and fare IDs 1, 2, 3, 8, 13, 17. It is not an empty-database bootstrap. It does not copy existing plan 97, existing reservations, real passengers, or current row IDs.

### Backup and restore

Keep full database dumps outside the repository; do not commit them. Example plain SQL backup command (use a password prompt or a local password file, not a literal password in shell history):

```powershell
pg_dump --no-owner --no-privileges --format=plain -h localhost -U postgres -d rampway -f rampway_YYYYMMDD_HHMMSS_full.sql
```

Restore into a separate empty database with:

```powershell
createdb -h localhost -U postgres rampway_restore
psql -X -v ON_ERROR_STOP=1 -h localhost -U postgres -d rampway_restore -f rampway_YYYYMMDD_HHMMSS_full.sql
```

This SQL package was not applied to the live development DB during preparation. The dump was read-only. No main merge was performed.

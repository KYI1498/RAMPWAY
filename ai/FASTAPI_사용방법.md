# FastAPI 시험 실행 (Windows CMD)

1. `plate_logs_migration.sql`은 Git에 포함하지 않으므로 전달받은 파일을 ai 폴더에 준비한다. 별도 백업을 확인하고 DB 서버를 켠다. `plate_logs_migration.sql`은 plate_logs에 컬럼만 추가하며 전체 DB를 초기화하지 않는다.

```cmd
"C:\Program Files\PostgreSQL\18\bin\psql.exe" -h localhost -U postgres -d rampway_ai_test -v ON_ERROR_STOP=1 -f "C:\Users\dprtm\Desktop\MBC Acamemy IT\rampway\ai\plate_logs_migration.sql"
```

DB 사용자 이름이 다르면 `postgres`를 변경하고 비밀번호는 터미널 프롬프트에 입력한다. 실제 DB에 적용하기 전 백업·백엔드 연동 영향 확인. 실제 DB 서버는 응답하지만 암호가 필요해 이 마이그레이션은 아직 적용하지 않았다.

2. 이 PC에서는 FastAPI 및 PostgreSQL 의존성을 AI 폴더의 `_runtime_deps`에 별도로 준비했다. `E:\python\venv`의 CUDA PyTorch 등을 사용하며, 해당 폴더는 Git에 올라가지 않는다. 다른 PC에는 별도로 설치한다. torch를 교체하면 GPU 사용 가능 여부가 달라질 수 있다.

```cmd
cd /d "C:\Users\dprtm\Desktop\MBC Acamemy IT\rampway\ai"
E:\python\venv\Scripts\python.exe -m pip install "fastapi==0.115.6" "uvicorn==0.34.0" "psycopg[binary]>=3.2,<4"
```

3. `camera_config.example.json`을 `camera_config.json`으로 복사하고 실제 영상 주소와 port_id/voyage_id/voyage_stop_id를 기입한다. 전부 필수이며 JSON의 null을 그대로 사용할 수 없다. 카메라 코드 0은 대기장 입구, 1은 승선, 2는 하선이다. 기존 설정 파일에 `camera_id`가 있으면 키를 `camera_code`로 변경한다. `.json`에 비밀번호를 넣지 않는다.

4. 같은 CMD 창에서 DB 연결 정보를 지정한다. 사용자 이름·주소는 환경에 맞게 변경하며 비밀번호는 채팅이나 파일에 적지 않는다.

```cmd
set "RAMPWAY_DATABASE_URL=host=localhost port=5432 dbname=rampway_ai_test user=postgres"
set /p "PGPASSWORD=PostgreSQL password: "
E:\python\venv\Scripts\python.exe app.py --camera-config camera_config.json --retry-ocr "재판독 모델의 실제 경로"
```

기본 재판독 경로에 모델이 없으면 실행되지 않는다. 학원에서 사용한 독립 모델을 복사하고 경로를 지정한다. 경로에 공백이 있으면 따옴표를 유지한다. CUDA 드라이버/PyTorch와 정확한 재판독 모델은 별도로 준비해야 한다. 비밀번호 환경 변수는 터미널 종료 또는 `set PGPASSWORD=`로 지운다.

서버: http://127.0.0.1:8001/docs . 카메라별 기존 API는 `/api/cameras/{camera_code}/...`, 저장된 crop은 `/api/cameras/{camera_code}/results/{recognition_session_id}/crop`. crop 접근 인증은 아직 없다. 관리자 화면은 기존 활성 추적 crop을 사용하며 저장 결과 crop을 활용하도록 프론트 연동이 필요하다.

구현 상태·매칭 가정·제약과 팀 요청사항은 `BACKEND_HANDOFF.md`를 확인한다. 이 버전은 실카메라·실 DB·백엔드 업무 확정까지 검증된 운영 버전이 아니다.



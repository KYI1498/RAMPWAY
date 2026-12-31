# RAMPWAY — 카페리 차량·여객 예약 및 AI 번호판 인식·적재 배치 통합관리시스템

> 카페리(여객선)의 **여객·차량 예약, 결제·환불, AI 번호판 인식, 승선·하선 관리, 선박 갑판 적재 배치(2D/3D)**를 통합 관리하기 위한 팀 프로젝트입니다.  
> **안내:** 학습 및 시연 목적으로 제작한 프로젝트이며, 실제 해운사·기관의 공식 서비스가 아닙니다.

## 목차

1. [프로젝트 소개](#프로젝트-소개)
2. [주요 기능](#주요-기능)
3. [프로젝트 구조](#프로젝트-구조)
4. [GitHub 소스코드 설치 및 실행](#github-소스코드-설치-및-실행)
   - [1단계 — 프로그램 설치](#1단계--프로그램-설치)
   - [2단계 — GitHub에서 소스코드 다운로드](#2단계--github에서-소스코드-다운로드)
   - [3단계 — PostgreSQL 데이터베이스 준비](#3단계--postgresql-데이터베이스-준비)
   - [4단계 — Spring Boot 백엔드 실행](#4단계--spring-boot-백엔드-실행)
   - [5단계 — FastAPI AI 서버 실행 (선택)](#5단계--fastapi-ai-서버-실행-선택)
   - [6단계 — Vue 프론트엔드 실행](#6단계--vue-프론트엔드-실행)
5. [Docker Hub 이미지 설치 및 실행 가이드](#docker-hub-이미지-설치-및-실행-가이드)
   - [1. Docker Desktop 설치](#1-docker-desktop-설치)
   - [2. Docker 설치 확인](#2-docker-설치-확인)
   - [3. Docker Compose 파일 준비](#3-docker-compose-파일-준비)
   - [4. Docker Hub 이미지 다운로드 및 실행](#4-docker-hub-이미지-다운로드-및-실행)
   - [5. 실행 확인 및 접속](#5-실행-확인-및-접속)
6. [자주 발생하는 오류](#자주-발생하는-오류)

---

## 프로젝트 소개

일반 고객(회원·비회원), 현장 관리자, 선박·운영 관리자, 최고 관리자가 권한에 맞는 기능을 사용하는 웹 기반 **4-Tier 통합 운영관리시스템**입니다.  
**Vue 3 프론트엔드**가 예약·조회·관리 화면과 3D 갑판 미리보기를 제공하고, **Spring Boot REST API**가 인증·예약·결제·배치·업무 규칙을 담당하며, **FastAPI AI 서버**가 카메라 영상 기반 번호판 탐지·OCR·TTS 안내를 수행하고, **PostgreSQL**에 데이터를 저장합니다.

| 구분 | 기술 |
|---|---|
| 백엔드 | Java 21, Spring Boot 4.1.2, Spring Data JPA, Spring Security (JWT / OAuth2), Spring Mail, Springdoc OpenAPI, Lombok, Gradle Wrapper |
| 프론트엔드 | Vue 3, Vite 7, Vuetify 3, Pinia, Vue Router, vue-i18n, Axios, Three.js, Node.js `>= 20.19.0` / npm |
| AI 서버 | Python 3.12, FastAPI, Uvicorn, Ultralytics YOLO (`Rwdetect.pt`), OCR (`RwOCR.pt`), OpenCV, PyTorch, Edge TTS, psycopg |
| 데이터베이스 | PostgreSQL 18 (`rampway`) |
| 개발·실행 환경 | Windows CMD 기준, Docker Desktop 선택 사용 |
| 백엔드 기본 포트 | `8091` |
| 프론트엔드 개발 포트 | `5174` (Vite `/api` 프록시 → `http://127.0.0.1:8091`) |
| AI 서버 기본 포트 | 로컬 실행 시 `8001` (`app.py --port 8001`), Docker 이미지 실행 시 `8000` |

- GitHub 저장소 (`backend` 브랜치): [https://github.com/KYI1498/RAMPWAY/tree/backend](https://github.com/KYI1498/RAMPWAY/tree/backend)
- Docker Hub 저장소: [https://hub.docker.com/repositories/sumi0705](https://hub.docker.com/repositories/sumi0705)

## 주요 기능

| 영역 | 기능 |
|---|---|
| 회원·인증 | 회원가입, 로그인·로그아웃, 소셜 로그인(Google·Kakao·Naver), 비밀번호 재설정, 마이페이지, 도서민 증빙 심사 |
| 예약·조회 | 항차·운임·섬 안내 조회, 여객·차량 예약, 현장 예약, 예약 내역 조회(회원·비회원) |
| 결제·환불 | 토스페이먼츠(Toss Payments) 결제 승인·취소·환불 연동 |
| 선박·운항 관리 | 선박·갑판·항구·항차·기항지·담당자 배정 관리, 실시간 승선·하선 현황 및 출항 안내(TTS) |
| 적재 배치 | 갑판 중량·모멘트 계산, 배치안 생성·검증·승인, 2D/3D(Three.js) 배치 미리보기 |
| AI 번호판 인식 | 대기장 입구(`ENTRY`)·승선(`LOADING`)·하선(`UNLOADING`) 카메라 영상 탐지, 0.5초 간격 OCR, DB 예비 매칭 및 수동 검토(`MANUAL_REVIEW`) 분류 |
| 게시판·고객지원 | 공지사항, 자료실(첨부파일), FAQ, 1:1 문의 관리 |
| 관리자 대시보드 | 실시간 운영 현황, 회원 관리, 통계·리포트, 시연 항차 초기화 |

## 프로젝트 구조

아래는 `backend` 브랜치의 주요 폴더 구조입니다.

```text
RAMPWAY/                           ← git clone 후 생성되는 폴더
├── backend-fin/                   ← Spring Boot 백엔드 (포트 8091)
│   ├── src/main/java/com/project/rampway/
│   │   ├── attachments/           ← 첨부파일
│   │   ├── auth/                  ← 인증 / 소셜 로그인
│   │   ├── boarding/              ← 승선·하선
│   │   ├── common/                ← 공통 유틸·예외
│   │   ├── dashboard/             ← 관리자 대시보드
│   │   ├── faqs/                  ← FAQ
│   │   ├── fares/                 ← 운임
│   │   ├── members/               ← 회원·도서민 증빙
│   │   ├── notices/               ← 공지사항
│   │   ├── payments/              ← 결제·환불
│   │   ├── placement/             ← 차량 적재 배치
│   │   ├── plates/                ← 번호판 인식 로그
│   │   ├── ports/                 ← 항구
│   │   ├── reservations/          ← 예약
│   │   ├── resources/             ← 자료실
│   │   ├── security/              ← 보안·JWT 설정
│   │   ├── stowage/               ← 적재/밸런스
│   │   ├── vehicles/              ← 차량
│   │   ├── vessels/               ← 선박·갑판
│   │   └── voyages/               ← 항차·기항지
│   ├── src/main/resources/application.yml
│   ├── .env.example
│   ├── build.gradle
│   ├── gradlew.bat
│   └── gradle/wrapper/
├── frontend/                      ← Vue 3 / Vite 프론트엔드 (포트 5174)
│   ├── src/
│   │   ├── views/
│   │   │   ├── admin/             ← 관리자 화면 (운영·선박·현장·사이트·최고관리자)
│   │   │   ├── auth/              ← 로그인·회원가입
│   │   │   ├── display/           ← 전광판·표시 화면
│   │   │   ├── guidance/          ← 승선 안내
│   │   │   ├── member/            ← 마이페이지
│   │   │   └── public/            ← 예약·조회·공지·자료실·FAQ·문의
│   │   ├── components/
│   │   ├── router/
│   │   ├── services/
│   │   └── stores/
│   ├── .env.example
│   ├── package.json
│   └── vite.config.js
├── ai/                            ← FastAPI AI 번호판 인식·TTS 서버
│   ├── app.py                     ← FastAPI 진입점 (기본 포트 8001)
│   ├── camera_runtime.py          ← 카메라 영상·추적·OCR 런타임
│   ├── rampway_db.py              ← PostgreSQL 연동
│   ├── tts_service.py             ← Edge TTS 안내
│   ├── models/                    ← Rwdetect.pt, RwOCR.pt
│   ├── camera_config.example.json
│   └── requirements.txt
└── db_v1/                         ← PostgreSQL 18 스키마 및 시연 데이터
    ├── 00_run_all.cmd             ← 백업 후 DB 전체 초기화 (01~05 실행)
    ├── 01_schema.sql
    ├── 02_daily_data.sql
    ├── 03_verify.sql
    ├── 04_linked_demo.sql
    ├── 04_add_missing_demo.cmd
    ├── 05_verify_linked_demo.sql
    ├── 06_diagnose_placement_vehicles.sql
    ├── 07_list_placement_plans.sql
    ├── 08_inspect_demo_and_plan_locations.sql
    └── 사용방법.md
```

---

## GitHub 소스코드 설치 및 실행

**GitHub 소스코드로 실행하는 경우, 아래 데이터베이스 준비 방법 A/B 중 하나를 선택해 주세요.**

> Docker Hub의 완성된 이미지로 전체 4-Tier 프로젝트를 실행하려면 [Docker Hub 이미지 설치 및 실행 가이드](#docker-hub-이미지-설치-및-실행-가이드)를 이용하세요.

- **방법 A:** PC에 PostgreSQL 18을 직접 설치하여 사용 (`db_v1/00_run_all.cmd` 스크립트 실행 가능)
- **방법 B:** Docker Desktop에서 PostgreSQL 18 컨테이너를 실행하여 사용 (별도 PostgreSQL 설치 불필요)

### 1단계 — 프로그램 설치

Windows에서 다음 프로그램을 준비합니다.

| 프로그램 | 용도 | 다운로드 |
|---|---|---|
| Git | GitHub의 코드를 내려받기 | [Git for Windows](https://git-scm.com/downloads/win) |
| JDK 21 | Spring Boot 실행 및 빌드 | [Eclipse Temurin JDK 21](https://adoptium.net/temurin/releases/?version=21) |
| Node.js `>= 20.19.0` (LTS) | Vue 3 / Vite 7 실행 | [Node.js 공식 홈페이지](https://nodejs.org/) |
| Python 3.12 | AI 서버(FastAPI) 실행 시에만 설치 | [Python 공식 홈페이지](https://www.python.org/downloads/windows/) |
| PostgreSQL 18 | 방법 A를 선택한 경우에만 설치 | [PostgreSQL Windows 다운로드](https://www.postgresql.org/download/windows/) |
| Docker Desktop | 방법 B 또는 Docker Hub 4-Tier 전체 실행 시 설치 | [Docker Desktop for Windows](https://docs.docker.com/desktop/setup/install/windows-install/) |

### 2단계 — GitHub에서 소스코드 다운로드

#### 2-1. CMD 열기

`Windows 키 + R` → `cmd` 입력 → Enter를 누릅니다.

#### 2-2. 다운로드 폴더로 이동

```bat
cd /d "%USERPROFILE%\Downloads"
```

현재 위치를 확인합니다.

```bat
cd
```

#### 2-3. GitHub 저장소(`backend` 브랜치) 내려받기

```bat
git clone -b backend https://github.com/KYI1498/RAMPWAY.git
cd RAMPWAY
dir
```

- `git clone -b backend`: GitHub 저장소의 **`backend` 브랜치**를 PC에 처음 다운로드합니다.
- `cd RAMPWAY`: 다운로드된 프로젝트 폴더로 들어갑니다.
- `dir`: `backend-fin`, `frontend`, `ai`, `db_v1` 폴더가 보이는지 확인합니다.

---

### 3단계 — PostgreSQL 데이터베이스 준비

#### 방법 A. PostgreSQL 18 직접 설치

1. PostgreSQL 18을 `C:\Program Files\PostgreSQL\18\bin` 경로에 설치하고 서버를 실행합니다.
2. 설치 과정에서 지정한 `postgres` 계정의 비밀번호를 준비합니다.
3. CMD에서 `db_v1` 폴더로 이동해 초기화 스크립트를 실행합니다. (자세한 내용은 `db_v1/사용방법.md` 참고)

```bat
cd /d "%USERPROFILE%\Downloads\RAMPWAY\db_v1"
00_run_all.cmd
```

- 기존 `rampway` DB가 있으면 백업 후 초기화할지 묻는 메시지가 표시됩니다.
- 수동으로 생성만 할 경우 pgAdmin Query Tool에서 아래 SQL을 실행합니다.

```sql
CREATE DATABASE rampway;
```

4. 연결 정보는 다음과 같습니다.

| 항목 | 값 |
|---|---|
| 서버 주소 | `localhost` |
| 포트 | `5432` |
| 데이터베이스 | `rampway` |
| 사용자명 | `postgres` |
| 비밀번호 | PostgreSQL 설치 시 지정한 값 |

#### 방법 B. Docker에서 PostgreSQL 18 실행

**[Docker Desktop 설치](#1-docker-desktop-설치)**에 따라 Docker Desktop을 먼저 실행한 다음, 아래 컨테이너 실행 명령을 사용하세요.

```bat
docker pull postgres:18
docker run -d --name rampway-db -e POSTGRES_DB=rampway -e POSTGRES_USER=postgres -e POSTGRES_PASSWORD=CHANGE_ME -p 15432:5432 -v rampway-db-data:/var/lib/postgresql/data postgres:18
```

- **실행 전 `CHANGE_ME`를 본인이 사용할 개발용 비밀번호로 변경하세요.**
- PC에서 접속할 DB 주소는 `localhost:15432`입니다. 기존에 설치된 PostgreSQL(`5432`)과 충돌하지 않도록 다른 포트를 사용했습니다.
- 데이터는 `rampway-db-data` 볼륨에 저장되므로 컨테이너를 단순 중지해도 유지됩니다.

상태 확인 및 재시작:

```bat
docker ps
docker start rampway-db
```

---

### 4단계 — Spring Boot 백엔드 실행

CMD에서 `backend-fin` 폴더로 이동합니다.

```bat
cd /d "%USERPROFILE%\Downloads\RAMPWAY\backend-fin"
dir
```

`build.gradle`, `gradlew.bat`, `.env.example`이 표시되는지 확인합니다.

#### 4-1. 환경변수(`.env`) 설정

`.env.example`을 복사해 `.env` 파일을 만든 뒤 로컬 환경에 맞게 값을 채웁니다. (`.env`는 Git에 커밋하지 마세요.)

```bat
copy .env.example .env
```

필수 항목 예시:

```env
SERVER_PORT=8091
DB_URL=jdbc:postgresql://localhost:5432/rampway
DB_USERNAME=postgres
DB_PASSWORD=실제_DB_비밀번호
RAMPWAY_TOKEN_SECRET=충분히_긴_임의의_시크릿_문자열
CORS_ORIGINS=http://localhost:5174,http://127.0.0.1:5174
```

- **방법 B(Docker PostgreSQL)를 사용한 경우** `DB_URL`을 `jdbc:postgresql://localhost:15432/rampway`로 변경하세요.
- 결제, 메일, 공공데이터 API, 소셜 로그인 등을 사용할 경우 `TOSS_PAYMENTS_SECRET_KEY`, `MAIL_*`, `RAMPWAY_FERRY_API_KEY`, `RAMPWAY_GOOGLE_*` / `KAKAO_*` / `NAVER_*` 값도 `.env`에 입력합니다.
- 백엔드는 `ddl-auto: validate` 설정을 사용하므로 **3단계에서 `db_v1` 스키마가 먼저 준비되어 있어야** 정상 기동됩니다.

CMD에서 직접 환경변수로 덮어쓸 수도 있습니다.

```bat
set "DB_URL=jdbc:postgresql://localhost:5432/rampway"
set "DB_USERNAME=postgres"
set "DB_PASSWORD=실제_DB_비밀번호"
set "RAMPWAY_TOKEN_SECRET=임의의_시크릿_문자열"
```

#### 4-2. Gradle Wrapper로 백엔드 실행

```bat
gradlew.bat bootRun
```

최초 실행 시 Gradle과 라이브러리를 다운로드하므로 시간이 걸릴 수 있습니다. 서버가 정상 시작되면 **백엔드는 `http://localhost:8091`**에서 실행됩니다.

- Swagger UI(API 문서) 또는 REST API 엔드포인트로 동작을 확인할 수 있습니다.
- **이 CMD 창을 닫지 마세요.** 창을 닫거나 `Ctrl + C`를 누르면 서버가 종료됩니다.

---

### 5단계 — FastAPI AI 서버 실행 (선택)

번호판 인식(YOLO/OCR) 및 TTS 기능을 함께 테스트하려면 **새 CMD 창**을 열어 실행합니다.

```bat
cd /d "%USERPROFILE%\Downloads\RAMPWAY\ai"
python -m venv .venv
.venv\Scripts\activate
pip install -r requirements.txt
```

1. `camera_config.example.json`을 복사해 `camera_config.json`을 만들고 카메라 ID(`0`: ENTRY, `1`: LOADING, `2`: UNLOADING), 영상 주소(`source`), 운항·기항지 ID를 설정합니다.
2. 환경변수 `RAMPWAY_DATABASE_URL`을 설정합니다.
3. 서버를 실행합니다. (`app.py` 기본 포트는 `8001`입니다.)

```bat
python app.py --port 8001
```

자세한 AI 연동·카메라 설정은 `ai/README.md` 및 `ai/FASTAPI_사용방법.md`를 참고하세요.

---

### 6단계 — Vue 프론트엔드 실행

**새 CMD 창**을 엽니다. 백엔드 실행 창은 그대로 둡니다.

#### 6-1. 프론트엔드 폴더로 이동

```bat
cd /d "%USERPROFILE%\Downloads\RAMPWAY\frontend"
dir
```

`package.json`이 있는 위치인지 확인합니다.

#### 6-2. 환경변수(`.env`) 설정

```bat
copy .env.example .env
```

로컬 개발 기본값은 다음과 같습니다.

```env
VITE_API_BASE_URL=/api
RAMPWAY_API_PROXY_TARGET=http://127.0.0.1:8091
VITE_CAMERA_API_BASE_URL=http://localhost:8000
VITE_AI_API_BASE_URL=http://localhost:8001
```

#### 6-3. npm 패키지 설치 및 실행

```bat
npm install
npm run dev
```

터미널에 `Local: http://127.0.0.1:5174/`처럼 접속 주소가 표시되면 브라우저에서 엽니다.

> **중요:** 화면은 Vue(`5174`)에서 제공하고, API 요청(`/api`)은 Vite 프록시를 통해 Spring Boot(`8091`)로 전달됩니다. 백엔드와 AI 서버가 실행 중이어야 모든 기능이 정상 연동됩니다.

---

## Docker Hub 이미지 설치 및 실행 가이드

이 방법은 GitHub 소스코드 없이 Docker Hub(`sumi0705`)에 배포된 **4-Tier 이미지**로 프로젝트를 실행합니다.  
**Docker Desktop만 설치하면 되며**, Git·JDK·Node.js·Python·PostgreSQL을 별도로 설치할 필요가 없습니다.

| 서비스 | 이미지 | 컨테이너 포트 | 역할 |
|---|---|---|---|
| `frontend` | `sumi0705/rampway-4tier-frontend:1.0` | `80` | Vue 3 빌드 정적 파일 + Nginx |
| `backend` | `sumi0705/rampway-4tier-backend:1.0` | `8091` | Spring Boot REST API (Java 21) |
| `ai` | `sumi0705/rampway-4tier-ai:1.0` | `8000` | FastAPI 번호판 인식·TTS 서버 (Python 3.12) |
| `db` | `postgres:18` | `5432` | PostgreSQL 18 데이터베이스 |

### 1. Docker Desktop 설치

1. [Docker Desktop for Windows 설치 안내](https://docs.docker.com/desktop/setup/install/windows-install/)에서 설치 파일을 다운로드해 설치합니다.
2. 필요한 경우 WSL 2를 설정하고 PC를 재부팅합니다.
3. Docker Desktop을 실행합니다.

### 2. Docker 설치 확인

CMD를 열고 다음 명령어를 입력합니다.

```bat
docker --version
docker compose version
```

### 3. Docker Compose 파일 준비

원하는 폴더에 `docker-compose.yaml` 파일을 만들고 아래 내용을 저장합니다.

```yaml
services:
  db:
    image: postgres:18
    container_name: rampway-db
    environment:
      POSTGRES_DB: rampway
      POSTGRES_USER: postgres
      POSTGRES_PASSWORD: ${POSTGRES_PASSWORD:?POSTGRES_PASSWORD must be set}
    ports:
      - "5432:5432"
    volumes:
      - rampway_postgres_data:/var/lib/postgresql/data
    restart: unless-stopped

  backend:
    image: sumi0705/rampway-4tier-backend:1.0
    container_name: rampway-backend
    environment:
      SERVER_PORT: "8091"
      DB_URL: jdbc:postgresql://db:5432/rampway
      DB_USERNAME: postgres
      DB_PASSWORD: ${POSTGRES_PASSWORD:?POSTGRES_PASSWORD must be set}
      RAMPWAY_TOKEN_SECRET: ${RAMPWAY_TOKEN_SECRET:?RAMPWAY_TOKEN_SECRET must be set}
      CORS_ORIGINS: http://localhost,http://127.0.0.1
    ports:
      - "8091:8091"
    depends_on:
      - db
    restart: unless-stopped

  ai:
    image: sumi0705/rampway-4tier-ai:1.0
    container_name: rampway-ai
    environment:
      RAMPWAY_DATABASE_URL: postgresql://postgres:${POSTGRES_PASSWORD:?POSTGRES_PASSWORD must be set}@db:5432/rampway
    ports:
      - "8000:8000"
    depends_on:
      - db
    restart: unless-stopped

  frontend:
    image: sumi0705/rampway-4tier-frontend:1.0
    container_name: rampway-frontend
    ports:
      - "80:80"
    depends_on:
      - backend
      - ai
    restart: unless-stopped

volumes:
  rampway_postgres_data:
```

> **참고:** 위 Docker Hub 이미지 태그는 `:latest`가 아닌 **`:1.0`**입니다. 또한 백엔드는 `ddl-auto: validate`로 설정되어 있으므로 최초 실행 시 `db_v1/01_schema.sql` 등의 스키마가 `rampway` DB에 반영되어 있어야 합니다.

### 4. Docker Hub 이미지 다운로드 및 실행

**`docker-compose.yaml`을 저장한 CMD 창에서** 필수 환경변수를 설정합니다.

```bat
set /p "POSTGRES_PASSWORD=사용할 DB 비밀번호 입력: "
set /p "RAMPWAY_TOKEN_SECRET=사용할 JWT 시크릿 키 입력: "
```

입력한 뒤 같은 CMD 창에서 다음 명령어를 실행합니다.

```bat
docker compose pull
docker compose up -d --no-build
```

- `docker compose pull`: Docker Hub에서 `sumi0705/rampway-4tier-*` 이미지 3개와 `postgres:18` 이미지를 내려받습니다.
- `docker compose up -d --no-build`: 이미지를 다시 빌드하지 않고 백그라운드에서 4개 컨테이너를 실행합니다.
- **CMD 창을 새로 열어 다시 실행하는 경우 `POSTGRES_PASSWORD`와 `RAMPWAY_TOKEN_SECRET` 환경변수를 다시 설정해야 합니다.**

### 5. 실행 확인 및 접속

컨테이너 실행 상태를 확인합니다.

```bat
docker compose ps
```

`db`, `backend`, `ai`, `frontend` 서비스가 모두 실행 중이면 브라우저에서 **[http://localhost/](http://localhost/)**로 접속합니다.

- 프론트엔드: `http://localhost/`
- 백엔드 API: `http://localhost:8091/`
- AI 서버: `http://localhost:8000/`

종료할 때는 같은 폴더에서 다음 명령어를 실행합니다.

```bat
docker compose down
```

**주의:** `docker compose down -v`는 DB 볼륨을 삭제하므로 데이터 보존이 필요하면 사용하지 마세요. PC에서 `80`, `8091`, `8000`, `5432` 포트를 이미 사용 중이면 충돌할 수 있습니다.

---

## 자주 발생하는 오류

| 현상 | 확인 방법 / 해결 |
|---|---|
| `git` 명령을 찾을 수 없음 | Git 설치 후 CMD를 새로 열고 `git --version` 확인 |
| `gradlew.bat`을 찾을 수 없음 | `backend-fin` 폴더인지 `dir`로 확인 (폴더명이 `backend`가 아닌 **`backend-fin`**) |
| `JAVA_HOME` 또는 Java 버전 오류 | JDK 21 설치·`PATH`/`JAVA_HOME` 확인 |
| Gradle 처음 실행이 오래 걸림 | 최초 실행 시 Gradle 및 의존성 다운로드 시간이 필요할 수 있음 |
| `RAMPWAY_TOKEN_SECRET` / `DB_PASSWORD` 누락 오류 | `.env` 파일 또는 CMD 환경변수 설정 여부 확인 |
| PostgreSQL 연결 오류 / 스키마 검증 실패 | DB 실행 여부, DB 이름 `rampway`, 포트(직접 설치 `5432` / Docker `15432`), 비밀번호, `db_v1` 스키마 적용 여부 확인 |
| `http://localhost:8091/`에서 404 | 루트 화면이 없는 REST API 서버이므로 정상; 프론트엔드(`5174` 또는 `80`)에서 접속 |
| `vite` 명령을 찾을 수 없음 | `frontend`의 `package.json` 확인 후 `npm install` 실행 (Node.js `>= 20.19.0` 필요) |
| 프론트엔드가 보이지만 API 호출 실패 | 백엔드(`8091`) 실행 여부, `RAMPWAY_API_PROXY_TARGET`, `CORS_ORIGINS` 설정 확인 |
| AI 서버 연결 실패 | 로컬 실행은 `8001`, Docker 실행은 `8000` 포트인지 확인 및 `VITE_AI_API_BASE_URL` 점검 |
| Docker 이미지 pull 실패 (`manifest for ...:latest not found`) | 이 프로젝트의 Docker Hub 이미지 태그는 **`:1.0`**이므로 태그가 `:1.0`인지 확인 |
| 포트가 이미 사용 중 | 기존 실행 중인 `80`, `5174`, `8000`, `8001`, `8091`, `5432` 프로세스 또는 컨테이너 확인 |
| `docker` 명령 오류 | Docker Desktop 설치·실행 여부 확인 |

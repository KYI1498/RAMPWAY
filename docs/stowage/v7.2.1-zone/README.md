# Rampway V7.2.1 · 구역별 가변 차선

Java 21 순수 stowage 모듈을 실행하는 독립 패키지다. 서버, DB, 프런트엔드 및 이전 빌드 파일은 포함하지 않는다. 압축 해제 후 JDK 21의 java와 javac가 PATH에 있는 PowerShell에서 실행한다.

```powershell
.\run-v721.ps1
```

같은 폴더의 run-v72.ps1로 새 실행 경로에 전 소스를 컴파일하고 원본 잠금 파일, FULL/Beam, V6.8.1, V7, V7.1, V7.2를 재검증한다. 이후 Demo, V721Audit, V721Tests, V721Summary를 실행한다. 새 폴더가 필요하므로 이전 결과 경로를 Output으로 지정하지 않는다. 캐시와 클래스는 실행할 때 생성된다. 원본 TSV의 줄바꿈을 변경하면 해시 검사에서 중단된다.

### 개별 재현

```powershell
.\run-v72.ps1 -Output .\previous
$cp = '.\previous\classes'
New-Item -ItemType Directory -Path .\zone
java -cp $cp com.project.rampway.stowage.Demo
java -cp $cp com.project.rampway.stowage.V721Audit fixture zone
java -Xmx1600m -cp $cp com.project.rampway.stowage.V721Tests fixture previous zone
java -Xmx1200m -cp $cp com.project.rampway.stowage.V721Summary zone
```

V7.2 재실행 없이 소스 컴파일과 원본 확인만 할 수도 있다.

```powershell
$files = Get-ChildItem src -Recurse -File -Filter *.java
javac --release 21 -encoding UTF-8 -d clean-classes $files.FullName
java -cp clean-classes com.project.rampway.stowage.V711Archive fixture
```

### 소스와 결과 읽기

- 본체는 src/main/java/com/project/rampway/stowage, 테스트는 src/test/java/com/project/rampway/stowage 아래에 있다. 신규 본체는 ZonePlan, AdaptiveZones, ZoneReplay다. 신규 시험은 V721Boundary, V721Audit, V721Tests, V721Summary다.
- fixture 폴더는 V7.1.1의 원본 잠금과 비교용 메타데이터다. layout-config.json은 기존 설정, zone-config.json은 이번 추가 설정이다. scripts/legacy의 스크립트는 기존 프로젝트용 참고본이다.
- 전체 ZIP의 results/test-results.md에 상세 해석이 있다. 소스 ZIP은 결과를 제외한다. strategy-summary.csv에서 dimension=ALL이 전체다. balance-comparison.csv에서 mode=BLIND, selected=true가 기본 채택 결과다.
- legacy-proof.csv와 zone-proof.csv는 계획의 실제 구역 구조에 따라 나뉜다. 전략 이름이 ZONE이어도 전장 배치로 복귀하면 legacy-proof에 있다. derivedHash는 새 계획 식별자다. 원본 증거 해시와 비교하지 않는다.
- 좌표 단위 mm, 질량 kg, G는 m, Mx/Mz는 kg·m다. signed Mx는 우측 양수, signed Mz는 선미 양수다. leftKg와 bowKg는 중심선 X=0 및 기준점 Z=28,100에서 정확히 반으로 나눈다.
- GEOMETRIC_ACCESS_ONLY는 가상 입구에서 이동하는 고정 방향 직사각형의 연속 기하 검사를 의미한다. 실제 조향·회전·램프 및 선박 안전 승인을 뜻하지 않는다.

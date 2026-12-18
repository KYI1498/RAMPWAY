# Rampway V7.2 · Java 21

순수 배치 엔진 전체와 해당 Java 테스트 코드, V7.1.1 고정 입력 및 실행 결과를 포함한다. Spring 서버·DB·프런트엔드와 빌드 캐시는 포함하지 않는다.

- src/main/java와 src/test/java에 stowage 모듈의 전체 Java 파일 97개가 있다.
- fixture/normal-lock.tsv는 원본 바이트를 유지해야 한다. git 사용 시 줄바꿈 자동 변환을 끈다.
- results/test-results.md는 상세 보고서다. results/strategy-summary.csv에서 dimension=ALL로 전체 결과를 확인한다.
- 결과를 재현하려면 ZIP을 풀고 JDK 21의 java, javac가 PATH에 있는 PowerShell에서 아래 명령을 실행한다. 소스 전용 ZIP은 results 폴더 대신 재현 명령으로 결과를 생성한다.

```powershell
.\run-v72.ps1
```

새 실행 폴더를 만들고 전체 컴파일, 잠금 확인, 기존 두 전략 실행, V681Experiment, V7Tests, V71Tests, V72Tests, V72Summary 순으로 처리한다. 과거 프로젝트 경로가 필요한 이전 버전 스크립트는 scripts/legacy에 참고용으로 보존했다. 루트의 V7.2 스크립트는 이 ZIP만으로 실행할 수 있다.

개별 명령 예시

```powershell
$files = Get-ChildItem src -Recurse -File -Filter *.java
javac --release 21 -encoding UTF-8 -d classes $files.FullName
java -cp classes com.project.rampway.stowage.V711Archive fixture
java -Xmx1600m -cp classes com.project.rampway.stowage.V72Inputs fixture cache
New-Item -ItemType Directory -Path trial
java -Xmx1600m -cp classes com.project.rampway.stowage.V72Tests fixture cache trial
java -cp classes com.project.rampway.stowage.V72Summary trial
```

V72Inputs의 캐시는 이 버전의 신규 배치 정답을 포함하지 않는다. 이전 FULL과 Beam이 해당 시점에 산출한 결과다. WARM을 BLIND에 섞지 않는다. 좌표와 치수는 mm, 질량은 kg, G는 m, 모멘트는 kg·m다. 고정 비교의 before/after 순서는 x|y|z|yaw|lane|laneWidth|width|length다.

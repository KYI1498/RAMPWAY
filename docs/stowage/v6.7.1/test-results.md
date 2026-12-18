# V6.7.1 — 케이싱 7m / 외벽 600mm 결과

## 변경과 적용 범위

V6.7의 RecoveryPlanner 탐색 순서·수용/동일 집합 분리·누적 엔진 호출 예산·유효 incumbent 보존은 유지했다. V671Layout에 기본 7,000mm 케이싱, OPEN 및 5,000mm 비교 모델과 600mm 정책을 정의했다. DeckGeometry, CasingPlanner와 RecoveryPlanner 운영 경로는 OPEN을 포함해 차량 간격과 외벽 간격이 각각 600mm 미만이면 예외로 거부한다. DeckObstacle은 케이싱 측면/후면 600mm 및 계단 입구 1,000mm를 계속 강제하며 입력된 소방설비·지정 통로에는 1,000mm를 강제한다. 미확인 시설은 생성하지 않는다. 높이 구역은 추가하지 않았고 기존 전체 갑판 높이 검증은 유지한다.

과거 V6.3~V6.5와의 데이터 재현을 위해 기하를 전달하지 않는 StowageEngine/DynamicPlanner/PlacementValidator의 오래된 API는 남아 있다. 이 역사적 API는 V6.7.1 운영 정책의 진입점이 아니다. 운영에는 V671Layout과 RecoveryPlanner 또는 CasingPlanner 및 geometry를 함께 사용해야 한다. 기존 애플리케이션 호출을 자동 전환하거나 Spring/DB와 연동하지 않았다.

기존 시드의 차량 입력·그룹 정책·물리 갑판 조건을 확인하고 최신 외벽과 장애물에 다시 결합해 독립 검증한다. 잘못된 좌표는 버리고, 유효한 차선 기하만으로 시도하는 repair도 엔진 호출로 집계한다. 300mm 이전 배치는 새로운 600mm 갑판으로 다시 검증한다. 이미 선적된 차량이 새 정책을 위반할 때 next는 차량을 옮기거나 삭제하지 않고 `INCOMPATIBLE_FIXED_LAYOUT`으로 적용을 차단한다.

## 기하 및 면적

갑판은 폭 12,175mm, 길이 38,670mm, 이동구역 0~6,000mm로 유지했다. 중심 목표는 X=0/Z=22,335mm, 기준 중량은 175,277kg이다. 이전 코드와 같이 벽 간격을 좌우뿐 아니라 이동구역 경계와 선미에도 적용하므로 차량 footprint 가능 범위는 X=-5,487.5~5,487.5mm, Z=6,600~38,070mm이다. 이동구역 경계는 물리 외벽이라는 의미가 아니라 기존 전후 여유 정책이다.

7m 케이싱 물리 영역은 X=-800~800, Z=31,370~38,370mm, 금지 영역은 X=-1,400~1,400, Z=30,370~38,670mm이며 면적은 각각 11.2/23.24m²다. 구조물 끝과 갑판 끝의 300mm는 구조물 설치 좌표이며 차량 외벽 간격이 아니다. 명목 적재 면적 397.75725m², 케이싱 제외 명목 면적 374.51725m²다. 벽 여유와 장애물 금지 영역의 중첩을 한 번만 차감한 허용 기하 면적은 OPEN 345.38325, 5m 329.42325, 7m 323.82325m²다. 실제 차량 바닥 면적 합은 각 시험 행에 별도 기록했다.

## 동일 외벽 600mm에서 확인된 적재 대수

PDF_REFERENCE, cap 1.0, AUTO, 시드 없는 450 / 1,000 / 3,000 / 10,000 누적 엔진 호출의 결과다. 각 예산에서 탐색 공간을 먼저 소진하면 실제 호출 횟수는 예산보다 작다.

| 시나리오 | OPEN | 케이싱 5m | 케이싱 7m |
|---|---|---|---|
| 소형 36대 입력 | 35 / 35 / 35 / 35 | 34 / 34 / 34 / 34 | 33 / 33 / 33 / 33 |
| 중형 31대 입력 | 20 / 20 / 20 / 20 | 18 / 18 / 18 / 18 | 18 / 18 / 18 / 18 |
| 대형 21대 입력 | 20 / 20 / 20 / 20 | 18 / 18 / 18 / 18 | 18 / 18 / 18 / 18 |
| DEMAND_0 | 25 / 25 / 25 / 25 | 22 / 23 / 23 / 23 | 21 / 22 / 22 / 22 |
| DEMAND_1 | 23 / 23 / 23 / 23 | 20 / 20 / 22 / 22 | 20 / 20 / 21 / 21 |
| DEMAND_2 | 16 / 16 / 16 / 16 | 16 / 16 / 16 / 16 | 16 / 16 / 16 / 16 |

예산 10,000 설정 시 소형 입력은 5,733회, 중형은 477회, 대형은 4,302회에 탐색을 소진했다. V6.7 외벽 300mm, 10,000 설정의 중형 OPEN/5m는 30/28대였다. 새 결과의 감소는 새 외벽/차선 조건과 탐색 결과가 함께 바뀐 것이므로 단일 원인의 인과효과나 전역 최대치를 주장하지 않는다. 이론 검산에 맞게 소형차 외측 4열 × 7대와 중앙 5대의 33대 배치를 직접 구성해 독립 검증했다. 중형차 5열은 폭 11,575mm로 허용 폭 10,975mm보다 크다.

예를 들어 DEMAND_0 7m·10,000 호출 결과는 22대, E 최대 0.248651, Ew 최대 0.023570, 최대 절대 Mx 4,301.895kg·m 및 Mz 67,481.043kg·m다. 이 행의 누적 탐색시간은 493.559ms이며 측정 환경/JVM 부하에 따라 달라진다. 다른 차량 집합의 균형 점수를 직접 우열 비교하지 않는다. 기항지별 중량·중심·E/Ew·모멘트 및 최악 구간은 CSV에 기록했다.

## 검증 결과와 한계

- 실제 수용 및 고정 집합 최종 결과 240건 모두 PlacementValidator 통과. 별도의 Python 검사기로 좌표 4,350건과 출항 구간 690건을 다시 계산해 외벽·높이·장애물·차량 간격·하선 순서·중량·E/Ew 및 모멘트와 면적을 확인했다.
- 예산 시험 288행. 모든 동일 조건의 이어진 예산 단계에서 적재 대수가 감소하지 않았고 같은 차량 집합의 해당 목적값이 악화하지 않았다. 서로 다른 차량 집합은 점수만으로 비교하지 않는다. 재개와 단일 1,000회 실행의 좌표·호출 카운터가 6조건에서 동일했다.
- OPEN/5m/7m 간 시드 36건 중 24건 수용, 12건은 새 장애물 제약으로 거부했다. 7m 후보를 OPEN에 가져간 12건은 모두 재검증해 적재 대수를 보존했다. 시드 생성에 사용된 이전 10,000 예산의 비용은 시드 실험 시간에 포함되지 않는다.
- V6.5/V6.7의 FIXED9 입력은 두 프로필·세 모델·두 목적 12건 모두 9대 전체를 유지하고 검증했다. 수용 후 별도 고정 집합 시험 72건도 ID를 유지했다. 기항지 시험은 잔류 차량 좌표 및 그룹 제한을 유지했다.
- 독립 제약 경계 52개 확인. 외벽·케이싱 측면·후면·차량 간격·격벽은 599/600/601mm, 계단 입구 999/1000/1001mm를 확인했다. 측면 및 외벽 설정 300/599mm, 입구 설정 999mm를 거부했다. 5m에서만 유효한 좌표와 300mm에서만 유효한 좌표의 시드가 새 조건에서 거부되는 것을 확인했다. 이동구역, 선미, 중량, 하선 순서, 고정 좌표, 기존 높이 초과도 거부했다.
- V6.3 V63Tests 57개 통과 및 기존 76행 일치, V6.4 256행·579개 확인 통과, V6.5 40실험·120행·200개 확인 및 1,632개 배치 일치(실행 시간 제외). V6.5 균형 공식 단위검증 35개 통과. 기존 V6.3 `V63Regression`의 LEGACY fixed9 균형 비교 실패는 V6.7에서도 존재했던 미해결 항목이다. 새 600mm 조건의 역사적 V6.6/V6.7 300mm 전용 시험은 운영 정책이 바뀌었으므로 그대로 성공할 수 없고, 과거 결과 파일을 보존해 역사적 비교에만 사용했다.

직선 차선 접근만 검증했다. 실제 차량 회전 경로, 외부 설비 위치, 신규 높이 구역, 선박 복원성 및 실선 운항 안전은 검증하거나 승인하지 않았다. 탐색 실패는 불가능의 증명이 아니며, 일부 폭 패턴·차선 수 제한이 남는다. 단계별 예산 시험은 승용 최대 입력과 DEMAND_0~2, 두 프로필, cap 1.0, AUTO에 적용했다. 그 외 입력은 450회, cap 0.8의 MIXED15는 네 전략과 두 목적을 비교했다.

## 파일 및 실행 방법

실제 구현: `V671Layout.java`, `DeckObstacle.java`, `DeckGeometry.java`, `CasingPlanner.java`, `RecoveryPlanner.java`. 테스트: `V671Experiment`, `V671Boundary`, `V671Fixed9`, `V671StopTest`, `V671Repeat`. 전체 stowage 소스와 테스트를 Java 21로 컴파일했다. PowerShell 재현 예:

```powershell
$src = Get-ChildItem backend/src/main/java/com/project/rampway/stowage/*.java | ForEach-Object FullName
$tests = Get-ChildItem backend/src/test/java/com/project/rampway/stowage/*.java | ForEach-Object FullName
javac -encoding UTF-8 -d <output-directory> $src $tests
java -cp <output-directory> com.project.rampway.stowage.V671Experiment <new-output-directory>
java -cp <output-directory> com.project.rampway.stowage.V671Boundary <boundary-output-file>
java -cp <output-directory> com.project.rampway.stowage.V671Fixed9 <fixed-output-file>
java -cp <output-directory> com.project.rampway.stowage.V671StopTest
java -cp <output-directory> com.project.rampway.stowage.V671Repeat
python <new-output-directory>/independent-check.py
```

CSV 원본에 경계행·명시적 외벽 정책·비교 파일을 추가하는 후처리와 이전 기준 병합은 별도 작업이다. `test-results.csv`, `search-budget-results.csv`, `clearance-validation.csv`, `placement-results.csv`, `lane-results.csv`, `leg-results.csv`, `fixed9-results.csv`, `layout-comparison.csv`, `layout-config.json` 및 실행 로그를 함께 확인한다. V6.7 파일은 수정하지 않았다.

프로젝트에 반영한 실제 소스로 재컴파일하고 전체 비교를 다시 실행했다. 요약 240행, 예산 288행, 차량 4,350행, 차선 935행, 구간 690행, 간격 23,084행이 실행 시간과 후처리 메타데이터를 제외하고 저장 결과와 일치했다.

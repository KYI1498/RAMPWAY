# Rampway V6.4 적응형 차량 배치 실험 결과

## 구현과 기존 동작

- `PlacementStrategy`: CAPACITY_FIRST, HYBRID, BALANCE_FIRST, AUTO를 추가했다.
- `DynamicPlanner`: 기존 기본 생성자와 동작을 보존하고, 같은 엔진에서 전략별로 사용하는 후보 생성 설정과 차선 패턴 평가 상한을 선택하는 생성자 및 평가 패턴 수를 추가했다. 기존은 탐욕식 차량 배치와 동적 차선 DFS, Z 지역 탐색이며 Beam Search가 아니다.
- `AdaptiveStowagePlanner`: 고정 입력을 중량 특성으로 분류하고 전략을 실행한다. AUTO는 선호 전략을 먼저 실행한 후 세 후보를 기존 비교기로 비교한다. 초기 비교 기준은 기존의 적재 대수, 최대/평균 통합 편차, 비승용차 중량가중 중심 거리, 하선 거리 순서다. 점수는 `Double.compare`의 정확한 순서, 중심 거리 비교는 1e-9를 사용하고 동점은 먼저 탐색된 후보를 유지한다.
- CAPACITY_FIRST는 기존 밀집 후보 설정만, BALANCE_FIRST는 앞뒤 위치 후보를 확장하는 설정만, HYBRID는 두 설정을 모두 탐색한다. HYBRID는 후보를 비교하지만 Pareto 전선 전체를 별도로 보존하지 않는다. 기존 탐욕식 차량별 평가에는 횡·종방향 가중치가 여전히 있다. 완성 계획의 비교는 모든 전략에 동일한 항해 구간별 hypot 공식이다.
- 유효한 기준 계획을 제공하면 현재 입력 차량의 ID·제원·중량·승하선 순번과 물리 갑판 설정을 대조하고 독립 검증 후 후보에 포함한다. 차선 패턴은 유효한 재구성을 허용한다. 기존 계획에서 거부된 차량이 있으면 입력 동등성을 증명할 수 없어 기준을 거부한다. `fixedSet=true`에서 전체 집합의 유효 계획을 찾지 못하면 거부 사유와 탐색 상한 도달 여부를 포함한 예외를 반환한다. 이는 전역 불가능의 증명이 아니다.
- 중간 기항지 `next`는 기존 위치와 차선, 그룹 정책을 검증한다. 미래 신규 수요를 예측하지 않는다. 기존 우선순위 타입은 보존하지만 기존 엔진이 `PriorityType`을 실제 수용 우선순위로 적용하지 않으므로 새 예약 우선 수용 정책을 구현했다고 볼 수 없다.

## 실제 검증

- V6.3 실행형 테스트: 57개 테스트 PASS, 76개 결과 행. V6.4 변경 전후 76행이 실행시간을 제외하고 모두 동일했다. V6.3 경계 검사 9개 PASS.
- V6.4: 64개 시나리오/프로필/상한 조합 × 4전략 = 256 결과 행, 579개 assertion PASS. 모든 행을 독립 검증하고 구간별 점수의 독립 재계산을 비교했다. 중간 기항지는 별도 24행 PASS. 고정 집합 및 기준 계획 보호, 다른 중량 입력의 기준 재사용 거부, 상한 1개 도달 표시, 빈 입력, 20%/50% 양쪽 경계, 손계산 모멘트 및 좌우 반사, 다른 구간의 축별 최대, 반복 재현성을 확인했다.
- V6.3의 기존 `V63Regression`은 기존 API에 기준 후보를 전달하지 않으므로 LEGACY 1 FAIL, PDF_REFERENCE 1 PASS가 그대로 남는다. 새 API에서 같은 유효 기준을 명시적으로 제공하면 각 전략이 기준보다 나쁜 결과를 반환하지 않았다. 기준이 없으면 기존 회귀가 자동으로 해결되는 것은 아니다.
- V6.3 차종·중량 fixture와 80/85/90/95/100% 회귀는 보존했다. 새 네 전략 비교는 80/100% 및 두 중량 프로필로 실행했다. 출처 PDF 원본은 확인하지 않았다.

## 전략별 비교 — PDF_REFERENCE, 중량 상한 100%

각 셀은 `적재 대수 / voyage_max`이다. 서로 적재 차량 ID가 다른 경우 점수만으로 알고리즘의 우열을 단정할 수 없다. 수용·거부 ID는 CSV에 기록했다.

| 시나리오 | CAPACITY_FIRST | HYBRID | BALANCE_FIRST | AUTO |
|---|---:|---:|---:|---:|
| MIXED15 | 9 / 0.24864 | 9 / 0.12348 | 9 / 0.12348 | 9 / 0.12348 |
| DEMAND_0 | 26 / 0.30355 | 26 / 0.30355 | 22 / 0.14385 | 26 / 0.30355 |
| DEMAND_1 | 23 / 0.49134 | 23 / 0.49134 | 21 / 0.11275 | 23 / 0.49134 |
| DEMAND_2 | 16 / 0.51711 | 16 / 0.35457 | 16 / 0.35457 | 16 / 0.35457 |
| DEMAND_3 | 11 / 0.71884 | 11 / 0.10077 | 11 / 0.10077 | 11 / 0.10077 |
| DEMAND_4 | 12 / 0.53433 | 12 / 0.13007 | 12 / 0.13007 | 12 / 0.13007 |
| DEMAND_5 | 12 / 0.52251 | 12 / 0.14445 | 12 / 0.14445 | 12 / 0.14445 |
| DEMAND_6 | 9 / 0.24864 | 9 / 0.12348 | 9 / 0.12348 | 9 / 0.12348 |

BALANCE_FIRST는 일부 혼합·승용차 입력에서 더 적은 차량을 수용했다. 고정 집합 모드에서는 차량을 임의로 뺀 결과를 성공으로 반환하지 않고 실패한다. AUTO는 기본적으로 발견된 후보 중 더 많은 차량을 우선한다. 중형차 20대와 25톤 차량 2대의 비승용 중량 비율은 70.93%로 BALANCE_FIRST가 선호됐지만, 실제 AUTO 선택은 더 많이 수용한 CAPACITY_FIRST였다. 따라서 단순 중량 비율은 탐색 순서에 쓰는 실험적 분류일 뿐 최종 선택의 충분한 예측 기준은 아니다.

## 동일 9대 — voyage_max

FIXED_SEARCH는 제공 기준 없이 새 탐색만 실행했다. FIXED_BASELINE은 사용자가 제공한 최신 좌표를 유효성 검사 후 후보에 포함했다. 입력마다 두 프로필의 비교는 따로 수행했다.

| 프로필 / 조건 | CAPACITY_FIRST | HYBRID | BALANCE_FIRST | AUTO |
|---|---:|---:|---:|---:|
| LEGACY / FIXED_SEARCH | 0.18657612 | 0.08790613 | 0.08790613 | 0.08790613 |
| LEGACY / FIXED_BASELINE | 0.07967775 | 0.07967775 | 0.07967775 | 0.07967775 |
| PDF_REFERENCE / FIXED_SEARCH | 0.24864731 | 0.07178279 | 0.07178279 | 0.07178279 |
| PDF_REFERENCE / FIXED_BASELINE | 0.23145545 | 0.07178279 | 0.07178279 | 0.07178279 |

LEGACY 최신 기준은 0.07967775, PDF_REFERENCE 최신 기준은 0.23145545이다. LEGACY에서 기준 없이 AUTO는 0.08790613으로 여전히 10.33% 나쁘며, 기준을 제공하면 0.07967775를 보존한다. PDF_REFERENCE는 기준 없이도 0.07178279를 찾았다. 기준 좌표는 테스트 데이터에만 있으며 운영 코드에 특정 ID나 좌표를 넣지 않았다.

## 가장 나쁜 구간 분석 — PDF_REFERENCE, AUTO, 100%

| 시나리오 | 하선 후 순번 | 잔류 대수 | W kg | Dx mm | Dz mm | Mx kg·m | Mz kg·m | E |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| DEMAND_0 | 3 | 6 | 9,058 | 92 | 4,952 | 832 | 44,859 | 0.30355 |
| DEMAND_1 | 3 | 5 | 7,460 | 22 | 8,026 | 163 | 59,873 | 0.49134 |
| DEMAND_2 | 2 | 8 | 83,147 | 2,158 | -6 | 179,466 | -530 | 0.35457 |

DEMAND_0과 DEMAND_1은 해당 구간에서 종방향 편차가 대부분을 차지한다. DEMAND_2는 횡방향 편차가 대부분이며 같은 편차라도 잔류 중량이 크기 때문에 횡모멘트가 크다. 각 구간의 차량 ID와 하선·신규 선적 ID는 `leg-results.csv`에 있다. E는 무차원 중심 편차이며 선체 기울기나 안전 위험률이 아니다.

## 실행시간과 한계

동일한 LEGACY 9대, 각 전략 3회 실행의 중앙값·최대값(ms):

```text
CAPACITY_FIRST repeats=3 median_ms=727.937 max_ms=1271.258
HYBRID repeats=3 median_ms=1973.514 max_ms=3146.598
BALANCE_FIRST repeats=3 median_ms=1112.579 max_ms=1164.150
AUTO repeats=3 median_ms=2649.476 max_ms=3032.415
```

측정 환경: openjdk version "21.0.12" 2026-07-21 LTS, Windows-11-10.0.26300-SP0. JVM 워밍업과 다른 동시 작업의 영향이 있어 절대 성능 보장은 아니다. 전략별 패턴 상한은 10,000개(기본 갑판 후보 포함), AUTO는 최대 세 번 실행한다. 이번 256행에서 상한 도달은 없었다. 시간 제한이나 전체 Pareto 집합, Beam Search, 미래 예약 전체 최적화는 구현하지 않았다. 차량 수 기준 절충을 허용하는 별도 운영 정책도 없다. 전략 후보는 검증 및 설정된 DFS 범위 내 휴리스틱 결과이며 전역 최적해가 아니다.

추가 입력 실험:

```text
passengers20_truck25t2 total_kg=109940 cargo_ratio=0.709296 max_vehicle_ratio=0.354648 preferred=BALANCE_FIRST selected=CAPACITY_FIRST placed=21 score=0.56667667
equal_weight_concentrated total_kg=10000 cargo_ratio=0.500000 max_vehicle_ratio=0.500000 preferred=BALANCE_FIRST selected=BALANCE_FIRST placed=3 score=0.00000000
equal_weight_spread total_kg=10000 cargo_ratio=0.500000 max_vehicle_ratio=0.250000 preferred=BALANCE_FIRST selected=BALANCE_FIRST placed=4 score=0.00000000
```

`test-results.csv`는 256행의 전략·수용 ID·균형·모멘트·시간을 기록한다. `leg-results.csv`에는 가상 출항 구간과 실제 중간 기항지 실행의 W, 중심, 편차, 모멘트 및 차량 ID가 포함된다. `stop-results.csv`는 기항지별 독립 검증 결과다. STOP 행만 실제 해당 시점 신규 입력을 포함하고, 나머지 행은 신규 입력 없는 하선 예측이다. 실제 항구 ID는 엔진 입력에 없어 N/A다. 탐색 상태 수는 실제 내부 상태 수가 아니라 평가한 차선 패턴 수다.

## API 사용 예시

```java
var planner = new AdaptiveStowagePlanner();
var outcome = planner.initial(deck, 0, vehicles, PlacementStrategy.AUTO, true, baseline);
var chosenPlan = outcome.plan();
var preferred = outcome.demand().preferred();
```

`baseline`이 없으면 `null`을 전달한다. `true`는 입력 차량 전체가 반드시 포함되는 고정 집합 모드다. `outcome.baselineUsed()`가 참이면 `selected()`는 `null`이며 전달한 기준 배치가 선택된 것이다. 수용량 비교에서는 고정 집합 인자를 `false`로 전달한다. 설정 가능한 `Config`의 패턴 상한은 시간 제한이 아니다.

## 실행 명령

Java 21, 프로젝트 루트 기준. Gradle 전체 테스트는 이전 V6.3 실행 때 사용자 Gradle 캐시 잠금 파일 접근 거부로 실행하지 못했으며 이번에는 NOT_RUN이다. 아래 독립 테스트는 실제 javac/java로 실행했다.

```powershell
New-Item -ItemType Directory -Force build/v64, docs/stowage/v6.4 | Out-Null
javac -encoding UTF-8 -d build/v64 backend/src/main/java/com/project/rampway/stowage/*.java backend/src/test/java/com/project/rampway/stowage/V*.java
java -Xmx1g -cp build/v64 com.project.rampway.stowage.V63Tests docs/stowage/v6.4/v63-after.csv
java -Xmx1g -cp build/v64 com.project.rampway.stowage.V63Boundary
java -Xmx1g -cp build/v64 com.project.rampway.stowage.V64Tests docs/stowage/v6.4
java -Xmx1g -cp build/v64 com.project.rampway.stowage.V64Formula
java -Xmx1g -cp build/v64 com.project.rampway.stowage.V64Stops docs/stowage/v6.4/stop-results.csv docs/stowage/v6.4/stop-leg-results.csv
java -Xmx1g -cp build/v64 com.project.rampway.stowage.V64Extra docs/stowage/v6.4/extra-results.txt
java -Xmx1g -cp build/v64 com.project.rampway.stowage.V64Repeat docs/stowage/v6.4/repeat-results.txt
```

V64Stops의 구간별 결과는 별도 CSV로 생성되며 제출본의 `leg-results.csv`에도 합쳐져 있다. 테스트에서 모든 목적지 exit=4인 별도 혼합 변형, 85/90/95%의 네 전략 추가 비교는 NOT_RUN이다.

본 모델은 정적 차선 및 차량 중량 분포 시뮬레이션이다. 실제 복원성, 연료·평형수, 축/갑판·램프 하중 및 차량 이동·회전 경로는 검증하지 않았으므로 실제 선적 승인에 사용할 수 없다.

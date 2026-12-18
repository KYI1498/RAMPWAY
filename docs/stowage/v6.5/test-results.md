# Rampway V6.5 잔류 중량 반영 균형 평가

## 구현 범위

- `MassWeightedBalanceEvaluator`: 기존 E와 별개로 각 구간의 `Ew = hypot(Mx / (Wref × B/2), Mz / (Wref × Lp/2))`를 계산한다. 모멘트와 정규화 길이는 kg·m와 m로 맞춘다. Wref는 API에 명시적으로 입력하며, cap_kg는 기존 허용 중량 검증에만 사용한다. 기존 `BalanceEvaluator` 및 V6.4 전략 기본값은 변경하지 않았다.
- `BalanceObjective` 및 `SameSetBalanceOptimizer`: `CENTER_OFFSET`, `MASS_WEIGHTED_MOMENT`를 명시적으로 선택한다. 전체 차량 제원/중량/목적지, 갑판 및 제약을 검증한 기준 계획을 보존하고, 기존 V6.4 탐색기의 완성된 후보 중 같은 차량 집합만 비교한다. 새 모드는 `max Ew → mean Ew → max E → mean E → 기존 보조 기준` 순서다. 부분 배치에 Ew를 적용해 차량을 제외하지 않는다.
- `PlanRefiner`: 기존 동작은 그대로 두고, 검증된 동일 집합의 Z 위치 지역 탐색에서 비교식을 주입할 수 있게 했다. 완성 후보를 먼저 비교한 뒤 선택한 후보 1개만 추가 탐색한다. 이번 실험은 500mm 간격·최대 2회, 차선 후보 10,000개/전략을 사용했다. 클래스 기본 설정인 250mm·5회와 구별한다.
- 실제 출항 순번을 전달하는 평가 API는 중간의 빈 출항도 평균에 0으로 포함한다. 최초 계획의 간편 API는 첫 출항과 중간 하선 순번을 포함하고 마지막 전체 하선 후 정박은 제외한다. 실제 미래 신규 선적은 주어진 구간에 실린 차량만 반영하며 별도 예측을 하지 않는다. 빈 상태 중심 좌표는 미정(NaN)으로 표현하되 비교용 E/Ew와 모멘트는 0이다.

## 첫 단계: V6.4 좌표 변경 없는 CSV 재평가

- 원본 요약 256행을 `(scenario, profile, cap_ratio, requested_strategy)`와 구간의 `strategy`로 조인했다. 736개 구간이 256행에 대응하고, 나머지 24개는 별도 실제 중간 기항지 행이다. 구간 총 760행, 중복·누락 0. 별도 STOP 행은 요약 행이 없어 구간 파일에서만 보고한다.
- 256행 중 기존 E의 최악 구간과 Ew의 최악 구간이 달라진 행은 68개다. 같은 시나리오·프로필·상한·수용 ID 집합 내에서 동점(1e-9 이내)을 뺀 전략 쌍 90개 중 24개에서 max E와 max Ew 기준의 순서가 반전됐다(8개 조건). 이는 배치를 바꾼 결과가 아니라 **기존 후보의 평가 기준만 바뀐 결과**다.
- 재평가 CSV에는 기존 검증 상태를 원본 그대로 보존하지만, 좌표를 복원하거나 독립 검증을 다시 수행한 것이 아니므로 `replay_validation=CSV_ONLY`로 표시했다. 반올림된 구간 모멘트로 재평가하며 `E × W/Wref`와 차이는 1e-7 이내에서 검증했다. 사용자 제공 6개 검산 fixture PASS.

| 시나리오 | 출항 순번 | W kg | E | Ew | Mx kg·m | Mz kg·m |
|---|---:|---:|---:|---:|---:|---:|
| DEMAND_1 | 0 | 46,450 | 0.110115 | 0.029182 | 30,797 | -12,307 |
| DEMAND_1 | 1 | 28,410 | 0.248170 | 0.040225 | -1,043 | 115,136 |
| DEMAND_1 | 2 | 17,935 | 0.266084 | 0.027227 | -234 | 77,952 |
| DEMAND_1 | 3 | 7,460 | 0.491343 | 0.020912 | 163 | 59,873 |
| DEMAND_2 | 0 | 98,895 | 0.232735 | 0.131314 | 139,617 | -31,581 |
| DEMAND_2 | 1 | 91,021 | 0.286251 | 0.148650 | 158,304 | 26,383 |
| DEMAND_2 | 2 | 83,147 | 0.354566 | 0.168197 | 179,466 | -530 |
| DEMAND_2 | 3 | 39,231 | 0.095682 | 0.021416 | 22,503 | 10,656 |

PDF_REFERENCE 100%의 DEMAND_1은 최악 구간이 E 기준 3번에서 Ew 기준 1번으로 달라졌고, DEMAND_2는 두 기준 모두 2번이다. E에서 Ew로 숫자가 바뀐 것을 물리적 배치 개선률로 표현하지 않는다.

## 두 번째 단계: 같은 차량 집합 실제 재탐색

V6.4 AUTO 계획을 실제 재실행해 수용 ID와 E가 저장된 원본과 맞는지 확인한 다음 그 수용 차량 집합만 고정했다. LEGACY/PDF_REFERENCE, 상한 80%·100%, MIXED15·DEMAND_0~6·FIXED_SEARCH·FIXED_BASELINE 총 40조건에서 기준, CENTER_OFFSET, MASS_WEIGHTED_MOMENT를 비교했다. 120행 모두 독립 배치 검증 PASS, 200개 assertion PASS. 두 번 실행한 120행의 결과 및 1,632개 차량 좌표는 실행시간을 제외하고 완전히 일치했다.

새 목표는 40조건 중 26조건에서 max Ew를 낮췄고 14조건은 같았으며 나빠진 조건은 없었다(1e-10 기준). 단, 16조건에서 기존 max E가 증가했다. 이는 고정 집합·동일 Ew 공식의 비교이며, 다른 지표의 악화가 없었다는 의미가 아니다.

PDF_REFERENCE, 상한 100%; 화살표는 같은 차량 집합의 **V6.4 기준 → 새 모드**. 개선율은 `(기준 max Ew - 새 max Ew) / 기준 max Ew`이다.

| 시나리오 | 대수 | max Ew | Ew 개선율 | max E | 최대 절대 Mx kg·m | 최대 절대 Mz kg·m |
|---|---:|---:|---:|---:|---:|---:|
| MIXED15 | 9 | 0.081395 → 0.034420 | 57.71% | 0.12348 → 0.07626 | 86,849 → 34,207 | 51,036 → 84,639 |
| DEMAND_0 | 26 | 0.020676 → 0.020676 | 0.00% | 0.30355 → 0.30355 | 22,061 → 22,061 | 49,360 → 49,360 |
| DEMAND_1 | 23 | 0.040225 → 0.039350 | 2.18% | 0.49134 → 0.47078 | 30,797 → 30,797 | 115,136 → 112,630 |
| DEMAND_2 | 16 | 0.168197 → 0.114788 | 31.75% | 0.35457 → 0.51285 | 179,466 → 83,091 | 31,581 → 325,354 |
| DEMAND_3 | 11 | 0.026243 → 0.010667 | 59.35% | 0.10077 → 0.71884 | 25,385 → 1,919 | 31,714 → 30,542 |
| FIXED_SEARCH | 9 | 0.046559 → 0.034420 | 26.07% | 0.07178 → 0.07626 | 34,207 → 34,207 | 133,121 → 84,639 |

특히 DEMAND_2는 16대가 동일한 상태에서 max Ew는 0.16820→0.11479로 줄었지만 max E는 0.35457→0.51285로 증가했고, 최대 절대 종모멘트는 31,581→325,354kg·m로 증가했다. DEMAND_3도 max E가 크게 증가했다. 따라서 새 지표 하나만으로 배치를 좋다고 확정해서는 안 된다. CENTER_OFFSET과 양 지표의 평균값, 모든 구간별 성분 및 차량 좌표는 CSV에 별도 기록했다.

## 회귀·경계 검증

- V6.3: 57개 실행형 테스트, 76개 결과 행 PASS. V6.4: 256행·579개 assertion PASS. 두 버전 모두 이전 저장 결과와 실행시간을 제외하고 동일했다. V6.3 기존 `V63Regression`의 LEGACY 기준 후보 미제공 성능 회귀 1건은 여전히 FAIL이며, PDF_REFERENCE 1건은 PASS다. 기존 기본값을 바꾸지 않았기 때문이다.
- 소형 35/36→35, 중형 30/31→30, 대형 20/21→20: 두 중량 프로필과 CAPACITY_FIRST/AUTO에서 수용 집합을 고정하고 새 모드로 최적화한 24검사 PASS.
- 독립 정적 경계 검사 9개 PASS. 기항지 0~2, 두 중량 프로필·네 전략의 실제 재실행 24건에서 잔류 위치·차선 고정과 독립 검증이 통과했고, Ew 및 활성 ID가 원본 재평가와 일치했다. 하선 후 신규 수요 전체를 사전에 예측하거나 기존 차량을 이동시키지 않았다.
- 수식 35개 assertion PASS: 목표/빈 상태, 1t·30t 동일 편차, 100t×2m 대 5t×8m, cap과 고정 Wref, W=Wref, 반사/상쇄, mm→m, 서로 다른 최악 축 구간, 중간 빈 출항, 마지막 정박 제외, 잘못된 Wref·좌표. 입력 변경·기준 갑판 불일치·재현성 보호 검사 PASS.

## 실행시간과 제한

두 차례 실행, 40조건의 각 쌍 중앙값의 중앙값 및 전체 단일 실행 최대값(ms):

| 목표 | 두 실행 중앙값의 조건별 중앙값 | 단일 실행 최대 |
|---|---:|---:|
| CENTER_OFFSET | 2784.2 | 7467.8 |
| MASS_WEIGHTED_MOMENT | 2758.1 | 6037.4 |

환경: openjdk version "21.0.12" 2026-07-21 LTS, Windows-11-10.0.26300-SP0. 기준 계획 생성과 신규 최적화는 각각 따로 측정했다. 실행은 JVM 워밍업과 동시 작업의 영향을 받으며 절대 성능을 보장하지 않는다. 패턴 상한 도달은 0건. 시간 제한 및 전역 최적해 보장은 없고, 기존 탐색의 후보 밖으로 새로운 차선 교환·2D 이동을 추가하지 않았다. Pareto 전선 전체도 보존하지 않는다. 새 목표는 실험용 별도 API이며 기존 전략의 기본 평가식을 바꾸지 않았다.

V6.4 원본 결과의 85/90/95% 수용 회귀는 실행했으나 새 최적화의 추가 비교는 80/100%만 실행했다. 전체 Gradle/Spring 테스트는 이번에 NOT_RUN이다. 원본 PDF는 읽지 않았으며 기존 fixture를 사용했다. 실제 선박의 복원성, 경사·트림, 선체 질량·부력, 축/갑판/램프 하중, 실제 주행·회전 경로는 검증되지 않았으므로 E/Ew를 실제 선적 승인이나 안전 허용치로 사용할 수 없다.

## 실행 방법

Java 21, 프로젝트 루트 기준:

```powershell
New-Item -ItemType Directory -Force build/v65, docs/stowage/v6.5 | Out-Null
javac -encoding UTF-8 -d build/v65 backend/src/main/java/com/project/rampway/stowage/*.java backend/src/test/java/com/project/rampway/stowage/V*.java
java -cp build/v65 com.project.rampway.stowage.V65Replay docs/stowage/v6.4/test-results.csv docs/stowage/v6.4/leg-results.csv docs/stowage/v6.5 175277 12175 32670
java -cp build/v65 com.project.rampway.stowage.V65ReplayCheck docs/stowage/v6.5/replay-results.csv
java -cp build/v65 com.project.rampway.stowage.V65Formula
java -Xmx1g -cp build/v65 com.project.rampway.stowage.V65Experiment docs/stowage/v6.5 docs/stowage/v6.4/test-results.csv
java -Xmx1g -cp build/v65 com.project.rampway.stowage.V65Guard
java -Xmx1g -cp build/v65 com.project.rampway.stowage.V65Capacity docs/stowage/v6.5/capacity-results.csv
java -Xmx1g -cp build/v65 com.project.rampway.stowage.V65Stops docs/stowage/v6.5/stop-results.csv docs/stowage/v6.5/stop-leg-results.csv docs/stowage/v6.5/replay-leg-results.csv
```

`replay-results.csv`/`replay-leg-results.csv`는 좌표를 바꾸지 않은 CSV 계산, `test-results.csv`/`leg-results.csv`는 엔진을 실제 재실행한 결과다. `placements.csv`에는 재실행한 차량별 위치가 있다. 고정 차량 집합 실험에서 `input_count`는 기준이 수용한 수이며 원래 요청 대수·거절 사유는 `original_*` 열에 보존한다.

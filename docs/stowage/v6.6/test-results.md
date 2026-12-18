# Rampway V6.6 중앙 케이싱·방향별 간격 검증

## 구현 및 전제

- `DeckObstacle`은 물리 사각형과 각 면의 간격을 분리한다. 이번 fixture는 좌우 600mm, 선미(+Z) 600mm, 계단 입구로 가정한 선수(-Z) 1,000mm를 확장한 뒤 적재 구역으로 자른다. 사방 1,000mm 일괄 확장은 사용하지 않는다. 내부 격벽은 생성하지 않는다.
- `DeckGeometry`는 차선 중심과 구조물 목록, 중복 제거된 금지 영역 면적 및 실제 차량 폭 기준의 직선 접근 가능 끝점을 계산한다. 겹치는 구조물의 금지 면적은 합집합으로 산출한다. `StowageEngine`과 `PlacementValidator`에 선택적 기하 입력을 추가했으며 기존 API는 OPEN 그대로다.
- `CasingPlanner`는 실제 폭에 따른 유효 Z 경계, 대칭·비대칭 차선 간격, 좌우 벽 여유 배분을 제한 탐색한다. V6.4 엔진의 후보 설정과 V6.5 E/Ew 평가를 재사용한다. AUTO는 기존 중량 비율 분류에 따라 엔진 후보 순서를 정하지만 V6.4의 무장애물 전체 탐색과 동일한 탐색 결과를 보장하지 않는다. 장애물 적용은 새 `CasingPlanner`/기하 입력 API를 호출해야 하며 기존 `AdaptiveStowagePlanner`가 자동으로 장애물을 읽는 것은 아니다.
- 계단 입구 폭·위치가 확인되지 않아 선수쪽 면 전체를 입구로 가정한다. 차량과 확장 사각형의 경계 접촉은 허용하고 1mm 침범은 거부한다. 금지 영역을 지나는 직선 차선의 뒤쪽도 보수적으로 제외한다. 이는 실제 주행·회전·보행 경로를 검증한 것이 아니며 `STRAIGHT_LANE_ONLY`로 표시한다. 복수 장애물의 후방에서 별도 접근 가능한 다중 구간 탐색은 지원하지 않는다.
- 외벽 300mm가 기본이며 600mm는 별도 시나리오다. 기존 코드에 맞춰 선수 이동 구역 경계와 선미 벽 양쪽에 wall 값을 적용했다. 이동 구역 경계가 실제 물리 외벽과 같은 정책인지 확인된 것은 아니다.

## 형상 검산

물리 케이싱은 X=-800~800mm, 선미 끝 Z=38,370mm다. no-parking X=-1,400~1,400mm이며 Z 상한은 갑판 끝에서 잘린다. 차량 간/측면/후면 600mm, 입구 1,000mm다.

| 배치 | 케이싱 길이 mm | 금지 Z mm | 명목 금지 면적 m² | 남은 명목 면적 m² |
|---|---:|---:|---:|---:|
| OPEN | 0 | — | 0 | 397.75725 |
| CASING_L3000 | 3000 | 34370~38670 | 12.04 | 385.71725 |
| CASING_L5000 | 5000 | 32370~38670 | 17.64 | 380.11725 |
| CASING_L7000 | 7000 | 30370~38670 | 23.24 | 374.51725 |

명목 면적은 벽 여유·간격을 제외한 실사용 면적이 아니다. 출력의 gross/net 바닥 면적 비율은 각각 명목 전체/금지 영역 차감 면적을 분모로 하며, 차량 간격을 포함한 점유율이 아니다. 벽 600mm에서도 명목 면적은 같다.

## 검증 범위와 결과

- 실제 프로젝트의 기존 OPEN 동작: V6.3 76행, V6.4 256행, V6.5 120행이 수정 전 저장 결과와 실행시간을 제외하고 모두 일치했다. V6.5 차량별 좌표 1,632행도 일치했다. V6.5 수식 35개 assertion PASS, 기존 경계 검사 9개 PASS. 기존에 알려진 V6.3 LEGACY 기준 후보 미제공 회귀는 그대로 남는다.
- 장애물 기하 검사 55개 PASS. 측면 600/599mm, 입구 1000/999mm 및 입구 앞 600mm, 외벽 300/299·600/599mm, 서로 다른 차량 폭, 충돌, 중복 ID, 금지 영역 합집합, 접근 차단, 고정 차량 보존 및 하선 후 그룹 한도 복원을 검사했다. 후면 600/599mm는 갑판 중간의 별도 사각형으로 순수 간격을 검사했고, 그 뒤의 직선 접근은 별도로 거부했다.
- 개정본의 5차선 소형차 34대 기하 후보를 독립 검증했다. 기존 등간격 인접 차선은 2.5mm 침범하며, 가상 후보 중심 ±2197.5mm는 경계에 정확히 접한다. 특정 위치를 생산 코드에 강제하지 않았다.
- 실제 매트릭스 736행(수용 비교 704 + 해당 OPEN 수용 집합 고정 비교 32). 독립 검증된 결과 730행, 한도 내 고정 집합 미발견 6행. 검증된 행 가운데 698행은 탐색 한도에 도달한 `BEST_SO_FAR`, 32행은 한도 미도달 `PASS`다. 차량 좌표에서 2,334개 구간과 요약의 W/E/Ew/Mx/Mz를 별도로 재계산해 일치했다.
- 추가로 V6.5가 실제 수용한 FIXED_V65 16행 중 13행의 같은 ID 집합을 검증했고 3행은 `SEARCH_LIMIT`이다. 네 전략과 두 평가 목표의 추가 비교 64행을 실행했다. 네 배치의 동일 입력 반복 시 차선·좌표·탐색 수가 재현됐다.

## 승용차 수용 비교

PDF_REFERENCE, 100% 상한, AUTO, 각 차종의 용량+1 입력. LEGACY도 동일 차종 제원으로 실행했다. 모두 제한된 탐색에서 찾은 수이며 전역 최댓값을 증명하지 않는다.

| 외벽 mm | 배치 | 소형 36대 입력 | 중형 31대 입력 | 대형 21대 입력 |
|---:|---|---:|---:|---:|
| 300 | OPEN | 35 | 30 | 20 |
| 300 | CASING_L3000 | 34 | 29 | 18 |
| 300 | CASING_L5000 | 34 | 28 | 18 |
| 300 | CASING_L7000 | 33 | 28 | 18 |
| 600 | OPEN | 35 | 20 | 20 |
| 600 | CASING_L3000 | 34 | 20 | 18 |
| 600 | CASING_L5000 | 34 | 18 | 18 |
| 600 | CASING_L7000 | 33 | 18 | 18 |

외벽 600mm에서 중형차는 폭 기준으로 네 차선까지 가능하며, 기존 경계 계산에서 선수 쪽과 선미 쪽 각각 600mm를 적용하면 한 차선에 5대가 들어가므로 OPEN에서 20대를 찾았다.

## V6.5가 수용한 동일 차량 집합 비교

PDF_REFERENCE·상한 100%·외벽 300mm. FIXED_V65는 V6.5의 MASS_WEIGHTED_MOMENT 배치를 CSV 좌표로 복원한 뒤 독립 검증하고, 동일 ID·제원·중량·목적지로 재탐색했다. 각 조건 3,000개 후보 한도다. `SEARCH_LIMIT`은 이 한도 안에서 완성 배치를 찾지 못했다는 뜻이며 수학적으로 배치가 불가능하다는 뜻이 아니다.

| 시나리오 | 배치 | 고정 대수 | max Ew | max E | 최대 절대 Mz kg·m | 탐색 상태 |
|---|---|---:|---:|---:|---:|---|
| MIXED15 | OPEN | 9 | 0.034420 | 0.076257 | 84,639 | BEST_SO_FAR |
| MIXED15 | CASING_L3000 | 9 | 0.106565 | 0.232180 | 299,347 | BEST_SO_FAR |
| MIXED15 | CASING_L5000 | 9 | 0.062833 | 0.132367 | 179,693 | BEST_SO_FAR |
| MIXED15 | CASING_L7000 | 9 | 0.027207 | 0.060277 | 42,623 | BEST_SO_FAR |
| DEMAND_1 | OPEN | 23 | 0.026354 | 0.619194 | 75,424 | BEST_SO_FAR |
| DEMAND_1 | CASING_L3000 | 23 | SEARCH_LIMIT | N/A | N/A | SEARCH_LIMIT |
| DEMAND_1 | CASING_L5000 | 23 | SEARCH_LIMIT | N/A | N/A | SEARCH_LIMIT |
| DEMAND_1 | CASING_L7000 | 23 | SEARCH_LIMIT | N/A | N/A | SEARCH_LIMIT |
| DEMAND_2 | OPEN | 16 | 0.114788 | 0.512850 | 325,354 | BEST_SO_FAR |
| DEMAND_2 | CASING_L3000 | 16 | 0.108084 | 0.482900 | 309,461 | BEST_SO_FAR |
| DEMAND_2 | CASING_L5000 | 16 | 0.081796 | 0.365451 | 234,195 | BEST_SO_FAR |
| DEMAND_2 | CASING_L7000 | 16 | 0.055508 | 0.248002 | 158,929 | BEST_SO_FAR |
| DEMAND_3 | OPEN | 11 | 0.010667 | 0.718839 | 30,542 | BEST_SO_FAR |
| DEMAND_3 | CASING_L3000 | 11 | 0.021580 | 0.070163 | 61,251 | BEST_SO_FAR |
| DEMAND_3 | CASING_L5000 | 11 | 0.009336 | 0.629118 | 26,445 | BEST_SO_FAR |
| DEMAND_3 | CASING_L7000 | 11 | 0.021580 | 0.070163 | 61,251 | BEST_SO_FAR |

DEMAND_1의 23대는 세 케이싱 조건에서 완성 배치를 찾지 못했다. 수용 차량을 제외해 성공으로 표기하지 않았다. DEMAND_2의 16대는 세 케이싱 조건에서 모두 찾았다. 해당 계획의 Ew 최악 구간 상세는 다음과 같다.

| 배치 | 순번 | 잔류 중량 kg | E | Ew | Mx kg·m | Mz kg·m |
|---|---:|---:|---:|---:|---:|---:|
| OPEN | 3 | 39,231 | 0.512850 | 0.114788 | 17,313 | 325,354 |
| CASING_L3000 | 3 | 39,231 | 0.482900 | 0.108084 | 80 | 309,461 |
| CASING_L5000 | 3 | 39,231 | 0.365451 | 0.081796 | 80 | 234,195 |
| CASING_L7000 | 3 | 39,231 | 0.248002 | 0.055508 | 80 | 158,929 |

### OPEN 후보 재사용 교차검증

케이싱에서 찾은 유효한 계획은 장애물을 제거한 OPEN에서도 유효하다. 9개 케이싱 계획을 같은 좌표로 OPEN에서 다시 독립 검증했으며, 그중 5개는 원래 한도 내 OPEN 탐색이 찾은 계획보다 낮은 Ew를 가졌다. 이를 OPEN 기준 후보로 다시 제공하면 OPEN에서도 같은 점수 이상을 확보한다. `open-dominance.csv`에 기존 OPEN, 케이싱 후보, 재사용 후 OPEN 및 더 좋은 알려진 OPEN 점수를 구분했다. **따라서 위 숫자만으로 케이싱이 본질적으로 균형을 개선한다고 결론 내릴 수 없다.**

## 수용 비교와 탐색 한계

ADMISSION 행은 같은 요청 집합이지만 layout별로 실제 수용 ID가 달라질 수 있다. 이때 점수 차이를 동일 차량 집합의 성능 개선으로 해석하면 안 된다. 제한된 OPEN 수용 탐색에서도 PDF_REFERENCE DEMAND_1은 18대로 V6.5의 23대보다 적게 찾았다. 서로 다른 탐색기·예산의 차이이므로 이를 구조물 효과로 간주하지 않는다. `same_vehicle_set=N/A`는 수용 비교에 고정 집합을 요구하지 않았다는 뜻이다. 같은 집합의 지표는 FIXED_SET 및 FIXED_V65에서 따로 확인한다.

일반 매트릭스와 전략 비교는 후보 평가 상한 450개/조건이며, FIXED_V65 및 OPEN 후보 재사용은 3,000개/조건이다. 모든 비교군은 각 실험 안에서 같은 상한을 사용한다. 후보의 내부 전체 조합이나 전역 최적해는 보장하지 않으며, 벽면 여유의 연속적인 모든 배분을 탐색하지 않는다. 시간 제한은 구현하지 않았다. 후보 목록의 차선 수는 최대 5, 폭 분류는 최대 8이다. 입구 위치·폭, 실제 ramp swept path, 계단/보행/소방 접근성, 선박 복원성 및 축·갑판·램프 하중은 검증하지 않았다.

두 차례 반복 시간(ms, JVM 워밍업 영향 포함):

```text
REPEAT layout=0 time_ms=788.153/123.027 candidates=450
REPEAT layout=3000 time_ms=293.315/111.961 candidates=450
REPEAT layout=5000 time_ms=41.805/78.947 candidates=450
REPEAT layout=7000 time_ms=50.167/29.982 candidates=450
PASS repeat layouts=4 with same plan, coordinates, candidate count and limit status
```

매트릭스 736행의 단일 실행시간 중앙값 15.15ms, 최대 994.29ms. 환경: openjdk version "21.0.12" 2026-07-21 LTS, Windows-11-10.0.26300-SP0. 실행 시간은 동시 작업과 JVM 상태에 따라 달라진다.

## 원본과 실행 식별

- Git HEAD: `119aaaf7c51e78dbe389175fda785ad55aac34d2`. HEAD 외 기존 사용자 미커밋 변경을 보존한 작업 트리에서 실행했다.
- V6.5 생산 Java snapshot SHA-256: `a3b93b5df570aa09a21721079011d64dd5fb253b1055847457b08155f1a1a9d1` (파일명 오름차순으로 파일명 UTF-8, NUL, 파일 바이트, NUL을 순서대로 해시).
- 기존 `V63Tests.java` fixture SHA-256: `defcbe806ad6349b6dddfd62add21abc659a747f3820f905460515e86baf95dc`.
- V6.5 `test-results.csv`: `306a4fb31765db2a907217357cc106d1de0d556eac007c365634ca01e2ada082`.
- V6.5 `leg-results.csv`: `6bdeb84c04edcdb9f98fb86acbaf58ea8b655d9b0e6b110d5be3ecef0844d018`.
- V6.5 `replay-results.csv`: `a0b0e74e4f887cdb53a516688ed0a57b09dbd3c3d3959d958d9dd5c5a78329d1`.
- 난수는 사용하지 않았으며 seed는 N/A다. 원본 V6.5 결과는 변경하지 않았다. PDF 원본이나 실제 선박 도면은 확인하지 않았다.

## 재실행

Java 21, 프로젝트 루트 기준. 아래는 이 작업에서 독립 실행형 테스트로 실제 사용한 명령 형식이다. 전체 Gradle/Spring 테스트는 NOT_RUN이다.

```powershell
New-Item -ItemType Directory -Force build/v66, docs/stowage/v6.6 | Out-Null
javac -encoding UTF-8 -d build/v66 backend/src/main/java/com/project/rampway/stowage/*.java backend/src/test/java/com/project/rampway/stowage/V*.java
java -cp build/v66 com.project.rampway.stowage.V66GeometryTest
java -Xmx768m -cp build/v66 com.project.rampway.stowage.V66Experiments docs/stowage/v6.6
java -cp build/v66 com.project.rampway.stowage.V66Enrich docs/stowage/v6.6 12175 32670 22335 175277
java -Xmx768m -cp build/v66 com.project.rampway.stowage.V66V65Fixed docs/stowage/v6.5/test-results.csv docs/stowage/v6.5/placements.csv docs/stowage/v6.6
java -Xmx768m -cp build/v66 com.project.rampway.stowage.V66OpenDominance docs/stowage/v6.6
java -Xmx512m -cp build/v66 com.project.rampway.stowage.V66Strategies docs/stowage/v6.6/strategy-results.csv
java -Xmx512m -cp build/v66 com.project.rampway.stowage.V66Repeat
```

API 예: `CasingPlanner.initial(deck, stop, vehicles, obstacles, strategy, objective, fixedSet, incumbent)`. 구조물·간격은 `DeckObstacle` 입력으로 제공한다. 결과 `status`, `limitReached`, `pathValidation`을 함께 확인한다. 이미 선적된 차량이 있는 기항지는 동일한 `LayoutPlan`과 실제 잔류 위치를 `next`에 전달한다. `next`의 기본 목표는 CENTER_OFFSET이며, 오버로드에 `MASS_WEIGHTED_MOMENT`를 전달할 수 있다. 고정 차량이 현재 기하와 충돌하면 `INCOMPATIBLE_FIXED_LAYOUT`으로 실패한다.

전체 85/90/95% 장애물 매트릭스, 실제 동선·선박 안전 검증은 NOT_RUN이다. 모든 제원과 간격은 가상 시뮬레이션 정책이며 법규 준수 또는 실제 선적 승인을 의미하지 않는다.

# Rampway V7.2.2 — 빈 공간 기반 가상 승하선 경로

## 결과와 적용 범위

기존 V7.2.1 선택 배치를 보존하면서, 주차 차선 ID와 무관하게 차량의 고정 방향 footprint가 지나갈 수 있는 연속 경로를 탐색·검증하도록 구현했다. 기본은 `GEOMETRIC_MONOTONE_V722`이며 실제 조향, 회전반경이나 선박 운항 안전을 검증하는 모델이 아니다. 기존 `ZonePlan`과 `ZoneReplay`의 보수적 AABB 경로는 제거하지 않았다.

V7.2.1의 같은 모드 K8/2,500 선택 좌표를 파일에서 복원하고 plan fingerprint와 각 차량 제원을 확인했다. 먼저 기존 `ZonePlan.route` 및 `ZoneReplay`로 다시 재생하고, 동일 경로를 새 verifier에서도 재검증했다. 이어 P1(같은 좌표·기존 Z순서·새 경로), P2(같은 좌표·기항지 내 순서 후보·새 경로), P3(부분 배치 후보), P4(횡모멘트 보호)를 각각 시험했다. BLIND와 WARM은 분리했다. 저장된 V7.2.1 결과를 재사용하므로 이번 실행 시간에 이전 기준 배치 생성 비용은 포함되지 않는다. BLIND에는 별도 정상 witness 좌표를 부분 탐색의 초기값으로 넣지 않았다.

| 항목 | BLIND | WARM |
|---|---:|---:|
| 기존 62개 선택 계획 원 검증기 재생 | 62/62 | 62/62 |
| 기존 경로의 새 독립 검증 | 62/62 | 62/62 |
| P1 / P2 전 항로 새 경로 검증 | 62 / 62 | 62 / 62 |
| P3 완전 배치·새 경로 검증 | 48/62 | 48/62 |
| P3 예산 소진 / 경로 미발견 | 14 / 0 | 13 / 1 |
| P4 최종 전 요청 수용 및 새 검증 | 62/62 | 62/62 |

P3에서 완성 후보를 못 찾으면 증명된 불가능으로 처리하지 않고 새 verifier를 통과한 이전 계획으로 돌아간다. P4는 V7.2.1 같은 입력·모드의 최대 Ew 및 최대 절대 Mx를 각각 1e-10 및 1e-6kg·m 오차 기준으로 보호한다. BLIND의 P4는 부분 후보 8건, 동일 좌표 후보 54건을 선택했다. 최대 Ew는 62건 모두 기준과 같았고, 일부 동률 후순위 지표가 개선됐다. WARM은 부분 후보 10건을 선택했으며 최대 Ew 개선/동일/악화가 3/59/0건이다. 각 모드에서 최대 절대 Mx 악화는 0건이다.

| BLIND 62조건의 항로별 최대값 평균 | V7.2 보관값 | V7.2.1 기준 | V7.2.2 P4 |
|---|---:|---:|---:|
| 최대 Ew | 3.301238% | 3.211081% | 3.211081% |
| 최대 절대 Mx | 10,643.67kg·m | 8,482.64kg·m | 8,482.64kg·m |
| 최대 절대 Mz | 115,736.46kg·m | 113,600.61kg·m | 113,600.61kg·m |
| 최대 E | 13.033132% | 13.750177% | 13.745195% |

V7.2 열은 원래 CSV의 보관값이며 이 새 경로 모델로 해당 V7.2 좌표를 별도로 재생한 결과가 아니다. `FREE_EW`, `LATERAL_PROTECTED`, `STRICT_PER_LEG`는 각각 구분해 기록했다. WARM P4는 최대 절대 Mz가 이전보다 악화된 조건이 1건이며, 보호 대상인 최대 Ew 및 최대 절대 Mx 악화는 없다. 축별 및 구간별 결과는 CSV에서 확인할 수 있다.

## 경로 모델과 실행 상태

`FreeSpaceAccess`는 선수 Z=0의 X=-5,800~5,800mm 가상 출입구를 기본으로 사용한다. 게이트 범위는 별도 설정이며 차량이 게이트보다 넓으면 거부한다. 차체가 완전히 갑판 안에 들어오기 전에는 횡이동하지 않는다. 차량과 다른 차량 사이에는 기존 600mm를 반영하고, 이미 방향별 여유가 적용된 케이싱 금지 영역에는 여유를 다시 더하지 않는다. 선미 높이 제한은 차량 중심이 아니라 전체 footprint를 검사한다.

기본 경로의 각 선분은 선수에서 선미 방향으로 진행하고, 횡이동 선분의 종방향 길이는 `max(차량 길이, 2×횡이동 거리)` 이상이다. 축 정렬 직사각형 차량의 고정 yaw 이동 선분과 확장 장애물의 내부 교차를 연속적으로 검사한다. 정확한 접촉은 허용하고 1mm 침범은 허용하지 않는다. 이 검사는 기존 swept AABB보다 덜 보수적인 새로운 가상 규칙이며, 제약을 완화한 실제 차량 조향 모델로 간주하지 않는다. `path-segment-validation.csv`의 간격 수치는 각 선분의 보고용 최소값이고 통과 여부는 연속 선분 교차 판정으로 결정했다.

`FreeSpaceVerifier`는 경로 탐색 함수를 호출하지 않고 이벤트, 대상 차량·OD, 게이트, 이전 점유 hash, 각 경로 선분과 증거 hash를 검사한다. `FreeSpaceVoyage.verifyReplay`는 fixture 및 전체 계획 fingerprint, 하선 후 승선 순서, 실제 잔류 pose/점유 서명, 각 방문의 ID·중량·그룹 및 종점 상태를 다시 구성한다. `Execution.confirm`은 검증된 계획의 다음 이벤트만 반영한다. 결과 파일의 이동은 `VIRTUAL_ROLLOUT`이며 실제 하선이나 선적이 확인됐다는 의미가 아니다.

`PartialPlacementSearch`는 실선적 전의 후보에 한해 같은 논리 구역 구성에서 차선 X와 Z 후보를 변경한다. [boarding, alighting) 구간의 동시 점유를 적용하고 미래 같은 통로의 가림 위험은 soft ranking에만 사용한다. 실제 접근 가능 판정은 완전 후보에 대한 전 항로 replay가 담당한다. 현재 새 구역 경계·새 차선 폭 자체를 P3에서 다시 생성하지 않으며, 다양한 구역 배치는 기존 V7.2.1 후보에 포함된 구성을 재사용한다. 생산용 `FreeSpacePlanner.optimize`는 검증된 기존 완성 후보를 입력으로 요구하므로 기준 계획이 전혀 없는 신규 입력의 처음부터 생성은 아직 연결하지 않았다. 미선택 후보의 경로가 없다는 이유로 물리적 불가능을 결론 내리지 않는다.

## S2 진단

PDF_REFERENCE의 기존 33개 요청 및 각 OD를 유지했다. 기존과 새 verifier 모두 전 항로 계획을 검증했으나, 이 실험의 부분 탐색에서는 목표였던 최대 Ew 22.61831% 미만 및 최대 절대 Mx 67,088.65kg·m 비악화의 더 나은 계획을 찾지 못했다. 검증된 이전 값 **Ew 22.618311%, 최대 |Mx| 67,088.65kg·m, 최대 |Mz| 876,147.82kg·m**를 보존했다.

별도의 지정 대칭 3/4 차선 진단에서는 두 프로필 합계 32회 중 정적 완성 후보 0, 따라서 새 경로 검증과 보호 통과도 각 0이었다. 이는 기존 greedy 생성기의 해당 배치·예산에서의 결과다. 문서에 인용된 별도 60,000회/정적 1,289건 실험을 재실행하거나 이 결과와 합산한 것이 아니며, 다른 배치의 불가능 증명이 아니다. `V7.2.1_S2_PDF_Alternative_Witness.tsv`는 프로젝트 및 첨부 문서 디렉터리에서 찾지 못해 진단에 사용하지 않았다.

## 검증과 재현

- 신규 경계 29건: 차선 중심 불일치, 비정렬·폭 부족 게이트, 동일 차선 통로 차단, 연속 선분 중간 충돌, 기존 AABB 거부와 정확 sweep 허용, 599/600/601mm, 벽·케이싱 접촉, 높이 2,999/3,000/3,001mm 및 4,501mm, 경로 길이, 위조 waypoint·이벤트·snapshot·fixture, 부분 후보 beam 복원 및 미확인 이벤트를 검사했다. 좁은 게이트의 별도 합성 fixture에서는 기본 정렬 순서가 실패하지만 같은 기항지의 다른 하선 순서는 검증됐다. 기본 운영 게이트는 변경하지 않았다.
- BLIND/WARM 각각 선택된 62개 계획의 3,908개 이벤트를 CSV에서 다시 읽어 계획·점유·서명·경로 hash를 복원하고 planner 호출 없이 새 verifier 및 실행 ledger로 검증했다. P1/P2의 각 3,908개 경로도 생성 시 독립 전체 replay를 실행하고 별도 증거 행으로 저장했다. 기항지별 좌표에서 W/E/Ew/Mx/Mz, 선택 잔류 서명 및 경로 선분별 보고 간격도 재확인했다.
- 원본 NORMAL lock은 SHA-256 `db69ac8b884255c5b168cf4fd2cc3e350cee74687d0bde762c5f5494d4df0531`이며 62 fixture, 310 방문, 1,954 요청이다. DEV 40과 ORIGINAL 2를 먼저 처리하고, 미리 공개된 고정 HOLDOUT 20을 마지막에 처리했다. 반복 전략·이벤트 행은 서로 다른 실제 차량 수가 아니다.
- V6.8.1 회귀는 130 결과·282 예산·2,628 좌표 등 저장 결과와 실행 시간 외 일치했다. V7 60개 시험, V7.1 49개, V7.1.1 lock replay, V7.2 62개 fixture/567 확인, V7.2.1 62 fixture/806 전략 재실행이 통과했다. V7.2.1의 806개 균형 행, 20,355개 구역 행, 48,244개 좌표 행, 54,712개 이동 행은 이전 기록과 정확히 일치했다. S1의 기존 직선 모델 예외를 새 모델의 불가능 증명으로 확대하지 않았다. S1에 대해서는 새 경로 모델의 전량 수용 여부를 별도로 측정하지 않았다.
- 경로 노드 1,500/선분 검사 30,000은 **이벤트당** 한도, 이벤트 시도 500은 항로당 한도, 부분 배치는 beam 8/확장 2,500이다. 이전 V7.2.1 K8/2,500 기준 생성 비용은 재측정하지 않았다. `performance.csv`의 전체 시간은 이번 아카이브 재생·P1/P2·P3·검증 비용이며 이전 알고리즘의 단독 실행 시간과 직접 비교할 수 없다.

격자·waypoint·beam은 유한하므로 `NO_PATH_FOUND` 또는 `SEARCH_BUDGET_EXHAUSTED`는 경로 부재의 증명이 아니다. V7.2.2 P3는 기존 구역 grid를 유지하며 새 grid의 전체 조합이나 60,000회 S2 탐색을 수행하지 않았다. 비단조/순수 측방 이동 모드, 실제 램프·조향·선회, 선체 복원성 및 실제 승하선 운영 승인은 검증하지 않았다.

## 산출물 및 실행

실제 구현은 `FreeSpaceAccess`, `FreeSpaceVerifier`, `AccessFingerprint`, `FreeSpaceVoyage`, `PartialPlacementSearch`, `FreeSpacePlanner`이며, `AdaptiveZones`에는 정적 후보만 반환하는 진단 메서드를 추가했다. `FreeSpacePlanner.optimize`는 선적 전 root 계획에만 동작하며 기존 유효 후보를 독립 재검증한 뒤 보호 정책을 적용한다. 기존 서비스·DB 호출은 자동 전환하지 않았다.

`strategy-summary.csv`, `balance-comparison.csv`, `leg-results.csv`, `placement-results.csv`, `fixed-placement-validation.csv`, `zone-layout-results.csv`, `free-space-path-results.csv`, `path-segment-validation.csv`, `movement-events.csv`, `event-order-search.csv`, `partial-placement-search.csv`, `s2-free-space-diagnostic.csv`, `s2-symmetric-probe.csv`, `clearance-validation.csv`, `height-validation.csv`, `fixture-integrity.csv`, `witness-replay-validation.csv`, `independent-evidence-replay.csv`, `search-results.csv`, `rejection-results.csv`, `performance.csv`, 설정 JSON 및 실행 로그를 제공한다. WARM 상세 파일은 `warm/`에 별도 저장한다.

원본 fixture, 필요한 V7.2.1 선택 baseline 부분집합, Java 전체 main/test 소스와 `run-v722.ps1`을 ZIP에 포함했다. 재현 스크립트는 Java 21 clean compile, 신규 경계·S2·BLIND/WARM 비교·독립 CSV 재생 및 결과 생성을 수행한다. 과거 전체 회귀는 별도로 수행했으며 실행 로그를 함께 보관한다. 평균 시간에는 이전 baseline 생성 비용이 포함되지 않는다.

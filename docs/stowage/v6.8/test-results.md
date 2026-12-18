# V6.8 선미 높이 제한 검증 보고서

## 구현 범위

V6.7.1 탐색과 7,000mm 중앙 케이싱, 차량 간·외벽 600mm, 케이싱 측면/후면 600mm, 계단 입구 1,000mm, 전체 갑판 치수 및 균형 공식을 유지했다. RecoveryPlanner와 CasingPlanner의 기본 운영 높이 정책은 전체 갑판 길이의 절반인 Z=19,335~38,670mm의 `STERN_3000`이다. 비교 목적으로 `V68Layout.heightOff()`를 명시적으로 넘기면 V6.7.1의 높이 구역 없는 모델로 실행한다. 이전과 같이 기하를 생략하는 오래된 엔진 API는 역사적 비교용이며 V6.8 운영 정책을 자동 적용하지 않는다. 앱에 이 API를 연결하는 별도 작업은 수행하지 않았다.

`HeightZone`은 ID, X/Z 범위, 최대 차량 높이, SIMULATED 출처와 미확인 clearHeight/verticalClearance를 보관한다. 차량 중심이 아니라 실제 차체 footprint와 구역이 양의 면적으로 교차할 때 높이를 검사한다. 정확한 경계 접촉은 허용하고 1mm 침범은 거부한다. 여러 구역이 겹치면 각각 검사하므로 최저 허용 높이가 적용된다. 높은 차량에만 후보별 종방향 끝을 조정한다. 낮은 차량은 구역 경계를 자유롭게 가로지를 수 있다. 전체 갑판 높이 4,500mm의 기존 검증도 유지한다.

후보, 고정 집합 개선 및 기항지 재배치에서 동일한 높이 구역을 유지하며, 이전 후보는 새 구역으로 독립 재검증한다. 새 조건을 위반한 기선적 차량은 좌표를 이동하거나 삭제하지 않고 충돌 예외로 차단한다. 0 또는 음수 높이는 HEIGHT_INPUT_INVALID 입력 오류다. 차량 객체의 높이는 Java 기본형이므로 null/누락 입력의 API 직렬화 처리는 이 순수 Java 범위에서 별도 구현하지 않았다.

## 동일 입력·동일 예산 비교

PDF_REFERENCE, cap=1, AUTO, SEARCH_ONLY, 누적 예산 10,000 엔진 호출 설정. 수치는 OPEN / 5m / 7m 순서다. 탐색 공간을 먼저 소진하면 실제 호출은 예산보다 적다.

| 입력 | HEIGHT_OFF | STERN_3000 |
|---|---|---|
| 소형 36대 | 35 / 34 / 33 | 35 / 34 / 33 |
| 중형 31대 | 20 / 18 / 18 | 20 / 18 / 18 |
| 대형 21대 | 20 / 18 / 18 | 20 / 18 / 18 |
| DEMAND_0 | 25 / 23 / 22 | 25 / 23 / 22 |
| DEMAND_1 | 23 / 22 / 21 | 23 / 22 / 21 |
| DEMAND_2 | 16 / 16 / 16 | 16 / 16 / 15 |

제한 OFF 결과의 요약 240행, 예산 288행, 차량 4,350행, 차선 935행과 항차 690행은 V6.7.1 저장 결과와 실행 시간 외 일치했다. 제한 적용 후 DEMAND_2 7m의 15대에서는 MIXER가 선수 쪽으로 이동하고 기존에 실렸던 TRUCK_18T ID 1014가 `NO_FEASIBLE_LANE`으로 빠졌다. 이 사유는 현재 탐색된 차선/다른 차량 상태에서 자리가 없다는 뜻이며 높이만이 직접 원인임을 증명하지 않는다. 16대가 기하학적으로 불가능하다는 뜻도 아니다.

동일 조건의 승용차 세 입력은 높이 제한 적용 전후 차량 ID까지 같았다. DEMAND_0/1 역시 7m에서는 같은 ID다. DEMAND_2는 집합이 달라 E/Ew의 숫자를 직접 개선·악화로 평가할 수 없다. 모든 비교의 E/Ew, 최대 절대 Mx/Mz, 미배치 ID 및 사유와 시간은 `height-comparison.csv`에 기록했다. 기항지별 중량과 모멘트는 `leg-results.csv`에 있다. E/Ew는 실선 복원성·안전 한도가 아니다.

V6.7.1의 높이 OFF 후보를 현재 높이 정책으로 재검증한 12건 중 10건을 수용하고 DEMAND_2 두 프로필은 거부했다. 동일한 이전 차량 ID 집합을 대상으로 각 두 균형 목적을 10,000회 탐색한 24건 중 20건은 검증 가능한 배치를 찾았고, DEMAND_2의 4건은 `NOT_FOUND_WITHIN_BUDGET`이다. 불가능의 증명이 아니다. 각 조건의 시드 생성, setup, 탐색, 검증 및 벽시계 시간은 `height-seed-results.csv`와 `height-fixed-set-results.csv`에 있다. validation 시간은 탐색 시간에 포함된 부분집합이다. CROSS_LAYOUT_SEED 실험의 선행 후보 생성 비용은 해당 탐색 시간에 포함되지 않는다.

높이 초과 PUMP(13,815mm), TRAILER(16,700mm)는 차량 앞뒤 여유 후 개방 가능한 최대 길이 12,735mm를 초과한다. 현 직선 종방향 모델에서 각각 `HEIGHT_ZONE_LENGTH_INFEASIBLE`로 분류할 수 있다. 이는 단일 차량 기하에 대한 판단이며 회전 배치는 이 모델이 지원하지 않는다. 다른 미배치에는 GROUP_LIMIT, WEIGHT_LIMIT, HEIGHT_LIMIT 또는 NO_FEASIBLE_LANE을 그대로 기록한다. 여러 제한이 동시에 걸리면 기존 그룹·중량 검사가 우선이므로 HEIGHT_LIMIT 개수만으로 간접적인 높이 영향 전체를 계산할 수 없다.

## 정적 검증 및 한계

- 높이 경계: 선미에서 2,999/3,000mm PASS, 3,001mm REJECT; 3,001mm 선수 PASS; 차량 뒤끝 19,335mm 접촉 PASS, 19,336mm 침범 REJECT; 중심이 선수여도 차체가 침범하면 REJECT; 낮은 차량 경계 횡단 PASS. 중첩 구역 최저 높이, 잘못된 높이, PUMP/TRAILER의 길이, BUS/MIXER/DUMP의 선수 후보, 시드 및 고정 차량 충돌을 검증했다.
- V6.7.1 경계 검사 52개, 33대 수작업 기하 검산, 기항지 좌표·그룹 유지, 탐색 재개 6조건 및 V6.5 공식 35개 확인을 재실행했다. 기존 외벽/차량/케이싱 599·600·601mm, 계단 입구 999·1000·1001mm 검사도 포함된다.
- 높이 OFF/ON 각각 최종 결과 240건, 총 480건의 독립 PlacementValidator가 통과했다. 별도 Python 좌표 계산으로 8,696대의 각 배치와 1,380개 기항지 구간의 간격·높이·하선 순서·중량·E/Ew·모멘트를 다시 계산했다. `height-validation.csv`에는 실제 배치의 PASS와 의도된 경계 REJECT를 구분한다.
- 450/1000/3000/10000 단계별 탐색은 승용 최대 입력과 DEMAND_0~2의 두 중량 프로필·세 케이싱 모델에 실시했다. 동일 조건에서 적재 대수 및 동일 집합 목표값의 incumbent 악화는 없었다. 그 외 기존 입력은 450회, MIXED15는 cap 0.8 및 네 전략·두 목표를 시험했다. 0.85/0.90/0.95와 추가 전략 전체 조합은 새 높이 비교에서 실행하지 않았다.
- 중앙 케이싱 물리·금지 영역과 좌우/전후 외벽 조건은 기존 그대로다. 7m 모델에서 외벽·케이싱 차감 후 개방 기하 면적 139.766625m², 높이 제한 기하 면적 184.056625m², 합계 323.82325m²다. 높이 제한이 낮은 차량의 면적을 없애는 것은 아니다.

높이 3,000mm와 구역은 사용자 지정 가상 시뮬레이션 조건이며 실제 천장 또는 안전 여유를 확인한 수치가 아니다. 실제 차량 주행·회전 경로, 램프 통과, 설비, 실제 높이 여유 및 복원성은 검증하지 않았다. 미배치와 탐색 예산 한도는 전역 최적성 또는 적재 불가능의 증명이 아니다.

## 코드와 재현

수정: `DeckGeometry.java`, `StowageEngine.java`, `PlacementValidator.java`, `CasingPlanner.java`, `RecoveryPlanner.java`; 추가: `HeightZone.java`, `V68Layout.java`, `V68Experiment.java`, `V68Boundary.java`, `V68Seed.java`. 기존 버전 결과를 덮어쓰지 않았다. Java 21의 기존 stowage 소스와 테스트 전체를 `javac -encoding UTF-8 -d <out> ...`으로 컴파일했다. 주요 실행:

```powershell
java -cp <out> com.project.rampway.stowage.V68Experiment <output>/off false
java -cp <out> com.project.rampway.stowage.V68Experiment <output>/on true
java -cp <out> com.project.rampway.stowage.V68Boundary <output>/boundary-rows.txt
java -cp <out> com.project.rampway.stowage.V68Seed <output>
python <output>/build-artifacts.py
python <output>/independent-check.py
```

`build-artifacts.py`는 이 저장소의 V6.7.1 layout-config와 이전 간격 경계 결과도 참조한다. 수용 결과, 높이 구역, 시드, 고정집합, 기항지·차량·차선·간격·시간 결과는 이 폴더의 CSV/JSON과 실행 로그를 참조한다.

실제 프로젝트에 반영한 소스로 재컴파일한 뒤 높이 적용 조건 전체를 재실행했다. 요약 240행, 예산 288행, 차량 4,346행, 차선 940행, 구간 690행, 간격 23,052행이 실행 시간을 제외하고 저장 결과와 일치했다. 높이 경계 및 두 플래너의 기본·비교 API 시험 33개도 다시 통과했다.

V6.3 기존 시험 57개, V6.4 256행·579개 확인, V6.5 40실험·120행·200개 확인도 통과했다. 세 버전의 보존된 결과 및 V6.5 차량 좌표 1,632행은 실행 시간을 제외하고 일치했다. 기존 V6.3 LEGACY fixed9 균형 회귀의 알려진 실패는 이번 변경 전에 존재한다.

# V6.8.1 후보 B 갑판 및 높이 인지 탐색

## 적용 내용

`V681Layout`은 사용자 지정 가상 후보 B인 12,800×50,200mm, 이동 구역 6,000mm, 차량/외벽 간격 각 600mm, 중량 기준 175,277kg을 구성한다. 기존 구조물 팩토리는 갑판 선미에서 300mm를 기준으로 1,600×7,000mm 케이싱을 배치한다. 구조물 자체의 300mm 위치와 차량의 600mm 외벽 간격은 다른 값이다. 케이싱 측면·일반 후면 600mm, 계단 입구 1,000mm, 기존 그룹·하선·고정 차량 제약을 유지했다. 기본 선미 높이 구역은 전체 갑판 길이의 절반부터 시작하므로 후보 B는 Z=25,100~50,200mm, 허용 높이 3,000mm다. 양의 면적이 교차하는 차량 전체 footprint에 적용하며, 경계 접촉은 허용한다.

`V68Layout.stern`은 X 범위와 Z 경계를 전달된 갑판에서 계산한다. 기존 구형에서는 기존 19,335mm를 그대로 재현한다. `BalancePolicy` 및 기존 평가기는 같은 갑판에서 목표와 분모를 계산한다: 후보 B 목표 Z=28,100mm, 횡방향 분모 6,400mm, 종방향 분모 22,100mm; 구형은 각각 22,335/6,087.5/16,335mm다. 기준 중량은 cap 비율과 무관하게 175,277kg이며 기존 E/Ew 및 중량 모멘트 식은 바뀌지 않았다. 서로 다른 갑판 점수의 백분율을 동일 기준 개선으로 표시하지 않는다.

후보 B의 명목 적재 면적은 565.76m², 케이싱 금지 구역은 23.24m²다. 외벽 적용 면적과 케이싱의 겹침을 한 번만 차감한 허용 기하 면적은 477.24m²이며, 높이 경계 기준 선수·선미는 각각 214.60/262.64m²다. 높이 제한은 낮은 차량의 바닥 면적을 제거하지 않는다. 이 수치는 `V681Geometry`가 운영에 사용한 갑판·구조물에서 계산해 `layout-geometry.csv`에 기록했다.

후보 B에서 기존 차선 폭·중심 탐색에 더해 같은 하선 순서 안에서 중량, 높이/길이, 길이 내림/오름 기준의 결정적 차량 순서를 시험한다. 하선 순서가 다른 차량 사이의 우선 순서는 변경하지 않으며, 높이 제한 차량은 기존 차량별 실제 footprint를 기준으로 가능한 종방향 끝을 계산한다. 높이가 큰 차량을 모든 경우 무조건 먼저 배치하지 않는다. 좌우 대칭·중심·구간별 후보는 기존 V6.7 탐색을 사용한다. 구형 갑판에는 이전 엔진 순서가 그대로 적용된다. 단계별 예산의 단위는 실제 `StowageEngine.plan` 호출이며, 위치 개선 제안은 별도 비용으로 기록한다.

`RecoveryPlanner.begin`의 requiredIds 인자는 이미 확정된 차량을 명시할 때 사용한다. 확정 ID를 포함하지 않는 후보와 seed는 결과로 채택하지 않으며, 같은 하선 순서에서는 확정 차량의 탐색 우선순위를 높인다. 기존 WHITELIST/RESIDENT 분류는 예약 여부 자체를 뜻하지 않으므로 확정 ID로 임의 해석하지 않는다. 이미 갑판에 선적된 차량은 기존 `next` 경로에서 좌표·차선을 고정한다. 예약 시스템과 실제 운항 절차는 통합하지 않았다.

FIXED_SET은 모든 입력 ID의 정확한 집합이 있어야 반환한다. `FixedSetValidation`은 기하 검증과 별도로 누락·추가·중복 ID를 검사하며 부분 배치의 overallSuccess 및 balanceComparable을 false로 둔다. 계획 자체가 없는 경우 CSV의 missing IDs는 반환된 완성 계획에 ID가 없다는 의미이며 부분 탐색 결과에 실제로 몇 대가 있었는지를 나타내지 않는다. 완전 배치를 찾지 못한 상태는 검색 종료 사유와 분리해 기록하며 물리적 불가능으로 단정하지 않는다.

## 동일 차량 집합 검증 및 균형

DEMAND_2 기존 차량 16대는 PDF_REFERENCE와 LEGACY 두 중량 프로필 모두 후보 B의 높이 제한 적용 상태에서 450회 누적 호출 이내에 발견했으며, 18톤 트럭 ID 1014를 포함한 정확한 ID 전부가 독립 검증을 통과했다. 구형 선미 50% 갑판의 동일 16대 FIXED_SET은 두 프로필·두 목표의 4조건에서 10,000회 이내 완성 후보를 찾지 못해 `NO_FULL_SET_FOUND` 및 `SEARCH_LIMIT_NO_FULL_SET`으로 기록했다. 구형의 입증된 기하 불가능을 뜻하지 않는다.

MIXED15의 기존 9 ID `100|101|102|103|104|105|107|109|111`를 후보 B에서 그대로 고정하고 PDF_REFERENCE MASS_WEIGHTED_MOMENT를 검증했다. 고정 집합 엔진 탐색 1,000회 이후 유효 후보의 최대 Ew는 **0.07355735 → 0.01644843**으로 낮아졌고 E는 0.13364107 → 0.03439735, 최대 절대 Mx는 16,597.563 → 16,597.563kg·m, Mz는 279,109.615 → 61,691.885kg·m였다. 이 개선은 동일 ID·갑판·프로필의 1,191개 별도 Z 위치 제안 결과이며 1,000회 엔진 호출만의 결과가 아니다. 동일 차종·하선 구성의 DEMAND_6도 별도 ID로 검증했다.

동일 ID가 유지되더라도 E와 Ew의 목표가 다르면 trade-off가 가능하다. 예를 들어 후보 B의 DEMAND_2 PDF 고정 집합에서 질량 가중 최적화는 Ew 0.022705 → 0.015464를 얻는 동안 E는 0.048792 → 0.069089로 증가했다. 각 기항지 잔류 중량과 E/Ew, Mx/Mz는 `leg-results.csv`에 기록했다. 실제 복원성이나 경사각이 아니다.

## 충분한 승용차 입력 결과

PDF_REFERENCE, 후보 B, 높이 제한 적용, 동일 하선 순서, 10,000회 누적 예산 설정의 결과다. 입력보다 작은 기존 36/31/21대 fixture는 최대 용량 실험과 분리했다.

| 차종 | 입력 | 발견 배치 | 제공된 실제 선박 참고 대수 | 참고 대수와 차이 |
|---|---:|---:|---:|---:|
| 소형 | 60대 | 48대 | 53대 | -5대 |
| 중형 | 45대 | 38대 | 36대 | +2대 |
| 대형 승용 | 40대 | 26대 | 31대 | -5대 |

참고 대수는 사용자 문서에서 제시한 서로 다른 운항 조건의 수치로, 후보 B와 동일 조건으로 검증된 목표치가 아니다. 단일 차종·직선 차선에서 케이싱 차감 전 참고 기하량 50/40/28대와도 구분한다. 결과는 탐색된 배치이며 전역 최대치나 선박 승인 적재량이 아니다. 다른 목적지 순서를 사용한 추가 60/45/40대 fixture는 450회 예산으로 별도 기록했다. MIXER 5대 입력에서 4대, 5톤 13대 입력에서 12대, 탱크로리 4대 입력에서 3대를 배치하고 나머지를 기존 GROUP_LIMIT으로 거부했다. BUS+승용차, BUS 2대 및 PUMP/TRAILER 단독 사례도 실제 검증했으며, 출처가 불명확한 대형혼합 23대 조합은 임의 생성하지 않았다.

## 검증 및 제한

- 실제 배치 126건은 PlacementValidator를 통과했다. 별도 Python 검사기는 차량 좌표 2,628개와 출항 구간 382개에서 갑판 경계·차량 간격·높이·케이싱·하선 순서·중량·그룹·동적 E/Ew 및 모멘트와 고정 ID를 다시 계산했다. 완전 고정 집합 미발견 4건은 별도 실패로 기록한다.
- 구형 V6.8 높이 적용 전체 회귀는 요약 240행·예산 288행·배치 4,346행·차선 940행·구간 690행·간격 23,052행이 실행 시간을 제외하고 저장 결과와 일치했다. 기존 높이 경계 33개, V6.7.1 간격 경계 52개, 기항지 그룹·고정좌표, V6.5 공식 35개 및 결정적 재개 시험을 재실행했다.
- 후보 B 단위 확인 43개: 높이 2,999/3,000/3,001mm, 차량 끝 25,100/25,101mm, 경계 횡단, 믹서 2대 길이 17,229/17,230/17,231mm와 B의 18,500mm, 믹서 4대/5대 그룹, PUMP/TRAILER, 외벽·케이싱 300/599/600mm, 계단 999/1000mm, 이전 갑판 및 높이 OFF seed 거부, 필수 ID·불완전 고정 집합 상태를 검증했다. 0/음수 높이는 입력 오류다. 누락/null을 받는 외부 직렬화 입력은 이 저장소에서 구현하지 않았다.
- 두 중량 프로필, cap 0.80/0.85/0.90/0.95/1.00, 네 전략 및 두 목적의 MIXED15 고정 집합 80조건을 시험했다. 주요 입력의 누적 450/1000/3000/10000 호출마다 후보 수와 incumbent를 기록했다. 새 갑판의 일부 추가 입력은 450회에 한정한다. 실제 전체 후보 공간 소진이나 최적성은 보장하지 않는다.
- 우선순위 분류는 확정 예약과 다르다. 실제 앱이 확인한 예약 ID를 `requiredIds`에 전달해야 보호되며, 후보 B를 사용하려면 기존 호출에서 `V681Layout.deck`을 선택해야 한다. Spring/DB/화면 자동 연결은 수행하지 않았다.

후보 B와 높이 3,000mm는 사용자 지정 가상 조건이다. 실제 갑판 치수·천장 여유·차량 회전 및 진출 경로, 축하중과 선박 복원성은 확인하지 않았다. 이번 결과는 정적 시뮬레이션 검증이며 실선 적재 승인이나 운항 안전 보장이 아니다.

## 실행 및 파일

운영 구현: `V681Layout`, 동적 `V68Layout`, `BalancePolicy`, `StowageEngine`, `RecoveryPlanner`, `FixedSetValidation`. 새 테스트: `V681Experiment`, `V681Boundary`, `V681Strategy`, `V681Special`, `V681Geometry`, `V681Fingerprint`, `V681Repeat`. 원본 V6.8 결과는 변경하지 않았다. Java 21로 stowage 프로덕션·테스트 전체를 `javac -encoding UTF-8 -d <out> ...`으로 컴파일했다. 예:

```powershell
java -cp <out> com.project.rampway.stowage.V681Experiment <v6.8.1-output>
java -cp <out> com.project.rampway.stowage.V681Boundary <v6.8.1-output>/boundary-rows.txt
java -cp <out> com.project.rampway.stowage.V681Strategy <v6.8.1-output>/strategy-results.csv
java -cp <out> com.project.rampway.stowage.V681Special <v6.8.1-output>/special-results.csv
java -cp <out> com.project.rampway.stowage.V681Geometry <v6.8.1-output>/layout-geometry.csv
java -cp <out> com.project.rampway.stowage.V681Fingerprint <v6.8.1-output>/input-fingerprints.csv
java -cp <out> com.project.rampway.stowage.V681Repeat
python <v6.8.1-output>/build-artifacts.py
python <v6.8.1-output>/independent-check.py
```

`layout-config.json`은 실제 Java에서 계산한 `layout-geometry.csv`로부터 생성하며 입력 및 갑판 설정 fingerprint를 CSV에 기록한다. `test-results.csv`, `deck-comparison.csv`, `height-comparison.csv`, `fixed-set-validation.csv`, `balance-comparison.csv`, `search-budget-results.csv`, `seed-timing-results.csv`, `placement-results.csv`, `lane-results.csv`, `leg-results.csv`, `clearance-validation.csv`, `height-validation.csv`와 별도 전략·특수차 결과가 포함된다. 단계별 validation 시간은 search 시간의 부분집합이며 별도 위치 개선 제안 시간과 시드 생성 시간은 중복 없이 합산하도록 각 파일의 범위를 확인해야 한다.

추가 회귀로 V6.3 57개 시험, V6.4 256행·579개 확인, V6.5 40개 실험·120행·200개 확인이 통과했다. 해당 저장 결과와 V6.5 배치 좌표 1,632행은 실행 시간을 제외하고 이전과 일치한다. V6.3 LEGACY fixed9의 별도 기준 비교 실패는 이번 작업 전부터 존재한 알려진 항목이다. 이전 완성 후보 생성 시간과 새 탐색의 setup/search/validation/전체 시간 분리 시험 8건도 통과했다.

실제 프로젝트에 반영한 소스로 재컴파일한 뒤 전체 비교를 재실행했다. 요약 130행, 예산 282행, 차량 2,628행, 차선 511행, 구간 382행, 고정 집합 28행, 균형 비교 24행, 실제 높이 1,668행, 실제 간격 15,768행이 실행 시간 및 후처리 메타데이터를 제외하고 일치했다. 갑판 기하와 입력 fingerprint는 정확히 일치했고 전략 80건과 특수차 14건도 재현됐다.

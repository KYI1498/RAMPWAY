# V7.4 소스 인벤토리

운영 진입점은 PlacementEngineClient → V74PlacementAdapter → StowageEngineService입니다. RootLayoutSearch와 기존 탐색·검증 경로를 함께 보존합니다. 아래 참조 수는 Java 식별자 텍스트를 포함하는 다른 파일 수이며 실제 실행 증거로 단독 사용하지 않습니다. Bean, 직렬화, 설정, 수동 실행 가능성을 고려해 삭제하지 않았습니다.

| 파일 | 줄 수 | main 참조 | test 참조 | 분류 | 역할 |
|---|---:|---:|---:|---|---|
| AccessFingerprint.java | 16 | 2 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| AdaptiveStowagePlanner.java | 174 | 2 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| AdaptiveZones.java | 347 | 0 | 0 | 검토 | 직접 main 참조 없음, 테스트·계약 확인 후 판단 |
| BalanceCheck.java | 92 | 0 | 0 | 검토 | 수동 실행 main 진단, 직접 호출 없음 |
| BalanceEvaluator.java | 89 | 2 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| BalanceObjective.java | 7 | 3 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| BalancePolicy.java | 9 | 5 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| BoardingQueueSnapshot.java | 12 | 1 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| CasingPlanner.java | 245 | 2 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| DeckGeometry.java | 111 | 5 | 1 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| DeckObstacle.java | 51 | 6 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| DynamicPlanner.java | 177 | 12 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| FixedPlacementValidator.java | 44 | 4 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| FixedSetValidation.java | 25 | 0 | 0 | 검토 | 직접 main 참조 없음, 테스트·계약 확인 후 판단 |
| FreeSpaceAccess.java | 87 | 10 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| FreeSpacePlanner.java | 42 | 0 | 0 | 검토 | 직접 main 참조 없음, 테스트·계약 확인 후 판단 |
| FreeSpaceVerifier.java | 77 | 4 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| FreeSpaceVoyage.java | 137 | 10 | 2 | 유지 | 전체 항차 경로 재현 검증 |
| FutureSpaceBeam.java | 298 | 1 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| HeightZone.java | 18 | 4 | 1 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| HeightZoneProfile.java | 29 | 19 | 1 | 유지 | 높이 구역 프로필 |
| IncrementalPlanner.java | 261 | 5 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| JointPlacementSearch.java | 171 | 2 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| LegPlanner.java | 233 | 7 | 2 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| LoadingGroupPolicy.java | 29 | 16 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| MassWeightedBalanceEvaluator.java | 91 | 6 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| MultiStopPlanner.java | 373 | 7 | 2 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| OperationalVoyage.java | 354 | 2 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| Output73.java | 99 | 0 | 0 | 검토 | 과거 결과 직렬화, 직접 호출 없음 |
| PartialPlacementSearch.java | 87 | 2 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| PlacementResult.java | 107 | 1 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| PlacementStrategy.java | 6 | 5 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| PlacementValidator.java | 75 | 10 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| PlanComparator.java | 30 | 5 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| PlanRefiner.java | 66 | 3 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| PositionCandidateGenerator.java | 15 | 1 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| PriorityType.java | 4 | 4 | 3 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| RecoveryPlanner.java | 321 | 0 | 0 | 검토 | 직접 main 참조 없음, 테스트·계약 확인 후 판단 |
| ReservationWitness.java | 145 | 18 | 2 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| RootLayoutSearch.java | 231 | 1 | 2 | 유지 | 초기 전체 차량 후보 탐색 |
| SameSetBalanceOptimizer.java | 90 | 0 | 0 | 검토 | 직접 main 참조 없음, 테스트·계약 확인 후 판단 |
| StabilityScore.java | 50 | 3 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| StowageEngine.java | 227 | 36 | 3 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| StowageEngineService.java | 208 | 1 | 1 | 유지 | Spring 엔진 진입·입출력 연결 |
| V671Layout.java | 38 | 4 | 0 | 유지 | 이전 배치 규칙 호환 경로 |
| V681Layout.java | 15 | 7 | 0 | 유지 | 기준 형상·배치 규칙 |
| V68Layout.java | 20 | 4 | 0 | 유지 | 이전 배치 규칙 호환 경로 |
| V74PlacementAdapter.java | 178 | 1 | 1 | 유지 | Spring 형상 계약 검증 |
| Vehicle.java | 33 | 38 | 5 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| VehicleGroup.java | 15 | 2 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| VehicleType.java | 10 | 5 | 3 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| VoyageBalance.java | 402 | 1 | 0 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| ZonePlan.java | 209 | 17 | 2 | 유지 | 탐색·검증 및 데이터 계약의 연결 코드 |
| ZoneReplay.java | 132 | 7 | 0 | 유지 | 간격·경로·높이 재검증 |

현재 v74 패키지 Java 파일은 54개입니다. RootLayoutSearch 추가분을 포함합니다. 진단·감사 실행 도구는 저장소 밖의 개발 작업물에 두고 운영 소스로 옮기지 않았습니다. BalanceCheck와 Output73은 삭제하지 않고 후속 검토 대상으로 남겼습니다.

# Simulation CI 회귀 수정

## 근거

- 기준 Develop: `db944abb`.
- 실패 파이프라인: https://lab.ssafy.com/s15-fintech-finance-sub1/S15P21A308/-/pipelines/204171
- backend 작업: https://lab.ssafy.com/s15-fintech-finance-sub1/S15P21A308/-/jobs/569291
- 실행 로그의 Simulation 결과: 1,867건 중 5건 실패.
- GitLab 요약은 매개변수 테스트의 같은 표시 이름을 합쳐 3건으로 표시하므로 원본 로그를 기준으로 한다.

## 원인과 수정

1. `SimulationJobWorkerUserContextTest` 4건: 추적 조회에 필요한 JdbcTemplate을 테스트가 null로 주입했다.
   실제 Worker dispatch에서 동일 NPE를 로컬 재현했다. DB 경계에 mock을 주입하고 해당 Job·사업장의
   Outbox 추적 행이 없는 응답을 구성했다. 실제 HTTP 사용자 헤더 및 사용자 없는 Job의 실패 판정 검증은 유지했다.
2. `SimulationStorageMigrationTest` 1건: V28 추가 후 V1→최신 업그레이드는 27회인데 기대값이 26이었다.
   CI 테스트 상세의 `expected: 26 but was: 27`을 확인하고 기대값과 설명을 갱신했다.
   V1 checksum·기존 데이터 보존·재실행 0건·Flyway validation·테이블 경계 단언은 유지했다.

운영 코드·기존 migration SQL·CI 조건·테스트 제외 설정은 변경하지 않았다.

## 검증

- 수정 전: 사용자 문맥 테스트 4건에서 CI와 동일한 JDBC null 오류 재현.
- 수정 후: 사용자 문맥 4건 + JobTraceScope 2건 + Listener 추적 1건, 총 7건 실패·오류 0.
- Gradle BUILD SUCCESSFUL(9초), 테스트 소스 컴파일 포함.
- `git diff --check` 통과.
- 로컬 migration 실행은 Docker 엔진 연결 실패로 초기화 단계에서 중단됐다.
  Docker Desktop 정상 시작을 시도했으나 엔진 pipe는 생성되지 않았다. 데이터·소켓·설정은 변경하지 않았다.
  따라서 수정된 migration 테스트의 DB 실행 성공이나 전체 회귀 성공을 주장하지 않는다.
- 현재 CI는 Develop/default branch에서만 실행한다. 후속 MR 병합 후 원격 backend와 contract 성공 확인이 남는다.

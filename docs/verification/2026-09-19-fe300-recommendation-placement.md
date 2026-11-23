# S15P21A308-300 / FE-010 추천 배치 실제 연결 검증

기준 Develop `d047a4ea`, 작업 브랜치 `feature/fe-recommendation-placement-S15P21A308-300`.
관련 306 / FE-013, BE-033, FR-SCN-018·023·027·028·030, FR-OPT-007·008·010.
사용자가 OPT-02 후보별 승인 정보 계약 보완과 실제 연결을 승인했다.

## 구현 범위

- 기존 KEEP_RESERVE / MAX_REVENUE 화면에서 CARD-06 실제 탐색 요청. 동기 결과와 비동기 Job 재사용·진행·취소·실패를 구분한다.
- OPT-02 공개 Gateway 조회는 사용자·사업장·매장 권한을 유지한다. Job 조회도 본인 OPTIMIZATION을 허용하고 JOB-04는 기존 Simulation 취소를 중계한다.
- 후보별 `approval`은 계산 당시 Scenario/Twin/Engine/정책과 카드 전체 실행 회차로 구성한다. 과거 입력 정보가 없는 결과는 적용할 수 없다.
- Worker가 현재 초안 정책 대신 요청 당시 정책을 사용한다. 반복 실행은 모든 회차·간격·길이·허용 월을 계산부터 승인까지 동일하게 보존한다. 엔진 버전 1.1.1.
- 위임·허용 월을 명시적으로 저장하며 추천 조회만으로 초안을 수정하지 않는다. 사용자가 선택한 안만 CARD-07로 반영하고 실제 초안·Preview를 다시 읽는다.
- 미저장 입력, 오래된 버전, 매장 전환, 취소 이후 늦은 응답, 불가능한 배치, 제한된 탐색을 구분한다.

## 실제 수행한 검증

1. 프론트 전체 Vitest: 122 파일 / 1,372 테스트 통과. TypeScript 빌드 검사·oxlint·Vite 빌드 통과.
2. 이후 응답/취소 경계 보완 후 추천 관련 3 파일 / 11 테스트 및 TypeScript 검사 재통과.
3. Simulation 전체 테스트: 337 suites / 1,922 테스트, 실패·오류·스킵 0. 반복 회차와 기간 경계, 정책 동결, 과거 결과 보존, 소유자·사업장 격리 포함.

4. Gateway 추천·Job 조회·취소·OpenAPI 43 테스트 통과. 생성한 OpenAPI로 프론트 타입 재생성 후 TypeScript 검사 통과.
5. 마지막 모달 오류 표시 보완 후 화면 회귀 2개·TypeScript·변경 모듈 lint 통과.

Docker 첫 실행에서는 기존 핵심 실행·저장·재평가·카드 편집·사용자 카드 검증을 통과한 뒤,
추천용 초안 생성이 `SCENARIO_DRAFT_LIMIT_EXCEEDED`로 거절됐다. 앞선 fixture가 초안을 남긴 문제이며
제품의 초안 1개 제한을 바꾸지 않고 테스트 소유 초안을 공개 삭제 API로 정리한다.
두 번째 실행에서는 테스트 삭제 요청의 `If-Match: 9`가 기존 따옴표 포함 ETag 계약에 맞지 않아 400이었다.
이를 `If-Match: "9"`로 수정했으며 제품 API는 변경하지 않았다. 재실행 결과는 아래에 기록한다.

**최종 Docker 재실행 통과**: `BUILD SUCCESSFUL in 2m 48s`, 공개 HTTP E2E 1개/실패 0.
PostgreSQL·Redis·Kafka와 Auth/Gateway/Financial/Simulation/Notification 실제 프로세스를 격리 실행했다.
`RECOMMENDATION_PUBLIC_VERIFIED`에서 동기 opt_01M2WH31GCN159C0P8E4SJQJMJ,
비동기 opt_01M2WH32V6CR3Y943G8H9N8KA3, job_01M2WH3272KV3EPM24VQ1ATVG9 확인.
반복 2회·3개월 간격·요청 정책 보존, 승인 전 원본 불변, 명시 승인 후 Preview version 6,
기존 결과 불변·오래된 승인 409·다른 매장 404·대기 취소 200·완료 후 취소 409를 검증했다.
기존 핵심 실행/저장/재평가·추적·사업장 격리도 함께 통과했다. 테스트 소유 서비스만 재시작하고 정리했다.

재현 명령(Java 21, 기존 UTF-8 compile init script, Gradle `--no-parallel --max-workers=2`):

```text
gradlew :simulation-service:test
gradlew :gateway-api:test --tests '*CardGatewayTest' --tests '*CardOpenApiContractTest' --tests '*OpenApiSpecTest' --tests '*SimulationJobRoutingTest' --tests '*RestScenarioSimulationJobTest'
gradlew :financial-service:baselineE2e -PcoreE2e=true -PrecommendationE2e=true
node node_modules/vitest/vitest.mjs run
node node_modules/typescript/bin/tsc -b
node node_modules/oxlint/bin/oxlint
node node_modules/vite/bin/vite.js build
```

## 문서 및 변경 경계

CARD·OPT·JOB 공개 계약, Event 입력 동결 설명, Spec/계획, 프로토타입 연결 예외를 함께 갱신한다.
기존 Job JSON 입력과 결과 저장 구조를 사용하므로 신규 DB migration/ERD 구조 변경은 없다.
고정 아키텍처 파일과 서비스 소유권은 변경하지 않는다. 247의 다른 작업은 수정하지 않는다.

## 한계

공유 배포·실제 AI 제공자·브라우저 픽셀 인수는 수행하지 않는다. 로컬 합성 자료와 실제 서비스 HTTP 검증을 구분한다.
기존 lint 경고 5개와 큰 번들 경고는 남아 있다. 자동 재평가 운영 설정은 바꾸지 않는다.
사용자 커밋·푸시 요청으로 검증 문서를 함께 발행 준비한다. 원격 MR 생성·병합·배포는 하지 않는다.

## Develop 통합 후 발행 검증

사용자 승인으로 Develop `552977da`(247 / FE-006)를 로컬 병합했다. 충돌은 CURRENT_STATE 한 곳이며 양쪽 기록을 보존했다. 프로토타입 문서와 OpenAPI 타입 자동 병합도 확인했다.
관련 프론트 25개 파일·209개 테스트, TypeScript·lint·Vite build 통과. 기존 경고 유지.
Docker 추천 공개 HTTP E2E 재실행 성공(3분 14초). Financial V31 포함 50개 테이블 적용 상태에서 추천 동기/비동기·전체 회차·정책 보존·명시 승인·Preview·취소·격리와 기존 핵심 실행 경로 통과.
기존 Simulation 전체 1,922건·Gateway 43건 결과는 병합 전 검증이며 이번에 전체를 반복 실행하지 않았다.

## 재충돌 해결 — Develop c7170b0d

300 / FE-010 충돌 해결 요청에 따라 289 / BE-041 시험 사업장 허용 목록 변경을 통합했다.
충돌은 CURRENT_STATE만 발생해 양쪽 기록을 유지했다. E2E와 이벤트 문서는 양쪽 변경이 자동 병합된 것을 확인했다.
이번 실행: AutomaticReevaluationGateTest·TwinUpdatedReevaluationTest·OperatingProfileServiceTest·OperatingProfileServiceTrackBTest·OptimizationJobExecutorTest 총 85건, 실패·오류 0.
동일 Gradle 실행에서 실제 Docker 추천 공개 HTTP E2E 통과(전체 명령 2분54초). 전체 회차·정책·명시 승인·타 매장404·대기취소200·완료취소409 및 기존 핵심 경로 확인.
프론트는 이번 병합에서 바뀌지 않아 이전 209개·타입·lint·build 결과를 재실행 결과로 보고하지 않는다. 운영 설정은 배포하지 않았다.

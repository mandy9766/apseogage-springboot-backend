# S15P21A308-279 / BE-031 — 저장 카드의 실행 전 입력 검증

상태: 승인된 내부 증분 구현·검증 완료, 공개 API/전체 BE-031은 후속 · 2026-09-11 · 담당 박재명

## 범위와 근거

사용자가 다음 담당 업무와 **277 로컬 병합 후 진행**을 승인했다. Develop `3ab405f`에서
만든 279 브랜치에 277 `adfaaa7`을 로컬 병합(`47f9834`)하여 기존 Snapshot/저장 검증을 재사용한다.
278/BE-030의 프리셋·금액 파서는 다시 구현하지 않는다. 이후 사용자가 커밋·푸시를 승인했으며,
아래 최신화 절의 277 수정본과 Develop을 함께 반영한다. MR 생성·병합은 별도 요청 대상이다.

근거: [FR-SCN-004·009·014·017·020·023·030](../requirements/FR-SCN.md),
[BR-034](../requirements/BR.md), [BE-031](../요구사항%20정의서.md#work-be-031),
[CardEffect](../api-spec/card-effect.md), [v6 §4·5·8·9](../api-spec/prototype-v6.md),
[277 Spec](2026-09-10-card-crud-be029.md).
고정 아키텍처의 Simulation 카드 도메인/자체 스키마 경계를 유지한다.

## 승인된 내부 증분

- `CardExecutionValidator`는 저장 `CardSnapshot`과 호출자가 고정 Twin에서 얻은 기준월을 받는다.
  날짜는 시스템 현재 월로 추정하지 않는다. 결과는 입력 문제 목록이며 HTTP DTO/실행 허가증이 아니다.
- `CardInputValidator`의 숫자·단위 검증과 누락 필드 판정을 재사용한다. 꺼진 카드/효과는
  실행 검사에서 제외하되 원본 값·순서·잠금을 변경하지 않는다. 저장 시 INCOMPLETE 허용은 유지한다.
- 누락 금액/비율/기간/확인/분모는 `INCOMPLETE_CARD_EXISTS`로 식별한다. 명시적 0은 보존한다.
  구형 입력인지는 호출자가 확인한 카드 ID별 명시적 provenance로 받는다. 한 버전에 구형과
  신규 카드가 섞일 수 있으므로 시나리오 전체에 단일 값을 적용하지 않고, 미제공 값도 추정하지 않는다.
  null이라는 이유만으로 새 초안을
  구형으로 단정하지 않으며, 구형의 누락 유형/분모/기간 메타데이터는 재확인 대상으로 반환한다.
- 회차 시작 월 중복·회차 겹침·기준월 포함 12개월 초과를 `INVALID_EXECUTION_MONTHS`로 식별한다.
  비연속 시작 월과 인접한 회차는 허용한다. AUTO_PLACED의 시작 월은 허용 목록 안이어야 한다.
  구형 `allowedMonthStart/End`가 남아 있으면 `allowedMonthRangeReview` 문제로 반환한다.
  구형 범위를 새 목록으로 펼치거나 범위/목록 중 하나를 임의 우선하지 않는다.
- 켠 효과의 상대 시작/기간도 같은 12개월 범위를 검사한다. FIRST_EXECUTION은 가장 이른 회차,
  EACH_EXECUTION은 각 회차를 기준으로 검사한다. 기간을 자르거나 입력 월을 자동 이동하지 않는다.
- 내부 `CardValidationService`는 검증된 사업장/매장 scope로 현재 Snapshot을 읽고 예상 버전을
  비교한 후 카드별 입력 문제를 반환한다. 저장/새 버전 생성/Job 발행은 하지 않는다.
  이 사전 점검은 후속 실행 접수 시의 원자적 버전 확인을 대체하지 않는다.

## 남는 경계

전체 BE-031 완료가 아니다. Twin 분모·범위 해석, 자동/수동 원가 중복의 component/driver 판정과
명시 합산 확인, RANGE/특수 효과의 실행 의미, Engine 변환과 Preview 버전 검증은 후속 계약 대상이다.
분할 결제 객체의 숫자·필수 조합은 기존 검증을 재사용하지만 실제 지급 달력은 이번 상대 효과
기간 검사와 별개다. installmentMonths를 durationMonths로 바꾸거나 지급 말월을 추정하지 않는다.
문제 목록이 비었다고 `canExecute=true`나 READY를 새로 발급하지 않는다. 실제 실행에서 이 검사를
사용하려면 동일 고정 Twin/ScenarioVersion, 원가 검증과 함께 연결해야 한다.

발행 전 확인한 Develop `cbc7fb1`에는 카드 라이브러리와 AUTH-I01 READY·권한 조회 구현이 있다.
CARD/SCN 공개 계약은 REVIEW,
현재 Gateway 공개 CARD 경로는 없다. 이번 증분은 HTTP 경로를 임의 생성하거나 내부 API를 FE에서
직접 호출하지 않는다. UI·고정 아키텍처·Event·DB migration은 변경하지 않는다.

## 검증 계획

1. 실패 테스트부터 작성: 누락/0, 켜짐·확인, 구형/신규 분리, 중복/비연속/인접 회차,
   12번째 월·연도 경계·극단 offset, FIRST/EACH_EXECUTION, 허용 월/잠금 보존.
2. 실제 PostgreSQL에서 기존 CRUD로 저장한 미완성/완성 Snapshot을 검증하고 사업장·매장 격리,
   예상 버전 충돌, 읽기 전후 버전/입력 보존을 검사한다.
3. Simulation 전체 테스트와 bootJar를 실행한다. 실제 HTTP/FE 연동 검증과 구분해 기록한다.

## 검증 기록

- 변경 전 Develop 기준 테스트: 635개 중 120개 실패. 최초 원인은 Docker provider 초기화 실패다.
  Docker 시작 로그에서 `dockerInference` stale 소켓 오류가 재발한 것도 확인했다.
  이 실패를 기능 검증 성공으로 보고하지 않았다. 아래 복구 후 전체 검증 결과와 구분한다.
- Docker 종료 후 `Docker/run`, `docker-secrets-engine` 두 임시 소켓 폴더를 각각
  `.stale.be279-20260911` 이름으로 백업하고 재생성했다. 이미지·볼륨·설정은 보존했다.
  재시작 후 엔진 29.6.2 및 기존 컨테이너 4개 healthy를 확인했다. 제품 오류의 영구 수정은 아니다.
- TDD: 입력 검증 14개, DB 서비스 3개가 각각 구현 전 assertion 실패한 뒤 구현 후 통과했다.
- 리뷰 전 전체 실행: `:simulation-service:test :simulation-service:bootJar --rerun-tasks --continue`,
  145개 suite·732개 테스트, 실패/오류/생략 0, JAR 성공(1분 54초).
- 코드 리뷰의 혼합 구형/신규 카드 분류 문제를 카드 ID별 provenance로 보완했다.
  구형 범위 우선순위 추정 방지와 null 유형 예외 처리도 포함했다. 세 경계 사례의 실패를
  재현한 뒤 수정했고 재리뷰에서 추가 P0~P2는 발견되지 않았다.
- 최종 재실행(2026-09-11 14:00 KST): **145개 suite·735개 테스트, 실패/오류/생략 0,
  JAR 빌드 성공(1분 54초)**. 위 전체 Gradle 명령과 Java 21을 사용했다. 새 검증 테스트 16개와
  기존 CRUD에 추가한 DB 서비스 테스트 4개를 포함한다. 기존 deprecated/JVM class sharing 경고는 유지된다.
- `git diff --check` 통과. FE·실제 HTTP 통합은 실행하지 않았다. UI/고정 아키텍처/DB/Event는
  동작·계약 변경이 없어 수정하지 않았고, README·API 오류/초안 설명·CURRENT_STATE를 맞췄다.
  별도 활성 Excel 원본 수정은 이번 코드/실행 증분 범위에 포함되지 않는다.
- 승인된 로컬 병합 `47f9834` 외 신규 기능 커밋·푸시·MR·Jira 상태 변경은 수행하지 않았다.
  원래 폴더의 418 변경과 `ai.zip`의 기존 SHA-256을 확인해 보존했다.

## 커밋·푸시 전 최신화 — 2026-09-11

사용자가 검토 후 278·279의 커밋·푸시를 요청했다. 279의 기존 입력 검증은 보존하고
277 수정본 `5f6a07f`와 Develop `cbc7fb1`을 반영한다. 카드 ID Migration은 V10으로
이동한 수정본을 재사용하고 Develop의 V8·V9를 유지한다. SQL 의미·기존 데이터·ID 범위는 바꾸지 않는다.
별도 구형 개발 DB에서 카드 V8을 이미 적용했다면 이력을 먼저 확인해야 하며 자동 repair/데이터 삭제는 하지 않는다.

코드 리뷰에서 BE-031의 추가 P0~P2는 발견하지 못했다. 앞선 검토용 임시 조합의 817개 테스트는
Develop `0b2d731` 기준이므로 이번 최신화의 실행 결과와 구분한다. 이번 최종 실행은
Java 21의 `:simulation-service:test :simulation-service:bootJar --rerun-tasks --continue`로,
**165 suites · 848 tests, 실패/오류/생략 0 · JAR 성공(1분 52초)**을 확인했다
(2026-09-11 16:28 KST, Develop `cbc7fb1` 기준). PostgreSQL Testcontainers·ArchUnit을 포함한다.
기존 deprecated/JVM class-sharing 경고는 유지된다. 원본 BE-031 Java 파일 6개와 최신 Develop
추가 파일 29개의 Git blob 보존, V1~V10 정합성, `git diff --check`를 확인했고 재리뷰도 통과했다.
실제 HTTP·FE·공유 DB 적용과 전체 BE-031 인수는 후속이다.

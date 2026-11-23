# BE-020 후속 기본 예상 — 구현·검증 기록

## 최종 원격 통합 — cda15571

두 번째 통합을 `f5bf2e7d`에 보존하고 AI 설명·날짜 검증 수정이 추가된 Develop
`cda1557144e789440a2f2722bf9ed35b19a8102d`를 충돌 없이 병합했다. 유입된 19개 파일은
원격 blob과 전부 동일하며 이번 기본 예상·Twin·DB·프런트·API 계약에 추가 수정은 없다.
앞선 전체 4,663건 검증 위에 변경된 요약 검증기와 실제 소비 경로의 집중 검사,
Financial/Simulation bootJar, 프롬프트 Python 검사 및 최종 실제 E2E를 수행한다.
집중 JVM 668건(주요 패키지516 + 추가 정산/카드 영향 소비 경로152), Python 프롬프트30건
모두 실패·오류·생략0. Financial/Simulation bootJar도 갱신 성공했다. 4,663건 전체 실행과
겹치는 집중 검사는 합산하지 않는다. Python 기본 runtime에 pytest가 없어 최초 수집이
실패했지만, 기존 Python3.12/lock동일 pytest9.1.1 환경으로 현재 checkout app 경로를 확인하고
재실행했다. 의존성·lock·다른 작업 환경을 변경하지 않았다.
최종 실제 E2E 1건도 실패·오류·생략0으로 통과했다(1분20초, hold0). 새 artifact의
Auth→Gateway→Financial 승인 저장/Outbox→Kafka→Simulation 계산→공개 카드 적용과
동결 상세/멱등성/과거 결과 보존을 확인했다. Twin2 기준 시각은
`2026-09-17T16:46:23.993257+09:00`, 마지막 월 잔액334,000원이다.
증거는 `publish-integration-third-20260917`의 분리 XML/로그이며, 운영 배포·외부 제공자
호출·원격 CI·공개 SCN 생성부터 SIM-01 전체 인수는 포함하지 않는다.

최종 fetch와 원격 조회에서도 Develop은 `cda15571`로 동일하며 새 작업 브랜치는 아직
원격에 없음을 확인했다. 이번 작업의 신규 migration은 Financial V22/V23·Simulation V25다.
커밋·푸시 승인 범위에 검증 문서도 포함한다. MR 생성·Approve·병합·배포는 수행하지 않는다.
로컬 hook의 grep/head 경로 경고는 남아 있으나 Jira 접두사와 제목은 직접 확인했으며
hook 비활성화/설정 변경으로 우회하지 않았다.

## 추가 원격 통합 — 203ee35b

첫 통합을 `ed538c43`에 보존하고 정산 자동 매칭·Seed1.1.0이 추가된 Develop
`203ee35bc9c969f6934271c8650f7b15ba6f7cbd`를 반영한다. 원격 Financial V21을 보존하고
이번 신규 승인 입력은 V22, 동결 표시는 V23으로 이동했다. 파일 내용은 이동 전과 동일하며,
원격의 기존 migration 52개도 Git blob 대조 결과 변경 0개다. FIN-I31/29와 HTTP 경로,
자동 Twin 갱신·ACTIVE 재평가 비활성은 유지한다.

독립 좁은 통합 검토에서 Critical/Important/Minor 지적 없음. DB 업그레이드 검사는
V21→V23과 기존 V21 이하 checksum/JSON 보존을 확인하도록 기준만 이동했다.
이번 충돌 해소는 생산 코드·프런트 동작을 변경하지 않는다. 새 원격 PublicId가 5개 JVM에
영향을 주므로 서버 전체 빌드·테스트와 실제 E2E를 재검증하고 결과를 아래에 기록한다.
프런트는 첫 통합과 Git diff가 없어 978건 및 타입·lint·빌드 근거를 유지하며 재실행하지 않는다.

추가 통합 서버 전체 실행 성공: `test bootJar --continue --offline` 8분35초,
34개 작업 중 28개 실행/6개 up-to-date. 서비스 테스트는 모두 실제 실행했다.
Auth409 + Financial1880 + Gateway488 + Notification73 + Simulation1813 = 4,663건,
실패·오류·생략 0. 새 Seed1.1.0의 Python 재현성 검사 1건도 통과했다.
이후 원격 `cda15571`의 AI 요약/설명 검증 변경이 확인되어 그 변경의 영향 검사와
최종 bootJar 기반 E2E는 다음 통합에서 수행한다. 아직 푸시하지 않았다.

## 첫 발행 전 통합 검증 — 956babeb

사용자의 커밋·푸시 및 최신 Develop 통합 승인에 따라 구현 보존 커밋 `877df265`에
Develop `956babeb`를 통합했다. 아래 이전 단계의 미커밋·원격 미반영 서술은 당시 이력이다.
Financial 신규 migration을 V21/V22로 이동하고 FIN-I31 승인 저장으로 문서 ID 충돌을
해결했다. 기존 원격 migration 51개는 내용 변경 없이 보존했다. 독립 통합 리뷰 지적 없음.

- JVM 실제 실행: Financial 1,840 + Gateway 487 + Notification 73 + Simulation 1,813
  + Auth 409 = 4,622건, 실패·오류·생략 0. 첫 offline 실행의 Auth 메일 의존성 캐시 누락은
  기존 Gradle 저장소에서 다운로드한 뒤 Auth 테스트·bootJar로 검증했다.
- 전체 `test bootJar --continue --offline` 최종 확인 성공, 34개 작업 up-to-date.
  이는 4,622건을 다시 실행했다는 뜻이 아니다.
- 프런트 전체 978건/78파일, 타입·lint·빌드 통과. 기존 lint 4경고와 Vite chunk 경고 유지.
- 실제 Auth/Gateway/Financial/Simulation 및 PostgreSQL/Redis/Kafka E2E 1건 통과.
  Twin2 승인 저장→계산 성공, 12개월 말 잔액 334,000원, 카드 변경분, 동결 상세,
  멱등 재시도·과거 원본/설정 변경 불변을 검증했다. 새 Auth V5의 필수 컬럼 누락으로
  최초 fixture 준비가 실패해 CAFE/999를 추가한 뒤 재실행했다. 생산 코드·assertion 변경 없음.
- 브라우저: 실제 로그인/매장 선택→온보딩 안내→저장된 자료 분석 결과→가정 모달/진단을
  확인했다. 초기 완료 Job이 선택한 Twin1의 2026-08 상세는 입금 5,000/출금 500/순현금
  4,500원, 10건의 8+2 페이지, 출금 필터 5건과 월 합계 불변을 확인했다. Twin2 저장·성공은
  HTTP E2E 근거이며 이번 브라우저에서 반복하지 않았다. AI 서비스 미기동의 요약 오류 안내도
  구분했다. 임시 탭/Vite를 종료하고 E2E hold를 정상 해제했다.

증거: 로컬 `publish-integration-20260917`의 서비스별 XML·로그. 원본 HTML 동일도·외부
제공자·운영 배포·원격 CI·공개 SCN부터 SIM-01 전체 흐름은 미검증이다.
푸시 직전 Develop이 `203ee35b`로 전진하면서 정산 매칭 V21이 추가되어 추가 통합이 필요하다.
이 절은 `956babeb` 통합 근거이며 새 기준 검증은 후속 절로 분리한다.

## 이전 구현 완료 상태 — 2026-09-17 (원격 통합 전)

승인한 7개 작업의 로컬 구현·각 작업 독립 리뷰·전체 변경 리뷰·최종 수정 재검토를 완료했다.
전체 리뷰의 중요 2건/경미 2건과 검증 문구 1건을 수정했으며, 마지막 독립 재검토는 전부 해결·
수정분의 새 중요 결함 없음이다. 커밋·푸시·MR·배포·Jira 변경은 하지 않았다.

가정 확인 → 새 Twin 원자 저장 → Outbox/Kafka → Simulation 기본 예상 → Gateway/화면 →
동결 월별 상세를 실제 격리 서비스와 인증된 개발 앱에서 확인했다. 최종 수정 영향 검사는
백엔드 189건·실제 연동 E2E 1건·프런트 72건 모두 실패/오류/생략 0이다. 아래 전체 백엔드
4279건 및 프런트 698건 기록은 후속 집중 검사와 겹치며, 최종 상태에서 전체를 한 번에 다시
실행한 결과로 합산하거나 표현하지 않는다. 타입 검사·빌드도 최종 변경 후 통과했다.

최신 확인 원격 Develop `baeced70`은 병합하지 않았다. 후속 통합 시 원격 변경·신규 migration
번호·생성 API 타입을 다시 대조해야 한다. 외부 금융/본인인증 제공자·운영 배포·공개 SCN 생성부터
SIM-01까지 전체 경로는 미검증이다. 원본 HTML의 브라우저 열기가 거부되어 화면 동일도 99%는
주장하지 않는다. 아래 과정 기록의 ‘진행 중/후속’은 해당 단계 당시 상태이며 이 절이 최종 상태다.

## 범위

- 사용자 승인 설계: [승인 가정·비동기 기본 예상·동결 상세](../specs/2026-09-17-baseline-completion-be020.md).
- [구현 계획](../specs/2026-09-17-baseline-completion-be020-plan.md), 시작 Develop `c6131bf0`.
- 브랜치 `feature/be-baseline-completion-S15P21A308-259`, 전용 worktree `be259-baseline`.
- 자동 Twin 갱신/ACTIVE 자동 재평가 기본 비활성 유지. 운영 DB·외부 금융 쓰기·커밋·푸시·MR·배포는 수행하지 않는다.

## 변경 전 기준 확인

아래는 후속 기능의 완료 검증이 아니라 구현 시작점 확인이다. 이전 MR의 테스트 총계를 재사용하지 않는다.

| 검사 | 실제 결과 |
| --- | --- |
| `:financial-service:test --tests '*BaselineAssemblerTest'` | Java21, offline, 기존 ASCII build init 사용. `BUILD SUCCESSFUL in 31s`; XML 14건, 실패/오류/생략 0 |
| `vitest run src/features/twin/twin.test.tsx --maxWorkers=2` | 1 file, 41건 통과, 28.05초 |
| 설치된 per-user Docker CLI/엔진 조회 | CLI29.8.0, Server29.8.0 응답. 설정 변경/복구/초기화 없이 확인 |

Docker 최초 sandbox 실행은 실행 접근 거부였으며 이어진 첫 권한 실행은 출력 없이 대기해 취소했다.
다시 `--version`/`info --format '{{.ServerVersion}}'`를 실행해 위 응답을 받았다. 이를 Docker 장애나
DB 통합 테스트 통과로 해석하지 않는다. DB/Testcontainers와 실제 HTTP/Kafka E2E는 각각 별도 기록한다.

## 구현 검증

아래는 승인 가정 도메인, 원자 저장, Simulation 결과, Gateway, 동결 상세, 화면,
전체 통합 검증을 수행한 순서대로 남긴 실제 명령·결과·제한의 기록이다.

### 승인 가정 도메인 — 독립 리뷰 전 검사

2026-09-17, Java21·offline·기존 ASCII build init으로 실행:

```text
:financial-service:test --tests '*ApprovedBaselineProjectorTest'
  --tests '*RevenueForecasterTest' --tests '*BaselineAssemblerTest'
  --offline --no-daemon --max-workers=2 --console=plain
```

`BUILD SUCCESSFUL in 35s`. XML에서 도메인 18건·예측 29건·기존 조립 14건,
총 61건 실패/오류/생략 0을 확인했다. 이 결과는 승인 입력 계산의 좁은 검사이며
DB 저장·비동기 계산·Gateway·화면 통합이 끝났다는 의미가 아니다. 독립 리뷰를 진행한다.

독립 리뷰에서 휴무 확인 처리와 지급 불확실성에 의한 손익 누락 2건을 발견했다.
각각 1건 실패를 재현한 뒤 수정했고, `ApprovedBaselineProjectorTest` 20건 실패/오류/생략 0
(`BUILD SUCCESSFUL in 21s`)을 확인했다. 수정분 독립 재리뷰는 두 건 해결·추가 중요 결함 없음이다.
예측/조립 코드는 이 수정 라운드에서 바뀌지 않아 앞선 검증을 중복 실행하지 않았다.

### Financial 원자 저장 — 독립 리뷰 전 검사

실제 Financial 테스트 HTTP 서버와 격리된 Testcontainers PostgreSQL/Redis로 검사했다.
가정·Twin·기본 예상·Outbox 전체 롤백, 동일 키 재시도와 동시 쓰기, V18→V19 보존,
명시적 생성의 최초 사용자/최소 유지 잔액 고정, 자동 갱신의 계산 문맥 미생성,
승인 기간 만료 시 부분 결과, 원천 인지 시점과 당월 실제 누적의 일치를 포함한다.

```text
:financial-service:test --tests '*ApprovedBaselineStorageTest'
  --tests '*TwinAssumptionHttpTest' --tests '*ApprovedBaselineMigrationTest'
  --tests '*TwinVersion*Test' --tests '*TwinBaselineIntegrationTest'
  --tests '*TwinBuild*Test' --tests '*TwinSnapshot*Test'
  --offline --no-daemon --max-workers=2 --console=plain
```

Java21·동일 ASCII build init 사용. 15 suites 103건 실패/오류/생략 0,
`BUILD SUCCESSFUL in 1m 25s`(2026-09-17 10:46 KST).
후속 자체 점검에서 schema2 당월 실제 누적의 source-known 시점 누락 1건을 재현·수정하고
Storage·Snapshot·AssumptionHttp 37건을 다시 실행해 전부 통과했다(10:49 KST, 1m 6s).
마지막 테스트 전용 보완 2건도 통과했다(10:51 KST, 42s). 37건과 2건은 앞선 검사와
겹치므로 합산한 신규 테스트 총계로 표시하지 않는다.

이 단계는 Financial 저장/API 검증이다. Kafka 전달·Simulation 계산·Gateway 인증 경유·
프런트 전체 경로는 아직 검증하지 않았다. 독립 리뷰 결과는 이어서 기록한다.

독립 리뷰에서 매출 예측 부재 시 확정 고정비 누락, 겹치는 비용 ID의 중복 차감 2건을 발견했다.
두 건을 각각 실패 재현 후 수정했고, POS 없는 지급 상태·기간 조건 및 안전한 정수 범위 초과의
원자 롤백도 보완했다. 최종 Storage 15건 + 기존 BaselineIntegration 15건, 총 30건
실패/오류/생략 0(`BUILD SUCCESSFUL in 48s`, 11:07 KST)을 XML에서 확인했다.
수정분 독립 재리뷰는 두 건 해결, 새 중요 결함/범위 밖 관찰 없음으로 통과했다.
이전 103건 등의 검사와 겹치는 범위이며 서로 합산하지 않는다.

### Simulation 비동기 계산 — 독립 리뷰 전 검사

새 schema2 입력 해석, 기존 schema1 경로, 영속 작업 큐·소유권/lease 회수, 결과 저장,
실패 후 같은 입력 재시도와 내부 SIM-I06/I07 HTTP 응답을 검증했다.

```text
:simulation-service:test --tests '*engine.*' --tests '*baseline.*'
  --tests '*SimulationJob*Test' --tests '*reevaluation.*'
  --tests '*OptimizationRun*Test' --tests '*FlywayMigrationTest'
  --tests '*SimulationStorageMigrationTest.upgradesWithoutRewritingLegacyDataOrV1Checksum'
  --tests '*ArchitectureRulesTest' --offline --no-daemon --max-workers=2 --console=plain
```

Java21·동일 ASCII build init 사용. 이 명령은 104 suites/583건 중 신규 이벤트 오류 분류
1건이 실패했다. 원인을 수정한 뒤 영향받는 baseline 19건을 검사했고, 그중 테스트 대역
설정 문제 1건을 수정해 해당 검사만 재실행하여 통과했다(11:43 KST, 37s).
최종 근거는 영향 없는 565건 + 수정 후 18건 + 마지막 테스트 수정 1건으로 **서로 다른
584건의 통과 기록**이다. 한 번의 584건 일괄 성공으로 표현하지 않는다.

실제 PostgreSQL과 Simulation 테스트 HTTP 서버를 사용했지만 Financial은 로컬 HTTP
fixture였다. Kafka 소비 테스트는 실제 listener와 등록 조건 검사이며 브로커 전체 경로가
아니다. 재시작 회수는 DB의 만료된 RUNNING 작업을 다른 소유자가 가져오는 방식으로 검사했다.
실제 Financial·Kafka·Simulation·Gateway 연결과 브라우저 검증은 최종 통합 단계에 남아 있다.

독립 리뷰에서 HTTP/저장 JSON의 소수 비율 정밀도 손실 1건을 발견했다.
`0.1234567890123456789`가 DB에서 반올림된 값을 재현한 뒤, 새 기본 예상의 원본 바이트
파싱과 저장 입력 재조회에 정확한 십진수 처리를 적용했다. 수정 후 실제 HTTP→저장→재조회→
재시도 및 기존 입력 경로 19 suites/140건 실패·오류·생략 0(11:56 KST, 45s)을 확인했다.
이는 이전 검사와 겹치는 범위다. 수정분 독립 재리뷰는 지적 해결·새 중요 결함 없음으로 통과했다.

### Gateway 승인 저장·결과 합성

2026-09-17 Java21·동일 ASCII build init으로 `:gateway-api:test --offline --no-daemon
--max-workers=2 --console=plain`을 실행했다. 실제 XML은 **45 suites / 418건,
실패·오류·생략 0**이었다. 이 실행에서 실제 OpenAPI도 생성했다(12:30 KST).

인증으로 확인한 최소 유지 잔액 전달, 사용자 입력의 actor/reserve 거부, 같은 버전의
Financial/Simulation 결과 합성, 부분·대기·실패·완료 상태, 과거 고정 잔액 보존,
소수 비율·금액 검증, 명시적 재시도, 두 준비 상태의 일치를 검사했다. 비동기 상태가
같은 버전 안에서 변하므로 TWIN-02/03/05는 `no-store`와 현재 200 본문을 반환하며,
숫자 ETag는 기존 수정 충돌 검사에만 사용한다. 같은 ETag로 PENDING 응답이 유지되는
조건을 재현한 뒤 회귀 검사를 추가했다.

하류는 로컬 HTTP fixture, Auth 권한은 테스트 대역이었다. 실제 전체 인증/서비스 왕복
또는 브라우저 E2E 통과로 해석하지 않는다. 공개 HTTP 성공 본문은 DTO 자체이며
`{data,status,headers}`는 프런트 공유 클라이언트의 내부 래퍼다. 독립 리뷰는 명세 충족·
품질 승인, 중요 지적 없음이었다. 기존 컴파일/JVM 경고가 있어 무경고 출력은 아니다.

### 동결 월별 상세

최초 Financial 검사 4건은 실제 격리 PostgreSQL과 Financial HTTP를 사용했다.
Gateway는 로컬 하류 fixture/Auth 대역으로 신규 상세 2건 + 기존 Twin 23건 + OpenAPI 1건,
총 **26건 실패·오류·생략 0**이었다(12:55 KST, 43초). Financial 원본 변경 후 과거 상세
불변, 월 전체 요약과 필터/페이지의 분리, 마스킹·명시적 null·잘못된 식별자 및 금액 거부를
검사했다. 해당 실행에서 월별 상세를 포함한 실제 OpenAPI를 생성했다.

독립 리뷰에서 baseline이 없는 과거 버전의 조회 차단과, 캡처 시 전체 표시명 적재/행별
UPDATE 두 문제를 발견했다. 과거 버전은 동결 관측 행을 읽고 `INCOMPLETE`로 안내하도록
수정했고, 표시명 캡처는 256개 단위 keyset 조회/JDBC batch 쓰기로 바꿨다.

```text
:financial-service:test --tests '*TwinMonthDetailTest' --tests '*TwinVersionWriterTest'
  --offline --no-daemon --max-workers=2 --console=plain
  -I C:/Users/SSAFY/Desktop/특화프로젝트/reviews/be259-baseline.init.gradle
```

같은 Java21 환경에서 최종 **17건(상세 6 + 버전 writer 11), 실패·오류·생략 0**,
`BUILD SUCCESSFUL in 1m17s`(13:11 KST)를 XML에서 확인했다. 258개의 표시명은 실제 DB에서
256개/2개 두 batch 호출로 저장되며 null·빈 값과 원본 변경 후 과거 불변도 확인했다.
이는 처리량 벤치마크가 아니라 묶음 경계/동작 검사다. 과거 baseline 부재는 실제 1건 실패를
재현했다. 첫 batch 검사의 RED는 상수 부재에 의한 컴파일 실패였고 성능 결함 재현으로
표현하지 않는다. 최종 수정분 독립 재리뷰는 두 지적 해결·새 중요 결함 없음이었다.

기존 검사와 겹치는 범위이므로 4·26·17건을 고유 테스트 총계로 합산하지 않는다.
수정에서 Gateway wire가 바뀌지 않아 Gateway를 중복 재실행하지 않았다. 원본 프로토타입
HTML의 브라우저 열기는 URL 보안 정책으로 거부되어 우회하지 않았으며, 구조/스타일을
파일로만 대조했다. 구현 앱의 화면 검사와 실제 전체 경로 검증은 후속 단계에 남아 있다.

## Task6·Task7 검증 인계

### Task6 화면 검증 인계 (Task7 기록)

Task6 보고서의 기존 실행은 프런트 전체 698건 통과다. 후속 다섯 파일 수정의 최종 확인은
4파일 74건 통과(13:59:55 KST, 7.19초), `tsc -b` 성공, 해당 5파일 oxlint 지적0,
Vite build 성공(326 modules, 735ms)이다. 698/74를 합산하지 않는다. 후속 변경은 실제 응답
정밀 소수 왕복/범위 검증과 같은 버전의 Twin·baseline 상태가 일시적으로 다를 때 제한된 폴링을
유지하는 처리다. 번들500kB 초과 advisory는 남아 있다. Task7은 같은 전체 suite를 증거 갱신만을
위해 재실행하지 않았다. 이후 실제 브라우저에서 발견된 아래 두 수정의 영향 범위를 다시 검사했다.

### Task7 실제 브라우저 결함 수정과 재검증

controller가 실제 로그인한 개발 앱에서 `/diagnosis#month-detail?...version=3&month=2026-08`
새로고침이 `#first`로 바뀌는 문제와 30일 최소 유지 잔액선 중앙이 불투명 면적 뒤에 가려지는
문제를 재현했다. 명시적으로 허용된 좁은 수정만 적용했다. App 별칭 래퍼는 진단 경로의 유효한
월·버전 cursor만 보존하고 다른 별칭/잘못된 cursor 기본화면은 유지한다. SVG는 기준선을 polygon
다음에 그린다. 계산/축/레이아웃은 변경하지 않았다. 실제 App remount 및 response-driven
TwinDiagnosticFlow 회귀에서 각각 의도한 RED를 확인한 뒤 GREEN을 확인했다.

`vitest run`의 routes/twin/TwinMonthDetail 3파일69건 통과(14:34:11 KST 시작,11.97초),
`tsc -b`, 수정4파일 oxlint 및 Vite build 성공(326modules,3.07초). 새로운 전체698건 실행으로
주장하거나 기존 결과와 합산하지 않는다. 앞선 그래프 test fixture의30일/startingBalance 누락은
제품 RED가 아닌 fixture 오류로 분리했다.

controller 재확인: reload 후 user/business/store/version3/month08 및 합계5000/500/4500/10
재조회 유지, 돌아가기 first-flow 정상, reserve2222 점선 전체 표시,390x844 상세의2열 요약·내부
가로스크롤·페이지2 접근 정상, dev error log 빈 배열. 합성 계정의 UI 승인 저장으로 Twin3
(고정비2100/reserve2222)를 만든 것은 아래 자동 E2E의 Twin2 단언 이후 별도 동작이다.
브라우저 상세 기록은 작업 인계의 `browser-verification-results.md`에 controller가 보관한다.
원본 오프라인 HTML 브라우저 접근은 거부되어 원본의 브라우저 비교/동일도는 주장하지 않는다.

### Task7 실제 서비스 경로 (브라우저 hold 전 단언 완료)

전용 `:financial-service:baselineE2e -PbaselineE2eHoldSeconds=1800` task는 기본 test와 분리되고
external-write는 계속 제외한다. 0건 실행이면 실패한다. Financial 테스트 classpath에서 독립된
Auth/Gateway/Financial/Simulation bootJar를 실행하며 서비스 간 production 의존성을 추가하지 않는다.
한 번의 owned PostgreSQL17.11/Redis7.4.11/Kafka4.1.2 환경을 사용한다. 서비스와 infrastructure
호스트 포트는 loopback이며 child 환경은 OS 실행 변수만 허용하고 임시 RSA 키/접속값을 주입한다.
공유 `.env`·개발 스크립트·기존 컨테이너/데이터·운영 키를 사용하지 않았다. Financial은 테스트에서
api/batch를 같은 artifact 프로세스에 활성화하고 Flyway 실행자를 하나로 유지했다. 자동 refresh,
재평가, 원천 동기화/정규화/예정정산 scheduler는 비활성이다. 이는 배포 topology 검증이 아니다.

실제 검증 흐름: 공개 가입→합성 CI 검증 행 setup→Auth 실제 로그인/JWT 발급→공개 사업장 생성→
합성 매장/원천 setup→미인증401/존재하지 않는 매장404→공개 초기 Twin Job202→실제 Kafka worker/polling
SUCCEEDED→TWIN-04 승인 저장200/PENDING→Outbox/Kafka→Simulation SUCCEEDED→TWIN-05 완료.
월별12개·일별30개와 실제 계산 저장 행1개, 공개 최소 유지 잔액999 및 observation INCOMPLETE를
함께 확인했다. 손검산 fixture는 현재 현금10000, 관측 일매출1000, 당일 잔여0, 월 고정비2000이다.
동결 asOf `2026-09-17T14:22:08.163345+09:00`의 첫 달 잔여 유입13000/지급2000,
첫 월말21000, 12번째 월말334000을 기존 엔진 결과와 비교했다.

시나리오는 공개 생성 API가 없어 setup으로만 seed했다. 공개 CARD-02로 1500원 일회 지출 카드
1개(다음 달)를 추가하고 CARD-08을 호출해 첫 월 불변·이후11개월 월말 각각1500 감소를 확인했다.
PREVIEW는 Run 저장 행을 만들지 않는다. 공개 SCN 생성/SIM-01/Result 저장 전체 흐름으로 주장하지 않는다.
2026-08 동결 상세는10건/유입5000/유출500/순현금4500, 페이지8+2와 OUT5건을 확인했다.
원본 금액/설명을 바꿔도 과거 상세가 같았고, Auth reserve를 공개 API로2222로 변경하고 현금 원본을
바꾼 뒤에도 Twin2 baseline과 같은 멱등 키의 최초 저장 응답은 불변이었다. 다른 키/낡은 If-Match409도 확인했다.

초기 실행 오류는 fixture의 모호한 Timestamp import(compile), 잘못 만든 store_/cfe_ 식별자,
사업장 If-Match 고정값이었다. 각각 canonical 공개 ID 생성/응답 ETag 사용으로 수정했다. 제품 결함
RED나 production fix로 계산하지 않는다. 마지막 실행은 위 단언을 모두 마친 후 controller의
개발 앱 확인용 bounded hold를 제공했고, 확인 완료 후 해제했다. `BUILD SUCCESSFUL in 15m25s`,
전용 XML1건 실패/오류/생략0(905.712초, hold 포함). 소유 프로세스·컨테이너만 종료했다.
JWT/token/실제 계좌 원문은 이 기록에 포함하지 않는다.

### Task7 전체 백엔드 실행과 회귀 검사 보정

Java21/offline/동일 ASCII init으로 `test bootJar --no-daemon --max-workers=2 --console=plain`을
실행했다. 모든5모듈 test가 실제 실행됐고 bootJar는 Notification을 생성하고 나머지4개 변경 없는
artifact를 up-to-date로 확인했다. `BUILD FAILED in9m49s`: 아래3개 기존 검사 기대값 오류다.

| 모듈 | suites | tests | failures | errors/skipped |
| --- | ---: | ---: | ---: | --- |
| Auth | 38 | 384 | 0 | 0/0 |
| Financial | 266 | 1750 | 2 | 0/0 |
| Gateway | 46 | 420 | 0 | 0/0 |
| Notification | 8 | 73 | 0 | 0/0 |
| Simulation | 283 | 1652 | 1 | 0/0 |

전체641suites/4279건 중4276건 통과다. Financial의 FlywayMigrationTest 및
RecurringPatternStorageMigrationTest가 V19 신규2테이블을 빼고37개를 기대해 실제39개와 달랐다.
Simulation ScenarioStorageMigrationTest는 V10 당시 checksum과 비교하면서 신규V25만 제외하지
않았다. root 사전 snapshot/범위 승인 후 기존 guard를 유지하며 숫자/신규V25 제외만 갱신했다.
전체 XML은 `C:/Users/SSAFY/AppData/Local/Temp/codex-be259-baseline/task7-full-20260917-1436/`
아래 모듈별 디렉터리에 따로 보존했다.

같은 환경의 후속 명령은 Financial `test --tests '*FlywayMigrationTest' --tests
'*RecurringPatternStorageMigrationTest'`, Simulation `test --tests '*ScenarioStorageMigrationTest'`,
Financial `baselineE2e -PbaselineE2eHoldSeconds=0`만 실행했다. `BUILD SUCCESSFUL in3m9s`,
최종 XML은 Financial9+50, Simulation1, 실제 E2E1건으로 전부 실패/오류/생략0이다.
`task7-final-20260917-1447/{financial-service-test,simulation-service-test,financial-service-baselineE2e}`에
별도로 보존했다(위와 같은 temp상위 경로). 전체 중 영향 없는4219건 + 최종60건 = 서로 다른
일반 백엔드4279건의 통과 근거다. 한 번의 전체 all-green 실행으로 주장하거나 중복60건을 더하지 않는다.
실제 E2E는 별도1건이며 browser hold 실행과 같은 테스트다.

최종 E2E는 asOf `2026-09-17T14:50:22.640219+09:00`/Twin2/12번째월334000을 다시 확인했다.
fixture 카드월은 frozen asOf에서 파생하고 optional hold marker는 실행별 UUID경로여서 이전
marker에 영향받지 않도록 보완했다. 이전 파일 삭제는 하지 않았다. 최종 hold0은 대기 분기를
실행하지 않으며, 첫 실행에서만 실제 bounded hold/release를 확인했다. 두 성공 실행의 소유한
6개 컨테이너는 종료 후 exact ID필터 조회0행이다. 전체 검사는 external-write를 제외했고 자동
refresh/재평가 기본값, 과거 migration48개 content hash, 고정 아키텍처는 유지했다.

### Task7 계약·DDL 대조

Gateway `/v3/api-docs`의 Twin/Baseline schema30개와 당시 생성 OpenAPI를 비교해 drift0이었다는
내용은 구현자의 당시 관찰 기록이다. live raw JSON·비교 스크립트·출력을 보존하지 않아 독립
재검증할 수 없다. 생성 문서도 이후 Gateway 테스트에서 다시 생성되어 당시 비교의 동결 사본이
아니다. 생성 TypeScript의 승인 세트/상태/readiness/월별 상세 필드도 대조했다.
Financial의 FIN-I28/29와 Simulation SIM-I06/07 경로가 실제 OpenAPI에 존재했다. 성공 본문은
DTO 자체다. 기존 FINANCIAL_TWIN_UPDATED 토픽/schema1 및 선택 baselineCalculation 문맥은 유지한다.

`git ls-tree c6131bf0`의 기존 migration48개와 현재 `git hash-object` 결과를 비교해 변경0을 확인했다.
새 Financial V19/V20, Simulation V25만 적용한다. `git diff --check`는 exit0이며 Git의
LF→CRLF 안내만 있었다. 고정 HTML/기존 병합 Spec을 수정하지 않았다.
ERD CREATE TABLE 재집계는 core12/financial36/simulation25/notification10=83이다. 실제 fixture
Flyway 적용 DB(히스토리 테이블 제외)는 core13/financial39/simulation27이며, 기존 누락 차이를
이번 변경으로 무관하게 채우지 않았다. 영향받은 실제 열 수는 동결 현금20, 수동Job27, 승인 세트5,
멱등요청6, 계산16이다. ERD/소유권에 같은 신규3테이블 및 V20 표시 필드를 반영했다.
`rg --files docs -g '*.xlsx' -g '*.xls' -g '*.csv' -g '*.tsv'`는 결과가 없어 활성 문서 workbook은 변경하지 않았다.

## 구현 중 해석한 경계와 변경 비용 (총 12개 판단)

승인 설계의 모호한 지점은 다음처럼 해석했다. 별도 팀 공통 READY 승인이나 운영 반영을
뜻하지 않는다. 실제 검증과 한계를 함께 확인한 뒤 다른 의도라면 해당 경계를 조정해야 한다.

1. 계절성은 기존 비음수 배수이고, 승인 성장률은 기준월 0회·다음 달 1회부터 최근 수준에
   적용한다. 기준월 즉시 성장 반영이 의도였다면 적용 시점과 입력 안내를 바꿔야 한다.
2. 불완전한 당일 POS는 잔여 매출 0원의 근거가 아니다. 당일 잔여 매출 또는 모순 없는
   휴무 확인이 필요하다. 보수적인 만큼 사용자의 확인 단계가 하나 늘어난다.
3. 기존 예정 출금과 새 비용의 관계를 알 수 없으면 계산 준비를 막는다. 날짜·금액으로
   자동 대사하지 않아, 실제로 독립적인 흐름도 명시적 관계 확인 전에는 부분 상태일 수 있다.
4. TWIN-04는 전체 승인 세트가 필요하다. 구 REVIEW의 추세/원가율만 보내는 쓰기는 422이며,
   영향받는 계획 ID는 미열거 null이다. 구 초안 클라이언트가 있다면 요청을 갱신해야 한다.
5. 부분 입력은 저장되지만 NOT_REQUESTED이고, 월별 준비가 된 명시적 요청만 PENDING과
   계산 이벤트를 만든다. 자료 부족도 실패 작업으로 표시하려면 상태/이벤트 정책 변경이 필요하다.
6. 기본 예상은 최초 계산 문맥, 일반 카드 Job은 그 요청의 승인된 사용자/최소 잔액을 쓴다.
   모든 사용에서 Twin당 동일 잔액을 강제하려면 기존 Job 접수/비교 정책을 변경해야 한다.
7. 승계한 가정의 승인 기간이 새 12개월을 덮지 못하면 과거 가정을 보존하고 SYSTEM 부분
   결과로 남긴다. 자동 연장하지 않으므로 일부 유효한 기간도 재확인 전에는 실행하지 않는다.
8. Simulation에 아직 행이 없어도 Financial이 계산을 요청했다면 공개 상태는 PENDING이다.
   전달 전용 상태가 필요하면 enum 확장이 필요하며, 지연은 제한된 폴링 후 지연으로 안내한다.
9. 과거 상세의 없는 공개 ID는 null이다. 비공개 PK는 정렬에만 사용한다. 과거 행 개별 편집/
   링크가 필요해지면 별도 공개 식별자 전략을 결정해야 한다.
10. TWIN-08 재시도 응답은 상태/재시도 가능 여부뿐이다. 호출자는 선택 버전을 유지하고
    같은 버전을 다시 조회해야 하며, 결과 동봉이 필요하면 응답 계약을 확장해야 한다.
11. TWIN-02/03/05는 같은 숫자 ETag여도 현재 200 본문을 반환한다. 수정 충돌 토큰은 유지하지만
    조건부 캐싱의 전송량 절감은 포기한다. 캐싱이 필요하면 표현별 validator를 별도 설계해야 한다.
12. schema2는 동결 12개월의 confidence를 모두 검증하고 최저 등급(LOW < MEDIUM < HIGH)을
    일별·월별 엔진의 실행당 단일 등급으로 사용한다. 관측 confidenceLevel은 검증·보존하며
    예측 등급을 대신하지 않는다. 전부 HIGH는 HIGH, HIGH/MEDIUM 혼합은 MEDIUM, 하나라도
    LOW이면 LOW다. 기본 예상·일반 카드 소비에 공통이며 schema1은 유지한다. 비용은 더 높은
    등급인 월도 전체 최저 등급으로 표시된다는 점이며, 개별 월 메타데이터를 받는 엔진은 별도 확장이다.

## 2026-09-17 15:30 KST · 최종 리뷰 지적 4건 수정 및 집중 재검증

이번 파동은 전체 리뷰의 Important 2건/Minor 2건과 존재하지 않는 매장 증거의 표현만 보완했다.
기존 11개 해석·전체 검증 이력은 유지하고 예측 신뢰도 집계 판단을 12번에 추가했다.
수정 후 독립 재검토에서 네 지적과 검증 문구 수정이 모두 해결됐고 새 중요 결함은 없었다.

- `ApprovedBaselineMetadata`는 파생 availableCash의 양·음 JS 안전 정수 경계를 저장 트랜잭션
  안에서 검증한다. 0-2000-9007199254740991=-9007199254742991을 기존 VALIDATION_ERROR로
  거절하고 버전·승인·멱등 요청·Outbox가 추가되지 않는 실제 DB 테스트를 확인했다.
  정확한 -9007199254740991과 +9007199254740991은 허용한다. null/0/clamp 의미는 유지한다.
- `ApprovedBaselineInputAdapter`는 위 12번 규칙을 적용한다. HIGH/MEDIUM 관측 헤더와 LOW
  동결 행을 두 엔진·일반 HTTP Snapshot 소비에서 검사하고 Gateway가 LOW를 보존하는 것도
  확인했다. Gateway 생산 코드에 등급 보정 로직을 추가하지 않았다.
- `BaselineAssumptions`에 taxReserveAmount, monthlyGrowthRate, currentDay, 비용 amount/rate,
  두 대체 참조의 nullable schema를 명시했다. 실제 OpenAPI와 프런트 타입을 재생성했고
  필수 non-null 필드는 유지했다. `OpenApiSpecTest` 및 TypeScript 계약 단언이 이를 검증한다.
- TWIN-04 관련 이벤트 표를 원자 Twin/FINANCIAL_TWIN_UPDATED Outbox 및 조건부
  baselineCalculation 문맥으로 바로잡았다. 기존 E2E의 임의 미존재 매장404는 타인 소유의
  실재 매장 접근 거절 증거가 아니므로 해당 표현도 정정했다. 이 추가 시나리오는 실행하지 않았다.

원본 XML을 덮어쓰지 않고 새 증거 경로
`C:/Users/SSAFY/AppData/Local/Temp/codex-be259-baseline/final-fix-20260917-1519/`에 보존했다.
Java21 및 ASCII Gradle init은 위 Task7과 동일하다. 모든 Gradle 호출을 순차 실행했다.

| 실행 | 실제 결과 | XML 위치 |
| --- | --- | --- |
| Financial RED: 파생 현금 underflow 저장 | 1건/실패1, 예외 없이 저장되어 실패, exit1 | financial-red/ |
| Simulation RED: 어댑터 | 29건/실패5, 관측 헤더 등급 사용, exit1 | simulation-red/ |
| Gateway RED: OpenAPI+등급 합성 | 2건/실패2, exit1. OpenAPI null 누락1과 테스트 readiness fixture 오류1 | gateway-red/ |
| Financial GREEN: ApprovedBaselineStorageTest+TwinAssumptionHttpTest | 18건, 실패/오류/생략0, exit0 | financial-green/ |
| Simulation GREEN: 승인 어댑터+기본 예상 HTTP/계산/listener | 51건, 실패/오류/생략0, exit0 | simulation-green/ |
| Gateway GREEN: OpenApiSpecTest+BaselineCompletionGatewayTest+TwinGatewayTest | 43건, 실패/오류/생략0, exit0 | gateway-green/ |
| 기존 Simulation Snapshot/월별 정규화 | 77건, 실패/오류/생략0, exit0 | legacy-green/ |
| 최종 실제 baselineE2e hold0 | 1건, 실패/오류/생략0, exit0 | e2e-green/ |
| 영향 프런트 assumptions/dialog/twin | 3파일72건, 실패/오류/생략0, exit0 | frontend-green.xml |

백엔드 일반 집중 검사189건과 E2E1건은 별개이며 기존4279건 전체 실행과 합산하지 않는다.
Gateway 합성 테스트의 첫 readiness fixture는 daily=false여서503이었고, 기존 valid fixture와
동일하게 daily=true 및 daily:null을 전달하도록 수정했다. 제품 RED로 주장하지 않는다.
생성 전 `tsc -b`는 nullable 타입 단언7개에서 TS2344로 실패(exit1)했고 생성 후에는 통과했다.

생성 명령은 frontend에서 `node node_modules/openapi-typescript/bin/cli.js
../backend/gateway-api/build/openapi.json -o src/shared/api/schema.d.ts`다(exit0).
보존된 `openapi.json` SHA256은 `3AB5DD04E6616B7D2D90ED675229F79153AD6625ED10ADC738FECEBA2E52227B`,
`schema.d.ts`는 `C2DC74EDEB2E77032D55E623668D5724FA2B4B6938C5F4F1D3EEAFE3259C7D57`이다.
이는 이번 MockMvc `/v3/api-docs` 생성 증거이며 과거 live 비교 원문을 복구한 것이 아니다.
생성기는 일부 Twin schema 순서도 옮겼고 수동 generated 편집은 하지 않았다.

최종 frontend `tsc -b`→Vite build, 수정한 테스트의 oxlint/Prettier 모두 exit0이다.
Vite326modules/2.62초, 기존500kB 청크 경고는 남는다. Java deprecated API/CDS 및 기존 테스트
출력도 있어 무경고 전체 실행으로 표현하지 않는다. 최초 sandbox Gradle 실행은 캐시 접근 문맥에서
distribution 다운로드/getsockopt 권한 오류로 종료했으며 승인된 환경에서 같은 검사를 정상 실행했다.

최종 E2E는 `:financial-service:baselineE2e -PbaselineE2eHoldSeconds=0`으로 BUILD SUCCESSFUL
in1m22s,19tasks(7실행/12up-to-date)였다. 변경된 Financial/Gateway/Simulation bootJar를 생성하고
Auth artifact는 up-to-date로 사용했다. 실제 JWT→승인→Outbox/Kafka→계산→CARD-08→동결 조회에서
Twin2, asOf `2026-09-17T15:29:23.303445+09:00`, 12번째 월334000원을 확인했다.
hold0이므로 대기/release 분기는 재실행하지 않았다. UI 동작을 바꾸지 않아 브라우저를 재시작하지 않았다.

정확한 전체 명령·수정 경로·RED/GREEN 출력은 로컬
`.superpowers/sdd/2026-09-17-baseline-completion-be020-plan/final-fix-report.md`에 기록했다.
이번에는 전체4279/698 재실행, 공유 DB/외부 제공자, 공개 SCN-SIM 전체 흐름, 배포/원격 CI를 검증하지
않았다. Windows 전용 E2E launcher, UNKNOWN 표시 등 기존 비차단 관찰은 그대로 남는다.
기존 migration·고정 아키텍처·병합 Spec·root ledger/package·Git index/이력/remote는 변경하지 않았다.
최종 `git diff --check`는 exit0이며 LF→CRLF 안내가 있었다. 수정 전 snapshot의 SHA256 비교로
이번 파동의 기존13경로 변경과 새 final-fix-report.md만 확인했다.

### 인계 직전 최종 상태 확인

독립 재검토 후에는 완료 상태·증거 목록만 갱신하고 생산 코드를 변경하지 않았다.
`HEAD=c6131bf014ff4739cc612047a367d4319265b528`, staged 경로0,
`git diff --check` exit0을 확인했다. 기존 migration48개 content hash, 고정 아키텍처와
앞선 병합 Spec2개는 그대로다. 신규 계약/설계/계획/검증 문서4개의 로컬 파일 링크17개는
대상이 모두 존재한다(문서 내부 anchor 검사는 아님). 작업 폴더와 리뷰 증거는 보존한다.

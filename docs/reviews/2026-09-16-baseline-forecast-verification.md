# BE-020 / #259 — 기본 예상 구현·검증 기록

- 최초 기준: `aaf60572ce3337ae4aefa301b743bb54888c904a`. 통합 기준: 최신 조회 Develop `f47735fd`.
- 작업: `feature/be-baseline-forecast-S15P21A308-259` 전용 worktree.
- 설계: [승인 Spec](../specs/2026-09-16-baseline-forecast-be020.md), [실행 계획](../specs/2026-09-16-baseline-forecast-be020-plan.md).
- 현재 상태: **내부 구현·전체 테스트/빌드·최종 통합 코드 리뷰 통과**. 실제 원천 완전성·공개 연결은 아래 미완료 경계를 따른다.
- 권한: 로컬 구현·테스트 및 작업 보존 커밋/Develop 통합 후, 사용자가 **#259 작업과 검증 문서의 커밋·푸시를 추가 승인**했다. MR 생성·병합·Jira 수동 변경·배포는 범위 밖이다.

## 공개 연결 확인 결과

| 연결점 | 확인한 실제 코드 | 이번 작업 경계 |
| --- | --- | --- |
| 버전 생성·FIN-I01 | Financial `TwinSnapshotController`의 내부 POST/GET | 같은 버전의 기본 예상 저장·조회 연결 |
| 최초 분석·진단 저장 | `diagnostic_snapshot` 기존 DDL, 최초 분석 수치용 공개 운반 계약 없음 | 불변 분석 자료 저장까지. 공개 API ID를 임의로 만들지 않음 |
| TWIN-05 | 공개 명세는 `engineVersion`, `dailyRisk`, `monthlyRisk`, `minimumReserveAmount`도 요구 | Financial 숫자만으로 완성 응답을 조작하지 않음. 같은 Twin의 Simulation 결과 및 Auth 설정 연결 필요 |
| Gateway Twin 공개 경로 | 기준 Develop에 해당 Controller 없음 | 내부 응답 구현을 브라우저 연결 완료로 표시하지 않음 |
| 기존 프런트 | `onboarding.tsx`의 `LF_DATA`, `/dashboard`의 `DashboardPreview`, 진단 예시 화면 | 공개 응답·위험 조립 계약이 준비되지 않아 샘플 숫자를 실데이터처럼 교체하지 않음 |
| 자동 생성 | `TwinVersionWriter`의 명시적 생성 경로. 자동 트리거/이벤트는 BE-019 | 새 스케줄러·Job 소유권 변경 없음 |

카드 미리보기·시뮬레이션·운영 유형/최적화는 동일한 `TwinSnapshotPort.ProjectionInputs`를 사용한다.
새 매출·운영비 분모를 어댑터에만 보관하지 않고 실제 소비 경로에 전달하는 것이 검증 대상이다.
현재 원격 브랜치에 구현된 AI 공개 라우팅은 Twin 수치 공개 계약의 대체가 아니다.

작업 중 fetch에서 Develop이 `e349e4cd`로 전진했다. 추가분은 #443 AI 4종 Gateway 공개 라우팅이며
Financial·Simulation 구현 및 Financial migration은 바뀌지 않았다. AI-15 `/diagnostics/summary`는
문장·인용 지표 요약 계약으로, TWIN-05 위험 조립이나 최초 분석 전체 응답을 대신하지 않는다.
위 확인 시점에는 새 Develop을 병합하지 않았다. 이후 `e159b2e2`까지 전진했으며 #267 Twin 버전 관리,
#441 카드 효과 연결, #253 백테스트, #252 결과 검증이 추가됐다. 사용자가 현재 작업 보존용 로컬 커밋과
이 Develop의 로컬 병합을 승인했다. V14/source_type 중복 해소 및 #267 트랜잭션 보존을 검증했고,
자동 갱신 설정은 기본 비활성을 유지한다. 기존 시점의 테스트 결과는 병합 후 통과 근거가 아니다.

Financial 독립 리뷰 보완 뒤 승인 범위 안에서 로컬 통합 커밋 `e15e0515`를 만들었다.
다시 fetch한 Develop `f47735fd`는 CARD-09 AI 요약 관련 33개 파일 변경이며 Financial/V14/V15와
이번 Simulation 기존 수정 대상에 겹침이 없었다. 추가 로컬 통합 커밋 `71ee3bb7`은 그 원격 변경을
수정 없이 보존했다. 충돌·whitespace 오류가 없음을 확인했으며 신규 경로를 포함한 전체 실행 검증은
후속 Simulation 검증 대상이다. **푸시·원격 MR 병합은 하지 않았다.**

로컬 Git commit-msg hook에서 `grep`·`head`를 찾지 못한다는 환경 경고가 발생했으나,
명시한 Jira 키 포함 커밋 제목으로 커밋은 생성됐다. 이 작업에서 hook·전역 Git 설정은 바꾸지 않았다.

기본 비활성 재점검: Financial refresh 설정은 false지만 기존 Simulation
`FinancialTwinUpdatedListener`는 공용 Kafka consumer 설정만 확인했다. 따라서 수동 Twin 생성의
Outbox까지 포함해 자동 재평가가 기본 차단됐다고 말할 수는 없었다. 사용자 요청대로 별도
명시적 opt-in 조건을 추가하고 context 테스트로 일반 Job 수신과 분리해 검증한다.
기존 큐의 Job 취소나 배포 환경 변경은 이번 범위가 아니다.

## #267 통합 요청 대조

| 사용자 확인 요청 | 실제 반영 | 확인 근거 |
| --- | --- | --- |
| 양쪽 V14 충돌 | BE-019 V14 유지, BE-020 V15 분리 | Develop 대비 기존 V14 SQL diff 없음, 실제 PostgreSQL migration 테스트 |
| `source_type` 중복 | V14의 추가만 유지, V15에서 제거 | V14/V15 SQL 검색 및 migration 통과 |
| 공통 Writer | REPEATABLE_READ + REQUIRES_NEW 재시도/멱등 처리 안에 기본 예상 저장 연결 | `TwinVersionWriter`의 baseline → 입력 지문 → Outbox 순서, 오류 시 버전·기본 예상·진단·요청·Outbox 동시 롤백 테스트 |
| 과거 버전 보존 | 현재 원본으로 과거 예상을 덮어쓰지 않음 | 같은 버전 재조회/재시도, TEXT 가정만 변경, 동일 Import 재처리 테스트 |
| 자동 동작 비활성 | Financial refresh false 보존; 자동 재평가 Listener 별도 opt-in 추가 | 미설정/false/명시적 true/공용 Kafka false context 검증. 일반 Job과 기존 수동 생성 Outbox는 보존 |

## 입력 품질에 관한 경계

- POS 일별 행의 존재는 모든 결제 채널·일자의 수집 완전성 증명이 아니다. 확인 가능한 관측일 기반 근사와 완전 수집 기반 검증을 구분한다.
- 입금은 매출이 아니다. 정산 수수료율은 공제 비율이며 순정산을 현금 유입에 넣고 같은 수수료를 현금 유출로 다시 차감하지 않는다.
- 하나의 원재료비율만으로 모든 변동비·운영비·세금이 확정된 것으로 보지 않는다.
- 현재 원천에는 대출 일정, 모든 비용 지급 조건, 세금 준비금, 수집 완전성의 확인 경로가 부족하다. 부분 전망 제공과 12개월 현금 시뮬레이션 준비 상태는 다르다.
- 미래 현금 합계를 월말로 배치한 입력은 월별 잔액 계산용이다. 일별 위험에 사용하지 않는다.
- WAPE 분모는 계산 계약대로 `sum(abs(actual))`다. 음수 환불 실적을 보존하며 실제 절댓값 합계가 0인 경우에만 미산출한다.

## 실행 환경

Java 21, Gradle 8.14.4, 기존 로컬 캐시를 사용한다. 명령은 `gradlew.bat`이 있는 worktree 루트에서 실행한다.
로컬 init script는 산출물 디렉터리만 ASCII 경로로 바꾼다. 저장소의 빌드 설정이나 테스트 제외 조건은 변경하지 않는다.
PostgreSQL/Redis 통합 검증은 기존 Testcontainers를 사용한다. 외부 은행 실거래/운영 DB 쓰기는 실행하지 않는다.

## 실행 결과

| 검증 | 현재 관측 결과 |
| --- | --- |
| 구현 전 기준 테스트 | Financial Twin 24건 + Simulation 월별 정규화 24건 = 48건, 실패·오류·생략 0. 신규 기능 검증이 아님 |
| 신규 매출 예측기 | 보완 후 26건, 실패·오류·생략 0. 독립 리뷰 및 해당 보완 재검토 통과 |
| Financial 불변 저장·부분 상태·진단 | 리뷰 보완 뒤 최종 전체 1,661건 통과. 아래 시점별 기록 참조 |
| Simulation 계약·실제 소비 경로 | 집중 159건 및 전체 1,572건 통과. 소비자 독립 리뷰 승인 |
| 관련 모듈 전체·bootJar | 최종 Financial 1,661 + Simulation 1,572 = 3,233건 및 두 bootJar 통과 |
| 브라우저/공개 API E2E | 미실행. 위 공개 연결 조건 미해결 |
| 원격 CI·배포·외부 금융 실호출 | 미실행 |

각 검증 완료 시 실제 명령·새로 실행된 XML 건수·실패 및 미실행 사유를 아래에 추가한다.
UP-TO-DATE 재사용 결과는 새 실행 건수로 계산하지 않는다.

### Develop 병합 전 작업 보존 시점

집중 실행 `:financial-service:test --tests '*Twin*' --tests '*Baseline*' --tests '*RecurringPatternStorageMigrationTest'`
결과는 144건 중 실패 27건, BUILD FAILED다. 초기 BaselineAssembler 7건과 PostgreSQL/Jackson 저장 1건 통과 뒤
테스트 범위를 넓힌 결과이며 **완료본이 아니다**. 실패는 기존 테스트 FK 정리 순서 23건, 마이그레이션 테이블 수 1건,
신규 통합 검증 3건(동결 대사 상태 응답 불일치, 원천 fixture 제약 위반, 예외 변환 assertion)으로 분류했다.
이 실패를 숨기거나 테스트를 제외하지 않고 #267 병합 후 수정·재검증한다.

보존 커밋 `52d4df6f` 뒤 `e159b2e2`를 `--no-commit --no-ff`로 병합했다. 충돌은
`TwinVersionWriter`, `TwinRepository`, FR-TWIN 담당 행 3곳이었다. 담당 행은 #267과 #259의
변경을 모두 보존했다. BE-019 V14의 SQL 및 api/batch/환경 예시 비활성 설정은 Develop과 같다.
BE-020 마이그레이션은 V15로 옮기고 `source_type` 추가를 제거했다. 조회한 원격 참조 11개에는
Financial V15가 없었으나 다른 작업자의 미푸시 예약까지 검증한 것은 아니다.

병합 후 첫 집중 DB 검증은 11건 중 2건 실패였다. 원본 POS 변경이 변경 감지에 포함되지 않는 경우와
동결 대사 상태를 응답에 전달하지 않는 경우를 재현했다. 정상 저장 9건에는 REQUIRES_NEW에서의
fixture 가시성, 계산 실패 시 롤백, 동일 버전 진단 중복 방지가 포함된다. 이후 수정·재검증 결과를
통과 근거로 별도 기록하며, 이 중간 실패 결과를 완료로 표시하지 않는다.

### 매출 예측기 1차 검증

`--tests '*RevenueForecasterTest'`, 2026-09-16T05:20:42Z XML 기준 25건 통과, BUILD SUCCESSFUL.
빈 구현으로 12개월 골든 기대값이 실패하는 것을 먼저 확인했고, 부분 관측일과 휴무일 환불도 실패 테스트 후 구현했다.
평탄 매출·요일 패턴·감쇠 추세·과거 관측 가능 시각·누락/0원/휴무·당월 누적·윤년·오버플로우·승인 계절 요인을 검증했다.
실제 장기 예측 정확도 검증이나 실제 POS 연결 완전성 증명을 뜻하지 않는다.

독립 리뷰에서 주요 결함은 발견하지 못했다. 학습 근거가 없는 경로의 `currentMonthComplete`가
실제 수집 완전성과 무관하게 false가 되는 메타데이터 문제는 별도 회귀 테스트로 보완했다.
9월 1일 당일 자료만 완전하고 과거 학습 이력이 없으면 예측 배열은 여전히 비어 있으나
당월 수집 완전성은 true다. 해당 테스트의 실패를 확인한 뒤 수정했다.
2026-09-16T05:28:23Z 새 XML은 **26건, 실패·오류·생략 0**, BUILD SUCCESSFUL 18초다.
독립 재검토에서도 이 변경에 따른 추가 결함은 발견하지 못했다.

### Develop 통합 후 Financial 전체 검증

2026-09-16 15:24 KST, `:financial-service:test :financial-service:bootJar --offline --no-daemon --max-workers=2 --console=plain`
(위 로컬 init script 사용) **BUILD SUCCESSFUL, 5분 25초**. 새 XML 255개 suite를 합산해
**1,654건, 실패·오류·생략 0**을 확인했다. 첫 전체 실행에서는 기존 테이블 수 기대값 35가
V15 적용 후 36과 달라 1건 실패했고, 실제 스키마에 맞춰 수정한 뒤 재실행한 결과다.
테스트를 제외하거나 Docker 통합 검증을 생략하지 않았다.

이 실행과 별개의 독립 코드 리뷰에서 다음 2건이 발견되어 보완 중이다. 통과한 테스트 건수가
이 경계의 정확성까지 보증하는 것은 아니다.

- 기한이 지났거나 정확히 `asOf`에 도달했지만 아직 미입금인 예정금: 임의로 0원/입금 완료로 취급하지 않고 현금 예상을 `INCOMPLETE`로 내려야 한다.
- TEXT 가정: 실행 가능한 정책이 아니더라도 원래 값을 내부 동결 근거와 변경 지문에 보존해야 한다. 외부 응답에 원문을 추가하거나 임의로 계절성 정책으로 해석하지 않는다.

보완 후 회귀 검증과 Simulation 소비자 검증은 별도 기록한다. 현재 전체 통과 기록은 보완 전
Financial 통합본의 결과이며, 최종 브랜치 전체 통과 또는 공개 서비스 연결 완료의 근거로 사용하지 않는다.

독립 리뷰 보완 1차: 실제 실패 **7건 중 6건**을 확인한 뒤 수정해 같은 집중 테스트 7건이 통과했다.
미입금 IN/OUT의 `asOf` 직전/동일 경계, 이미 대사된 흐름과 실제 0원 대조군, TEXT 가정의
동결·비노출·텍스트만 변경 시 새 버전 생성을 검증했다. 이어서 `*Twin*`, `*Baseline*`,
`*RecurringPatternStorageMigrationTest`를 실행해 **180건 / 26 suite, 실패·오류·생략 0**을
확인했다(15:35 KST, BUILD SUCCESSFUL 1분 53초). 최종 전체 재실행은 이후 별도 기록한다.
수정분만 대상으로 한 독립 재검토는 두 Important 지적 모두 해소, 새 Critical/Important 결함 없음으로
승인했다. Financial 입력 수집/조립기의 긴 행은 읽기 편의 개선 사항으로 최종 리뷰에 전달했다.

### Simulation 월별 소비 집중 검증

단계별 실패를 먼저 확인했다. 최초 어댑터/대사 상태 6건 모두 실패, 소비 경로·기본 OFF 18건 중
7건 실패 후 구현했다. HTTP 모양 입력을 실제 RestClient/Jackson으로 읽는 테스트와 37개 잘못된
계약 입력 등을 포함한 어댑터 53건이 통과했다. 확대 125건 통과 뒤 실제 비율 카드까지 넣은
159건에서는 fixture의 BUTTERFLY 실행 기준 오류 4건을 발견했다. 기존 검증 규칙을 유지하고
fixture만 FIRST_EXECUTION으로 고친 뒤 **159건 / 23 suite, 실패·오류·생략 0**을 확인했다
(15:59 KST, BUILD SUCCESSFUL 66초).

주요 골든:

- 월초 100 + 실제 20 = 현재 120, 잔여 30이면 월말 **150**. 170이 아니며 기존 예정/반복 항목을 중복 전개하지 않는다.
- 실제 소비 경로: 1,000,000 − 직접 비용 100,000 + 매출 2,000,000의 10% − 운영비 400,000의 10% = **1,060,000**.
- 미리보기, 일반 Worker, 검색 없는 운영 유형 평가, 동기/비동기 최적화 및 DB에 저장된 후보 목표까지 같은 기준을 사용한다.
- 일별 최소 유지 잔액 100,000과 월별 매출 기반 목표 200,000을 구분한다. 기존 Auth 설정 출처를 바꾸지 않는다.
- 자동 재평가 flag 미설정/false에서는 해당 Listener만 없고, 명시적 true에서는 공용 Kafka 조건도 충족해야 한다. 일반 Job 수신은 별도 기존 조건을 유지한다.

실제 PostgreSQL과 엔진 및 loopback HTTP JSON 전송 검증이다. 배포된 Financial → Simulation 호출,
Kafka → 계산 전체 E2E, 실데이터 완전성 검증 또는 공개 브라우저 연결을 실행한 것은 아니다.
최종 집중 실행 필터는 `*RestTwinSnapshotClient*`, `*OperatingProfileServiceTest`,
`*AutomaticReevaluationGateTest`, `*SimulationJobWorkerCardEffectsTest`, `*ScenarioPreviewServiceTest`,
`*OperatingProfileUserContextTest`, `*SimulationJobWorkerUserContextTest`다.

이후 소비자 독립 리뷰는 Spec·코드 품질 모두 승인했으며 수정 요청은 없었다.
`--rerun-tasks` 전체 실행의 Simulation XML은 **1,572건 / 268 suite, 실패·오류·생략 0**
(16:05 KST)이다. 이 중간 확인 시점에는 Financial 전체 테스트가 진행 중이었다.
이어 확인한 전체 명령의 최종 결과는 다음 절과 같다.

## 최종 통합 실행 — 2026-09-16 16:06 KST

소스를 15:59 KST에 고정한 뒤 다음 명령을 실행했다. 이후 이 기록 갱신까지 코드·설정·테스트 변경은 없다.

```powershell
$env:JAVA_HOME='C:/Users/SSAFY/Desktop/특화프로젝트/.codex-tmp/be231-java21/jdk-21.0.12.1+1'
$env:GRADLE_USER_HOME='C:/Users/SSAFY/.gradle'
./gradlew.bat :financial-service:test :simulation-service:test :financial-service:bootJar :simulation-service:bootJar --rerun-tasks --offline --no-daemon --max-workers=2 --console=plain -I 'C:/Users/SSAFY/Desktop/특화프로젝트/reviews/be259-baseline.init.gradle'
```

**BUILD SUCCESSFUL 6분 52초, 14개 task 모두 실행.** 새 XML을 직접 합산했다.

| 모듈 | tests | suites | 실패 / 오류 / 생략 | XML 갱신 시각(KST) |
| --- | ---: | ---: | --- | --- |
| Financial | 1,661 | 255 | 0 / 0 / 0 | 16:06:43 |
| Simulation | 1,572 | 268 | 0 / 0 / 0 | 16:05:25 |
| 합계 | **3,233** | **523** | **0 / 0 / 0** | |

실제 PostgreSQL/Redis Testcontainers 검증을 포함한다. Financial bootJar 129,245,418 bytes,
Simulation bootJar 97,716,491 bytes이며 같은 실행의 16:00:25~26 KST 산출물이다.
고정 아키텍처 및 BE-019 V14 SQL은 Develop f47735fd와 차이가 없고 미해결 Git 충돌도 없다.
`git diff --check`는 통과했으며 LF/CRLF 변환 안내만 있었다. 브라우저/배포/Kafka 전체 E2E와
외부 은행 실호출은 수행하지 않았다. 최종 통합 코드 리뷰 결과는 별도로 아래에 기록한다.

최종 독립 리뷰는 전체 변경(추적 파일 53개와 신규 Simulation 파일 3개)을 읽고
**Critical/Important 없음, 승인 범위의 내부 구현은 병합 가능한 상태**로 판단했다.
FIN-I01의 오래된 범위 검증 설명은 문서만 수정한 뒤 별도 재검토에서도 해소를 확인했다.
남은 Minor는 Financial 입력 수집/조립기의 긴 행을 읽기 쉽게 정리하는 제안이며 현재 계산 결함은 아니다.
리뷰 뒤 코드·설정·테스트는 변경하지 않아 전체 테스트를 문구 수정 때문에 반복 실행하지 않았다.
최종 관련 문서 8개/로컬 링크 98개에서 누락 0, whitespace 오류 0을 확인했다.

이는 승인된 제한 범위의 검토 결과이며 #259 전체 완료나 실데이터/공개 서비스 준비 완료 승인이 아니다.
로컬 보존/통합 커밋은 `52d4df6f`, `e15e0515`, `71ee3bb7`이다. 이후 Simulation 연결·자동 재평가
기본 OFF·최종 문서 변경은 이 최초 인계 시점에 미커밋으로 보존했고 index는 비어 있었다.
해당 시점에는 푸시·MR 생성/병합·Jira 상태 변경·배포·운영 migration을 하지 않았다.
이후 사용자가 커밋·푸시를 승인했으며 발행 전 재검증은 아래 후속 기록으로 구분한다.
전용 worktree와 검토 기록은 계속 보존한다.

## 커밋·푸시 승인 후 재검증 — 2026-09-16 16:35 KST

사용자의 명시적 커밋·푸시 요청 후 origin을 다시 fetch했다. Develop은
`f47735fd19d2419e7db492bb195353090820ba23`이며 이미 HEAD에 포함돼 있었다.
#259 원격 작업 브랜치는 조회 시점에 없었다. 작업 관련 코드·설정·테스트는 앞선 통합 검증과 같다.

제한된 실행 환경의 첫 시도는 Gradle 캐시의 wrapper lock 파일 접근 거부로 테스트 시작 전에
종료했다. 권한을 받아 같은 명령을 다시 실행했고 **BUILD SUCCESSFUL 9분 15초, 14개 task
모두 실행, exit 0**을 확인했다. 테스트 제외·Docker 재시작·데이터 초기화는 하지 않았다.

| 모듈 | tests | suites | 실패 / 오류 / 생략 | 새 XML 갱신 시각(KST) |
| --- | ---: | ---: | --- | --- |
| Financial | 1,661 | 255 | 0 / 0 / 0 | 16:35:46 |
| Simulation | 1,572 | 268 | 0 / 0 / 0 | 16:33:49~50 |
| 합계 | **3,233** | **523** | **0 / 0 / 0** | |

실제 PostgreSQL·Redis Testcontainers 포함이며 두 bootJar도 새로 생성됐다(16:27:15 KST).
앞선 실행과 테스트 수를 합산하지 않는다. 고정 아키텍처와 V14의 Develop 대비 변경 없음,
관련 문서 8개의 로컬 링크 98개에서 누락 0, 조회한 origin ref의 Financial V15 중복 없음,
미해결 Git 충돌 없음도 재확인했다. 원격 조회는 미푸시 migration 예약까지 보증하지 않는다.

발행 대상은 검토한 #259 변경과 관련 문서뿐이다. 로컬 하네스·검토 scratch·빌드 산출물은
제외한다. MR 생성/병합·Jira 수동 변경·배포·운영 DB 적용·공개 E2E는 수행하지 않는다.
푸시 성공 여부는 실행 뒤 원격 branch SHA와 로컬 HEAD를 비교해 인계한다.

## 문서 정합성

사용자 인계 요청과 live Jira #259 확인 결과를 반영해 BE-020 구현 담당을 박재명으로 맞춘다.
통합 요구사항·FR-TWIN·FR-NORM·BR의 담당 행과 업무 배정표만 수정하며, 요구사항 행동·API 명세 책임자·다른 업무 배정은 유지한다.
이 변경은 Jira 상태·Sprint·SP 변경이 아니다. 현재 docs 아래에서 유지되는 XLSX/XLS 대응본은 발견하지 못했다.

이번 변경 문서는 BE-020 Spec/계획/검증/CURRENT_STATE, FIN-I01 및 계산 보완안/TWIN 구현 메모,
ERD·스키마 소유권·Event 생명주기, 담당 배정 관련 FR/BR/통합 정의서다. 고정 아키텍처와 기존
병합 Spec, 공개 API 상태/명세 책임자, 최종 프로토타입·UI는 변경하지 않았다. 새 공개 DTO가 없어
프런트 생성 타입도 이번 변경으로 다시 생성하지 않았다. 통합한 Develop의 기존 변경은 보존했다.

## 구현 중 적용한 판단과 한계

1. WAPE 분모는 환불을 포함한 실제 매출 절댓값 합계다. 현행 계산 계약을 따르며, 다른 정의가 필요하면 검증 지표/모델 선택을 재검토해야 한다. 원본 매출은 변경하지 않는다.
2. 부분 POS 관측은 LOW 근사 예측에만 사용한다. 전 채널 완전 수집으로 간주하지 않으며, 관측 편향이 있을 수 있다.
3. 대사 상태 UNKNOWN/누락/미지원인 예정금은 일별 실행에서 거부한다. 실제로 사용할 수 있는 자료여도 근거 보완 전 보수적으로 실행이 막힐 수 있다.
4. 기한이 지났거나 정확히 asOf인 미지급 금액은 현금 예상을 INCOMPLETE로 만든다. 임의 지급일을 만들지 않으며, 해결 근거가 없으면 예상을 실행할 수 없다.
5. TEXT 가정 원문은 내부 입력/변경 감지에만 보존하고 실행·외부 노출하지 않는다. 계산에 쓰지 않는 텍스트 수정도 새 버전을 만들 수 있다.

# 고대영 완료 이슈 재검토 — Claude 추가 작업 이후

검토일: 2026-09-11 오후(KST)
기준: `Develop` / `origin/Develop` = `cbc7fb1` (fetch 후 차이 0/0).
이전 기준: `0312796`, [1차 기록](2026-09-11-ai-completed-review.md).
최초 범위: 고대영 담당 완료 이슈의 변경 코드·기존 테스트·계약·재현 점검. 이후 사용자의 "수정도해줘" 요청으로 F01~F04를 수정했다. 커밋·푸시·MR·Jira 변경 없음. 아래 최초 발견 기록과 마지막 수정 이력을 구분한다.

## 판정

**최초 검토:** Jira 완료 18건 중 298·341·295에서 F01~F04를 발견했다. 기존 테스트 통과와 새 반례 재현이 동시에 성립했다. **후속 수정:** F01~F04를 모두 수정했고 각 하자마다 회귀 테스트를 남겼다 — 제품 코드를 `cbc7fb1` 상태로 되돌리면 Java 17건·Python 1건이 실패하고, 수정본에서는 백엔드 2,217건·AI 101건이 통과한다. 아래 수정 이력의 검증 결과를 현재 상태로 본다. 이전 커밋 `cbc7fb1`만 체크아웃하면 수정 사항이 없으며, 현재 작업 브랜치의 미커밋 변경을 보존해야 한다.

## Jira 상태와 변경 추적

로그인된 [담당자 필터 보드](https://ssafy.atlassian.net/jira/software/c/projects/S15P21A308/boards/15402/backlog?assignee=712020%3Af663a175-9336-4f02-a358-9490cf425f6f)를 읽어 확인했다. 아래 번호는 모두 S15P21A308 프로젝트다.

| 번호 | 상태 / 검토 결과 |
|---|---|
| 294 | 새로 완료. AI-06 결과 설명 Controller·조회·생성·검증이 추가됨. `b69eeb6` 및 후속 reader 통합 테스트 확인 |
| 295 | 새로 완료. 금융 안전정책·fallback 추가(`5e7b349`). F03/F04 발견 후 수정(미커밋) |
| 298 | 새로 완료. 세 경로의 1회 재생성·짧은 HTTP timeout 추가(`7530f11`). F01 발견 후 수정(미커밋) |
| 341 | 새로 완료. 마스킹·오류 처리·감사 로그. F02 발견 후 수정(미커밋). 정규식 마스킹은 이름·주소 전체를 검출하지 않는다는 제한이 코드에 명시됨 |
| 421 | 새로 완료. 이전 수정 및 AI-06 reader PK 노출 보완(`67e4566`) 반영 확인 |
| 422 | 새로 완료. PublicId 접두어 레지스트리 동기화(`b03108f`). 현재 백엔드 테스트 통과. 원격 CI 실행 결과는 별도 미확인 |
| 425 | 새로 완료. MR 본문의 다른 Jira 키가 자동 Done 전환을 유발하는 문제를 컨벤션에 기록(`ee57bb5`, JIRA_GIT_CONVENTION.md §MR 본문 규칙). 문서 반영 확인, 자동화 자체 수정 아님 |
| 340, 391, 404, 407, 408, 409, 413, 414, 415, 417, 419 | 기존 완료 11건 유지. 변경 영향 경로·전체 백엔드/AI 회귀 및 계약 검사 수행. 391/404/409/415에는 F01/F03/F04의 공통 경로 영향이 있음 |

296, 392, 393, 394, 314, 350, 351, 352 및 컨테이너 이슈 284/299/310은 보드에서 미착수 상태다. 새 기능을 구현하지 않았다. 이 목록은 현재 보드 노출 항목 기준이며 프로젝트 전체/과거 스프린트의 완전한 이력 수집은 아니다.

## 이전 기록에서 달라진 구현

- 294는 이제 완료 상태다. 이전 설명의 "시뮬레이션 결과 설명 미완료"를 현재 상태로 인용하지 않는다.
- SimulationResultReadTool은 현재 연결된 `simulation_job`의 `j.twin_version_no`로 공개 버전을 조회한다. 이전 검토에서 사용한 **FIN-I01 왕복으로 PK를 얻는 방식은 현재 구현이 아니다.** 이를 되살리지 않는다.
- timeline은 `MONTHLY`와 `data_type='SCENARIO'`로 읽는다. 261/263의 실제 저장 변경까지 반영되어 있다.
- 298은 처음/재생성 HTTP 클라이언트를 분리했다. 챗봇 시작 여유는 24초/14초, 읽기 timeout은 20초/10초다. 다만 F01 때문에 코드 없는 불일치에서 이 분기가 깨졌고, 아래 후속 수정에서 고쳤다.
- 대화 DB 저장을 추가한 변경은 발견하지 않았다. 외부 상권 실제 어댑터·챗봇 프런트 연동은 별도의 미착수 업무이며 완료로 간주하지 않는다.

## 최초 발견 하자 — 수정 전 재현 근거

### F01 · P1 · 코드 없는 불일치가 재생성으로 인식되지 않는다 — 298

위치:
- `backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation/ai/chat/domain/ChatSafeContext.java:53`
- 같은 서비스 `ai/explanation/domain/ExplanationSafeContext.java:62`
- `backend/financial-service/src/main/java/com/ssafy/apseogage/financial/ai/summary/domain/SafeContext.java:60` 및 Simulation 복제본

세 타입 모두 `retryWith(List.of()).isRetry()`가 **false**다. `isRetry()`를 mismatched 목록의 비어 있음으로 판단한다. SummaryVerifier는 확정 시점이 없는데 날짜가 언급되는 경우 등에서 불일치지만 코드가 빈 결과를 만들 수 있다. 298 Spec에도 "코드 없이 재생성"이 명시되어 있다.

영향: 2차 호출이 첫 호출의 긴 클라이언트를 선택하고 수정 지시도 빠진다. 챗봇은 재생성 여유 14초만 확보했는데 연결+읽기 최대 22초 경로를 사용한다. 진단 요약·결과 설명도 짧은 timeout을 사용하지 않는다. 실제 지연/40초 초과를 네트워크로 재현한 것은 아니며, 잘못된 분기 선택을 재현하고 timeout 영향은 호출 코드로 확인했다.

수정 방향: 재생성 여부를 목록과 독립적으로 표현한다. 가짜 지표 코드를 만들지 않는다. 세 타입/복제본/HTTP 어댑터 및 코드 없는 불일치의 서비스 회귀 테스트를 함께 확인한다.

### F02 · P1 · 요청자가 정한 JSON 필드명이 로그에 남는다 — 341

위치: `ai/ai-service/app/main.py:61`.

`RequestValidationError.errors()[].loc`를 그대로 이어 로그에 남긴다. extra field의 이름도 클라이언트 입력이므로 필드 이름에 개인정보·토큰 등을 넣으면 값 마스킹과 무관하게 노출된다. 합성 marker만 쓴 로컬 FastAPI 요청에서 **400, FIELD_IN_LOG=True, FIELD_IN_RESPONSE=False**를 확인했다. 실제 개인정보/키나 외부 LLM은 사용하지 않았다.

수정 방향: 알려진 스키마 경로만 허용하고 미지 필드명은 고정 표기로 대체하거나 오류 종류/개수만 기록한다. 값뿐 아니라 필드명도 로그 미노출 테스트에 포함한다.

### F03 · P2 · 문단 내 서로 다른 문장으로 금융상품 권유 오탐 — 295

위치: 두 서비스의 `ai/summary/application/SafetyPolicyGuard.java`, Simulation 기준 151/192행.

다음 두 문장을 목록의 별도 원소로 주면 통과하지만, 하나의 body 원소에 합쳐 주면 폐기된다.

> 대출 상환이 몰려 있습니다. 절세 방법을 알아보세요.

정책은 "같은 문장 안에서 금융상품+권유"를 요구하지만 실제로는 **목록 원소 전체**를 검사한다. LLM body는 문장 하나만 담도록 강제되지 않으므로 정상 설명의 표현 형식만 바뀌어도 결과가 달라진다.

수정 방향: 문장 경계를 고려하되 소수점·날짜·개행 등 정상 표기 회귀를 함께 검증한다. 문자열 원소를 문장으로 간주하는 설명/테스트도 보완한다.

### F04 · P2 · 숫자 오류와 안전 위반이 동시 발생하면 즉시 폐기 정책을 건너뛴다 — 295/298

최초 확인은 코드 추적이었다(당시 실행 반례 없음). 후속 수정에서 세 서비스 모두 실행 반례를 테스트로 고정했다. 위치: DiagnosticsSummaryService 182~202행, ResultExplanationService 168~181행, ChatAnswerService의 verification.passed 분기.

안전 검사는 숫자 검증 통과 후에만 실행된다. 따라서 두 문제가 동시에 있는 첫 답변은 안전 위반 사유를 남기지 않고 재생성한다. 이는 295의 "동시 발생 사유 둘 다 기록" 및 298의 "안전 위반은 즉시 폐기, 재생성 제외"와 다르다. 위반 초안이 사용자에게 직접 노출됨을 의미하지는 않는다.

수정 방향: 두 판정을 모두 수행하고 안전 위반의 폐기 우선순위를 명확히 적용한다. 각 서비스에서 숫자 불일치+금융상품 권유를 함께 반환하는 생성기를 사용해 호출 횟수 1회와 사유를 검증한다.

## 재현 및 검증 기록

### 최초 검토 시점 (수정 전)

- `./gradlew.bat test`: BUILD SUCCESSFUL. 24 tasks 중 3 실행/21 up-to-date. XML 합계 **2,197건, 실패·오류·skip 0** (Auth 209, Financial 997, Gateway 160, Notification 42, Simulation 789). 미변경 모듈은 캐시 판정 포함이다.
- `uv run --frozen pytest -q`: **100 passed**, Starlette/httpx deprecation 경고 1건.
- `npm ci --no-audit --fund=false` 이후 `npm run test`: **34 files / 425 tests passed**. `npm run typecheck`, `npm run lint`, `npm run build` 통과. 500 kB 초과 번들 경고는 남아 있으며 이번 검토 범위에서 변경하지 않았다.
- `node docs/reviews/tools/validate-ai-contract-parity.cjs`: **43개 공유 파일 일치**.
- OpenAPI JSON에서 임시 파일로 타입 생성 후 현재 schema.d.ts와 비교: **SCHEMA_MATCH**.
- 실제 GMS·상권 API·배포 E2E·운영 DB 업그레이드는 미실행. 필요한 외부 권한을 새로 사용하거나 키를 읽지 않았다.
- CodeGraph 없음: Git 차이·rg·호출 코드·테스트로 대체했다.
- 최초 검토는 임시 Java source launcher 프로브와 TestClient 로그 수집으로 F01~F03을 재현했다. 그 프로브(`docs/reviews/tools/AiCompletedReviewProbe.java`)는 수정과 함께 **삭제했다** — 아래 회귀 테스트가 같은 반례를 자동 실패 판정으로 고정하므로 저장소에 수동 실행 스크립트를 남기지 않는다.

### 수정 후 (현재 작업 트리)

빨강 확인 — 제품 코드만 `cbc7fb1`로 되돌리고(`git stash push -- backend/*/src/main ai/ai-service/app`) 새 테스트를 실행했다. 신규 회귀는 모두 실패한다.

```bash
./gradlew :financial-service:test --tests '*DiagnosticsSummaryServiceTest*' --tests '*SafetyPolicyGuardTest*' --tests '*AiServiceSummaryGeneratorTest*'
```

- Financial: **81 tests, 7 failed** — 문단 오탐 3건(F03), 동시 위반 1건(F04), 코드 없는 재생성 1건 + Safe Context 계약 1건(F01), 어댑터 재생성 지시 1건(F01).
- Simulation(`SafeContextRetryFlagTest`·`SafetyPolicyGuardTest`·`ChatAnswerServiceTest`·`ResultExplanationServiceTest`·`AiServiceClientContractTest`): **118 tests, 10 failed** — 세 Safe Context 3건(F01), 어댑터 2건(F01, 짧은 timeout 포함), 동시 위반 2건(F04), 문단 오탐 3건(F03).
- AI: `pytest -k does_not_log_field_name` **1 failed**(F02).

초록 확인 — 수정본을 되돌려 놓고 다시 실행했다.

- `./gradlew :financial-service:test :simulation-service:test --rerun-tasks`: BUILD SUCCESSFUL. Financial **1,005건**, Simulation **801건**, 실패·오류·skip 0.
- `./gradlew test` 전체 XML 합계 **2,217건, 실패·오류·skip 0** (Auth 209, Financial 1,005, Gateway 160, Notification 42, Simulation 801). Auth·Gateway·Notification은 입력 미변경으로 Gradle up-to-date 판정이다.
- `ai/ai-service`에서 `.venv/Scripts/python.exe -m pytest -q`: **101 passed**, deprecation 경고 1건.
- 프런트 코드·공개 API 스키마가 바뀌지 않아 직전 검토의 프런트 425건·typecheck·lint·build 검증은 반복하지 않았다.
- `git diff --check` 통과.

## 최초 수정 제안 (아래 후속 수정 이력으로 대체)

1. 최신 HEAD/Jira를 다시 확인한다. 이 문서는 `cbc7fb1` 스냅샷이다.
2. F01→F02→F03/F04 순으로 수정한다. Jira 하나당 브랜치 하나 규칙을 지킨다. 미착수 기능을 함께 구현하지 않는다.
3. 기존 298/295 Spec은 합쳐진 설계 기록이므로 덮어쓰지 않고 후속 수정 Spec을 만든다.
4. 새로운 회귀 테스트를 먼저 실패시키고 수정 후 통과시킨다. mock 생성기만으로 HTTP timeout 선택까지 검증됐다고 주장하지 않는다.
5. F01~F04 각각 수정 커밋/테스트 명령/실제 결과를 기록한 뒤 상태를 갱신한다. 원격 Jira는 이 검토에서 변경하지 않았다.

## 사용자 요청에 따른 후속 수정

작업 브랜치: `fix/ai-review-regressions-S15P21A308-429`.
작업 이슈: `S15P21A308-429` — 421 은 지난 라운드 5건의 이슈이고 이미 완료 상태이므로 재사용하지 않고 이번 4건의 이슈를 새로 만들었다 (컨벤션 §3 "브랜치 하나 = 실제 이슈 하나").
설계: [완료 AI 경로 후속 결함 수정](../specs/2026-09-11-ai-review-regressions.md).
미커밋 변경으로 반영했으며, 현재 코드를 이어받을 때 이 브랜치의 작업 트리를 보존한다. Jira 상태와 합쳐진 과거 Spec은 변경하지 않았다.

| 항목 | 반영 내용 | 회귀 테스트 |
|---|---|---|
| F01 | SafeContext/ChatSafeContext/ExplanationSafeContext와 복제본에 내부 boolean `retry` 추가. 빈 mismatched로 `retryWith` 해도 `isRetry()`가 true. 기존 생성자·HTTP 본문 스키마 유지 | `SafeContextRetryFlagTest`(Simulation 3건), `DiagnosticsSummaryServiceTest > Safe Context …> 어긋난 코드를 특정하지 못한 재생성도 재생성이다`, 어댑터 2종의 재생성 지시·`retry` 미전송, `AiServiceClientContractTest > … 짧은 읽기 상한` |
| F02 | 요청 검증 로그에서 사용자 필드명·경로·값을 모두 제거하고 오류 개수만 기록 | `TestErrorBoundary::test_input_error_does_not_log_field_name` — 400 유지, 합성 marker 미노출, `errors=1`만 기록 |
| F03 | 표시 단위를 문장 종결부호로 분리해 검사. 숫자 사이 마침표(소수점·날짜)와 단순 개행은 문장 경계로 쓰지 않음 | 양쪽 `SafetyPolicyGuardTest`: 통과 3건(문단·소수점·날짜), 폐기 2건(개행 권유·문단 내 권유) |
| F04 | 세 서비스 모두 숫자 검증 직후 안전 검사를 수행하고, 안전 위반이면 사유와 불일치 개수/코드를 한 줄에 남기고 즉시 폐기 | 세 서비스 `simultaneousMismatchAndSafetyIsNotRetried`: 생성기 호출 1회, `DISCARDED`, 안전 안내 문구, 진단·결과 설명은 실패한 verification 보존까지 |

수정 과정에서 기존 Safe Context 필드 목록 검사가 새 boolean을 허용하지 않아 함께 실패했다. 검사를 지우지 않고, 필드 목록에 `retry`를 명시하고 그 타입이 boolean이며 HTTP 본문에는 실리지 않는다는 검사를 더했다.

### 이번 수정에서 남는 한계

- 문장 분리는 정규식 정책의 오탐을 정정한 것이다. **두 축이 서로 다른 문장에 걸쳐 있는 권유**("마이너스 통장을 쓰는 게 좋습니다. 신청해 보세요.")는 이전에도 지금도 통과한다 — `SafetyPolicyGuard` javadoc이 밝힌 "한 문장 안에서 두 축이 만날 때만" 정책의 의도된 대가이며, 의미 기반 판정은 이번 범위가 아니다.
- 재생성 timeout의 실제 시간 측정은 챗봇 경로에서만 했다(`AiServiceClientContractTest`, 10.2초 소요). 진단 요약·결과 설명은 같은 `isRetry()` 분기와 어댑터 코드로 확인했다. 이 테스트 하나가 회귀 실행에 10초를 더한다.
- 외부 LLM·GMS·상권 API·배포 E2E는 사용하지 않았다. Jira 상태·커밋·푸시·MR도 변경하지 않았다.

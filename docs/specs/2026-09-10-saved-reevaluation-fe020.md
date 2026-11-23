# SAVED 계획 재계산 상태와 히스토리 연결

작성일: 2026-09-10

- Jira: S15P21A308-273 / FE-020 (기존 FE-015·304 화면 재사용)
- 근거 Requirement: FR-RES-012·020·021, FR-JOB-002~007, BR-048
- 관련 API: RES-04, JOB-01~03, SIM-02, SCN-06 (공개 계약 REVIEW 유지)
- 관련 Event: SIMULATION_JOB_REQUESTED (FE 직접 발행 없음)
- 이전 Spec: [실행 상태](2026-09-09-simulation-execution-fe020.md), [히스토리](2026-09-09-simulation-history-fe015.md)
- 요구사항과 차이: 없음. 목록/상세 GET은 Job을 만들지 않는다.
- API 변경 여부: 요청/응답 변경 없음. 담당 서비스의 `Scenario/Simulation` 표기를 고정 아키텍처에 맞춰 `Simulation Service (Scenario 도메인) · 공개 진입 Gateway`로 명확히 했다. 아래 binding은 내부 FE projection이며 HTTP DTO가 아니다.
- Event Contract 변경 여부: 없음

## 목표와 구현 범위

기존 히스토리의 `최근 데이터로 다시 계산` 위치에서 SAVED 계획의 명시적 재계산 요청, 기존 Job 복원, 진행/실패/재시도, 완료 후 최신 결과 확인을 연결한다. 304는 사용자 승인으로 273에 로컬 병합했다(`15657d7`). 구현 인계 당시 미커밋 상태였으며, 2026-09-10 후속 요청으로 사용자가 기존 273 브랜치에 이 변경을 커밋·푸시하도록 별도 승인했다. MR 생성·병합과 Jira 상태 변경은 포함하지 않는다.

## 제외 범위

공개 Gateway/Simulation API 구현, ACTIVE 자동 재평가 구현, 목표 계획 자동 변경, UI 재설계, Excel·고정 아키텍처 수정, Jira 상태 변경.

## 핵심 설계

- SimulationExecution의 접수 멱등성·Job cursor·재시도 처리를 REEVALUATION에도 재사용한다. 서버의 사용자·사업장·계획·원본 결과·계획/Twin 버전이 확인된 binding에서만 실행한다.
- 히스토리 목록/계획 선택은 조회만 한다. 요청 버튼을 누를 때만 USER_REQUESTED 접수 adapter를 실행한다. 새로고침은 기존 Job을 조회하며 새 요청을 만들지 않는다.
- 저장 당시 결과는 불변이다. 완료한 Job의 결과 ID와 실제 결과의 사업장·계획 버전·Twin 버전을 확인하고 히스토리의 최신 결과와 대조한 뒤 `latest`와 서버의 stale 여부만 갱신한다. SAVED 상태를 ACTIVE로 바꾸지 않는다.
- 계산 중 기존 수치를 유지한다. 재계산 결과 재조회 실패 시 이전 결과를 유지하고 조회 재시도만 제공한다. 다른 계획 선택/화면 이탈 이후 도착한 응답은 폐기한다.
- 결과는 기존 상세 모달에 표시한다. readback 검증을 통과한 동일 스냅샷만 재사용하여 별도 결과 조회가 검증을 우회하지 못하게 한다. `isSample !== false` 응답도 거부한다. 결과 ID·Twin/Engine 값 등 개발 용어는 노출하지 않는다.
- sample 또는 API 미연결 상태에서는 실행 버튼을 비활성화하고 이유를 표시한다. 가짜 접수·완료·계산 결과를 만들지 않는다.

## API / DB / Event 영향

- 2026-09-10 `origin/Develop=5a61b51`의 Gateway에는 health 외 공개 RES/JOB/SIM 경로가 없다. Simulation의 `/internal/simulation-jobs`는 브라우저용이 아니다. 이번 작업은 검증 가능한 FE adapter 연결부까지이며 실제 HTTP 연동은 하지 않는다.
- `docs/schema-ownership.md` 및 `simulation.scenario_evaluation`의 저장/최신 결과 분리를 따른다. DB와 Migration 변경 없음.
- Simulation Job/Outbox 영속 접수와 Kafka 계약을 변경하지 않는다. 브라우저가 Private 서비스에 접근하지 않는다.

## 예외 상황과 테스트 기준

- 자동 접수 없음, 더블 클릭 중복 방지, 접수 응답 불명확 시 동일 멱등 키 사용.
- QUEUED/RUNNING 동안 저장 당시 값 보존, FAILED 재시도는 기존 동일 입력 유지.
- SUCCEEDED 복원/재사용 시 새 접수 없이 결과 조회, 저장 당시 값 보존·latest만 갱신, 자동 ACTIVE 전환 없음.
- sourceResultId·scope·계획/Twin 버전 불일치, sample 응답, 잘못된 결과는 반영하지 않음.
- 재조회 실패/목록이 아직 갱신되지 않음/선택 변경 후 지연 응답은 기존 결과 유지.
- 기존 273 실행 상태·304 히스토리 회귀 테스트 및 tsc, lint, build 수행.

## 구현 계획 및 증거

한 작업의 접수·결과·화면 상태가 강하게 결합돼 있어 같은 세션에서 TDD로 순차 구현한다.

1. `simulation-history/__tests__/reevaluation.test.tsx`: 실제 HistoryScreen + QueryClient + 명시적 테스트 adapter로 위 계약의 실패 테스트를 작성하고 실행한다. `expect(submit).not.toHaveBeenCalled()`로 GET의 비변경성, `expect(updatedSaved).toEqual(originalSaved)`로 불변성을 검증한다.
2. `job-status/SimulationExecution.tsx`: `kind?: 'SIMULATION' | 'REEVALUATION'`과 완료 Job 정보만 추가한다. 재평가 상세는 히스토리의 검증된 결과 모달이 담당하며 기본 SIMULATION 동작은 그대로 둔다.
3. `simulation-history/SavedPlanReevaluation.tsx`: `SimulationExecution`을 감싸 SAVED/실제 데이터/정확한 binding만 허용하고 완료 결과를 검증한다. `HistoryScreen`에는 선택된 계획 footer와 `latest` 갱신 callback만 연결한다.
4. RED→GREEN 확인 후 전체 FE 테스트·형 검사·lint·build, 미연결 실제 화면 확인. CURRENT_STATE 및 API 구현 현황만 갱신한다. FR/API 정책·ERD·Excel은 동작 계약 변경이 없어 유지한다.

### 검증 기록

- 최초 신규 테스트: 17개 중 12개 RED(기존 재계산 버튼 미연결) → 연결 후 17개 GREEN.
- binding factory가 매 렌더 새 함수를 반환하면 결과 갱신 → 재조회 루프가 생기는 문제를 추가 테스트로 재현(조회 1회 기대, 실제 2회). 원본 계획 기준 binding을 유지해 해결.
- 코드 리뷰 Important 2건(모달의 검증 우회, isSample 누락 허용)은 각각 RED 재현 후 수정했다. scoped 재리뷰에서 두 건 해결·추가 Critical/Important 없음 확인.
- covering: 재평가 25개 + 기존 SimulationExecution 21개 = 46개 통과.
- 최종 코드 기준 전체 `vitest run`: **21개 파일 / 268개 테스트 통과**. `tsc -b`, `oxlint`, `vite build` 모두 exit 0. 기존 500 kB 초과 청크 경고는 남아 있다.
- 통합/분할 요구사항 292개 행 일치, RES JSON 예시 14개 파싱 성공, `git diff --check` 통과. 고정 아키텍처·ERD·요구사항 행·Event 파일 변경 없음.
- 브라우저: `/scenarios/saved#saved`에서 기존 레이아웃·샘플 안내·광고 계획 선택·재계산 비활성 상태 확인. 실제 HTTP 실행 및 연결된 상태의 브라우저 통합은 공개 API 부재로 수행하지 않았다.

### 커밋·푸시 인계 재검증 — 2026-09-10

- 새 세션의 최초 `git fetch origin`에서 `origin/Develop=5a61b51`, 기존 273 원격 `49cf3df`, 로컬 병합 HEAD `15657d7`을 확인했다. 이 시점의 `git merge-base --is-ancestor origin/Develop HEAD`는 exit 0이었다.
- 검증 중 사용자 제보로 MR !52의 충돌을 확인했다. 새 원격 조회에서 Develop이 304 병합 커밋 `f738de3`으로 갱신되어 다시 fetch했다. `git diff ff89092 origin/Develop`은 차이가 없고 `git merge-base HEAD origin/Develop`은 `ff89092`다. 해당 공통 조상을 사용하는 `git merge-tree`에서도 추가 충돌/변경이 없다. 원격 273에 없는 기존 로컬 병합 `15657d7`을 후속 구현과 함께 푸시하며, 새로운 merge/rebase나 파일 재구현은 하지 않는다. 푸시 후 실제 MR 차단 상태는 인계 파일에 기록한다.
- Node.js `v24.19.0`과 설치된 프로젝트 CLI를 직접 실행했다. 재평가 전용 25개 통과 후 전체 `vitest run` **21개 파일 / 268개 테스트 통과**, `tsc -b frontend`, 프론트 루트의 `oxlint`, `vite build` 모두 exit 0이다. 기존 500 kB 초과 청크 경고는 남아 있다.
- 이번 재검증은 테스트 adapter와 정적 검사·빌드 범위다. 앞선 브라우저 확인 기록은 이전 구현 세션의 증거이며 이번에는 실제 HTTP·브라우저 통합·Gradle·CI Pipeline을 실행하지 않았다.
- 실제 Jira S15P21A308-273이 FE-020, 담당 jaemyungp47, In Progress임을 읽기 전용으로 확인했다. 원본 UI·고정 아키텍처와 API REVIEW 상태를 유지하며, 무관한 `docs/api-spec/endpoints/ai.zip`은 커밋에서 제외한다.

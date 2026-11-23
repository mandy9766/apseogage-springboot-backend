# 저장 계획 복제·편집·삭제 연결 Implementation Plan

> **For agentic workers:** Use superpowers:subagent-driven-development task-by-task. No commits, pushes, deployment or MR changes are authorized.

**Goal:** 기존 히스토리 관리 메뉴에서 실제 서버 계획을 복제·편집·삭제한다.

**Architecture:** 공개 Gateway는 인증된 사용자/사업장/매장 범위를 Simulation 내부 API로 전달한다. Simulation의 기존 Snapshot 깊은 복사를 재사용한다. 프런트는 실제 DRAFT 상세와 ETag를 확인해 기존 편집기로 연결한다.

**Tech Stack:** Java 21 / Spring / PostgreSQL, React / TypeScript / Vitest.

**Spec:** FR-RES-007·010·011, FR-SCN-015, SCN-03·05·06 및 사용자가 승인한 이번 후속 범위.

## Global Constraints

- 별도 worktree에서 수정·검증만 한다. 커밋·푸시·MR·배포·Jira 변경은 하지 않는다.
- 원본 SAVED/ACTIVE의 입력·결과·평가 이력은 보존한다. ACTIVE 삭제는 거절한다.
- 복제본은 새 DRAFT와 새 카드/효과 ID, 원본 Twin/운영 정책/일정을 사용한다. 결과·Job을 복제하거나 자동 실행하지 않는다.
- 한 사용자/사업장/매장에 DRAFT 한 개. 기존 초안 삭제·교체는 사용자 확인 전 실행하지 않는다.
- SCN-06 요청은 `name`, `useLatestTwin:false`; true는 지원하지 않는다고 명시하고 거절한다.
- 네트워크 결과 불명 시 복제 POST 자동 재시도 금지. 서버 재조회로 확인한다.
- 기존 프로토타입 메뉴·모달·레이아웃/CSS 유지. 오류를 샘플로 대체하지 않는다.
- 스키마·이벤트·고정 아키텍처 변경 없음. HTTP 문서 REVIEW 유지.

### Task 1: 서버 복제·삭제 경로

**Files:** `ScenarioDraftWorkspace.java`, `InternalScenarioDraftController.java`, `RestScenarioDraftClient.java`, `ScenarioDraftGatewayController.java` 및 해당 테스트. 모두 기존 scenario 패키지 안에서 수정한다.

**Interfaces:** POST `/api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/copy` → 내부 같은 suffix. 201/Location 및 `scenarioId,status:DRAFT,sourceScenarioId,scenarioVersion,cards,evaluation:null`. 기존 DELETE는 사용자 소유 SAVED/ARCHIVED까지 허용하고 ACTIVE는 기존 계약대로 409 거절한다. 초안 교체 삭제는 선택적 If-Match를 추가하여 확인한 버전과 DRAFT 상태를 같은 행 잠금 안에서 대조한다. 저장은 입력 버전 증가 없이 상태만 바꿀 수 있으므로 두 조건 중 하나라도 달라지면 VERSION_CONFLICT로 거절한다. 헤더 없는 일반 저장 계획 삭제는 유지한다.

- [x] RED: Gateway 테스트에서 copy 요청이 201이고 원본 ID를 반환하며 허가되지 않은 매장은 내부 호출 0임을 검증한다. 기존 코드에서는 경로가 없어 실패해야 한다.
  ```java
  mvc.perform(post(BASE+"/scn_source/copy")
      .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")
      .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"copy\",\"useLatestTwin\":false}"))
      .andExpect(status().isCreated()).andExpect(jsonPath("$.sourceScenarioId").value("scn_source"));
  ```
- [x] Workspace 복제는 `repository.lock(scope); if(repository.hasDraft(scope)) throw SCENARIO_DRAFT_LIMIT_EXCEEDED; storage.copy(scope,id,name)`를 한 트랜잭션으로 실행한다. 기존 create와 같은 잠금을 사용한다. 이름/옵션 검증은 변경 전 수행한다.
- [x] 일반 DELETE에서 DRAFT-only 검사를 제거하되 기존 저장소의 소유권 검사와 ACTIVE 제한을 유지한다. 다른 사용자/매장 삭제는 404로 실패한다. If-Match를 보낸 초안 교체만 DRAFT 상태와 버전을 잠금 안에서 확인한다.
- [x] 공개 응답은 허용된 필드만 투영하고 내부 ID/호출자 정보는 노출하지 않는다. 원본 ID·새 ID·초기 버전·evaluation 없음 검증. Gateway에서 ACTIVE/ARCHIVED/초안 제한 오류를 전달한다.
- [x] GREEN: Gateway, internal controller, workspace 단위/DB 테스트 실행. DB에서 복제/생성 동시 요청은 초안 1개, SAVED 삭제는 soft delete, ACTIVE 삭제 실패를 검증한다. 기존 저장소 깊은 복사 테스트도 실행한다.

### Task 2: 실제 히스토리 관리 연결

**Files:** `frontend/src/features/simulation-history/PublicHistory.tsx`, `PlanManagement.tsx`, `management.ts`, 새 `public-management-api.ts`와 테스트. 필요한 경우 existing editor/query 연결부만 수정한다.

**Interfaces:** `ManagementConnection.bind(plan)`의 copy/remove/openEditor를 실제 공개 API로 구현한다. 기존 `loadPublicHistory`의 SAVED/ACTIVE 기본 동작은 유지한다. 관리 readback의 `readCopy(receipt, signal)`에서 실제 DRAFT 상세를 별도로 읽는다. DRAFT에 저장 시각이나 결과를 만들어 넣지 않는다.

- [x] RED: 실제 binding을 통과하는 Vitest로 copy의 POST body/receipt 검증, 취소 시 mutation 0, 기존 초안 확인 후 삭제→복제, 실패/불명 결과에서 복제 재전송 없음, 상세 버전 불일치 시 편집 진입 없음, ACTIVE 삭제 차단을 작성해 실패를 확인한다.
  ```ts
  expect(copyRequest.body).toEqual({ name: '계획 복사본', useLatestTwin: false })
  expect(openEditor).not.toHaveBeenCalled() // malformed detail or stale version
  ```
- [x] `scenarioEditorApi.resume/detail/discard`를 재사용한다. 기존 초안 교체는 PlanDialog 확인을 거치고 중간 실패는 재조회 안내한다. scope 변경/언마운트는 abort하여 늦은 응답이 새 scope를 변경하지 않도록 한다.
- [x] 복제 readback은 새 DRAFT 및 원본 불변성을 실제 응답으로 확인한다. 목록 projection만으로 편집하지 않고 full detail/ETag를 읽는다. Query cache는 `['scenario-draft',userId,businessId,storeId]`를 갱신하고 기존 `sim-pick` 화면으로 연결한다.
- [x] 기존 DRAFT는 재개, SAVED/ACTIVE는 복제로 편집한다. 원본 결과 열기·재평가·활성화 기능은 유지한다. 원래 메뉴/CSS를 재사용한다.
- [x] GREEN: history/scenario-draft 집중 테스트, 프런트 전체 테스트·typecheck·lint·build. 관리 UI 상호작용 테스트를 포함한다.

### Task 3: 문서·종합 검증

**Files:** 이 문서, `docs/api-spec/endpoints/scn.md`, 관련 internal API 문서, `docs/CURRENT_STATE.md`, 검증 기록.

- [x] HTTP 구현 범위/미지원 true/초안 제한/불명 결과 재조회 정책을 기록한다. FR·ERD·이벤트·schema ownership은 의미 변경이 없으면 그대로 유지한다.
- [x] 독립 리뷰로 권한·초안 경쟁·원본 불변·오류 복구·편집 대상 일치를 확인한다.
- [x] `git diff --check`와 실제 실행한 테스트 결과를 기록한다. 배포 인수는 실행하지 않은 것으로 명시한다.

## 인수 기준

1. 저장/활성 계획 복제 및 편집이 새 DRAFT로 이어진다.
2. 기존 초안 취소 시 변경 0, 확인 시에만 교체한다.
3. 저장 계획 삭제는 확인/서버 응답/목록 재조회 후 사라진다. ACTIVE는 삭제할 수 없다.
4. 권한/네트워크/버전 오류는 안전하게 남고 재시도로 중복 복제하지 않는다.

## 완료 기록

로컬 구현·독립 리뷰·회귀 검증 완료. [실행 결과 및 미실행 범위](../verification/2026-09-19-fe311-plan-management.md)를 참조한다.
브랜치와 미커밋 변경은 유지하며 커밋·푸시·MR·배포는 수행하지 않았다.

후속 발행 요청: 사용자가 커밋·푸시를 명시적으로 승인했다. 위 최초 구현 단계의 제한과 구분하며,
최신 Develop 통합·MR 생성/병합·배포는 수행하지 않는다. 발행 전 확인은 검증 문서에 기록한다.

후속 충돌 해결 요청으로 Develop `1d75d7c8`을 기존 MR !218의 브랜치에 통합한다.
현재 상태 문서의 양쪽 기록을 보존하고 통합 검증 후 같은 브랜치에 커밋·푸시한다.
MR 자체 병합·배포는 수행하지 않는다.

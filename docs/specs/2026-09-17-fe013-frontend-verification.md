# FE-013 / S15P21A308-306 frontend integration verification

Date: 2026-09-17. Branch: feature/fe-scenario-execution-integration-S15P21A308-306. No commit/push.

## Connected

- Production editor uses scoped SCN01 own DRAFT lookup, SCN02 explicit creation, SCN03 complete card snapshot + ETag, SCN05 confirmed discard. Scope includes user/business/store; late responses cannot publish into another scope.
- CARD01 optional nullable actionType is consumed from server. Unknown mapping, unresolved inputs and non-KRW effects cannot advance through the direct-money flow.
- CARD02/03 save explicit amounts and direct-effect duration with current If-Match; subsequent writes re-read SCN03. CARD07 saves YYYY-MM schedules and canonical operating policy. Original stored effect attributes are retained on patches.
- CARD08 requires same input/scenario/Twin versions and twelve consecutive months. Monthly endingBalance powers the existing-style bars; available goalEvaluation targets are shown without recomputation. No sample balance or month becomes real input.
- SIM01 posts frozen scenarioVersion/twinVersion/horizonMonths=12 with an idempotency key. JOB01 reads exact jobs and validates context. JOB03 reads the returned retry and validates retryOfJobId. Result navigation carries the actual SIMULATION_RESULT ID.
- Production readiness gate remains enabled. Design fixture helpers explicitly select editorLive=false. They do not prove actual readiness/provider availability.

## Verification

- Full frontend suite at intermediate checkpoint: 72 files / 804 tests passed.
- Additional regression tests cover canonical policy, omitted null job totals, public business identity and live policy -> CARD08 -> SIM01 input version binding.
- TypeScript and targeted lint passed before final checks; final counts are reported separately by the implementing agent.
- No actual gateway HTTP end-to-end run or browser visual comparison performed by this agent. Mocked consumer fixtures are not production data.

## Concrete remaining scope / limits

- Actual financial simulationReady is blocked by provider prerequisite 448. It is not bypassed.
- CARD06 auto-placement, direct dragging/locking in the final placement screen, recommendation arrangements, CARD09 input summaries and CARD10 new butterfly confirmation/save are not connected here. Final screen displays saved schedules; changes use the previous schedule step. Existing stored effects survive edits.
- New custom/RATE/settlement-delay inputs and installment choice need semantic forms; this direct KRW path does not infer those semantics. Catalogue unknown action types are disabled.
- The final placement reuses the original SimPlace composition and controls with actual server values; unavailable controls remain visible and disabled. Browser visual review remains separate.
- Multi-card writes are sequential ETag operations, not a transaction. Partial failure requires refreshing the saved draft before retry; UI does not announce successful navigation on failure.
- Job restore uses the existing scoped local cursor; JOB02 global latest lookup is not used.

## Final check result

- Full frontend Vitest run: **72 files / 807 tests passed** (13:21 run).
- Production build succeeded; TypeScript and targeted oxlint succeeded. Vite reports the existing >500 kB bundle advisory.
- After final target-line rendering adjustment, focused preview/live editor: **2 files / 5 tests passed**; diff whitespace check clean.
- CARD09/10 excluded: parent verified Jira301 / FE-011 is in progress assigned to 박상은. This task does not modify that work.

## 부모 리뷰 후 보완

현재 Twin이 준비되지 않아도 사용자·사업장·매장이 확인되면 기존 초안 조회/편집을 허용한다.
새 생성·CARD-08 미리보기·SIM-01 실행에는 simulationReady 조건을 유지한다.
현재 버전과 초안의 기준 버전이 다르면 초안 버전의 실제 기준 연월을 조회한다.
미준비 상태의 preview 요청을 RED로 확인한 후 차단했고, 기존 초안 표시를 검증했다.
Twin/LiveEditor 집중46건, 타입·전체lint·빌드가 통과했다. 전체 회귀 최종 결과는 별도 기록한다.

준비 조건과 초안 재개 분리 후 전체 FE 최종 재실행: 72파일·808건 통과.
기존 TwinPlanGate의 미준비 표시/비활성 버튼도 유지했다. 린트는 기존 경고2건, 신규 오류없음.
이후 추가 UI 변경이 있으면 해당 검증 결과를 별도로 기록한다.

## 2026-09-17 FE-013 배치 화면 원형 복원 검증

실제 초안의 최종 배치 화면을 기존 SimPlace 구성으로 다시 연결했다. 기존 차트·월별 표·고른 카드·AI 추천 배치·타임라인·확인 대화상자를 유지하며 서버 CARD-08 월별 잔액, 목표 및 저장된 카드 일정과 이름을 표시한다. 미리보기가 없거나 실패하면 예시 곡선이나 기본 카드를 대신 표시하지 않는다. 목표 자료가 없으면 목표 달성으로 표시하지 않는다.

추천 배치·드래그·고정 변경·배치 메모·효과 편집은 원래 위치에 비활성 컨트롤과 준비 중 이유를 유지한다. 일정 변경은 이전 단계에서 가능하다. CARD09/10과 Jira301 범위는 구현하지 않았다. SimPick 미확정 actionType 카드 담기 버튼을 비활성화하고 저장 안내를 실제 동작에 맞췄다. 초안 헤더와 화면 전체를 한 열로 묶어 Shell의 가로 flex에 분리되던 문제를 수정했다.

회귀는 미확정 카드 담기 RED 후 GREEN, 실제 금액·연월·카드 이름·비활성 컨트롤·미리보기 대기 중 예시 미표시 및 실제 버전 계산 요청을 확인했다. 최종 전체 FE **73파일 / 811건 통과**(13:49 실행). TypeScript, 전체 oxlint, production build 통과. 기존 lint 경고 2건과 bundle size advisory만 남는다. 실제 브라우저 외형 확인은 부모 작업에서 별도 수행한다.

### 실제 브라우저 재개 경로 회귀 보완

SimPick에서 저장 카드 cardId와 카탈로그 presetId를 혼동해 이름·금액·선택 상태가 사라지던 문제를 수정했다. 목록 행은 저장 카드 ID를 유지하고 프리셋 ID로 스키마를 조회한다. 같은 프리셋에서 생성한 기존 카드 여러 장도 각 행과 금액을 유지하며 프리셋 추가 행으로 중복 표시하지 않는다. 280만원 카드 2장의 앞/뒤 단계 왕복에서 원래 ID별 PATCH와 금액 보존, 중복 POST·비활성화 미발생을 RED→GREEN으로 검증했다. 최종 재실행 **73파일 / 812건 통과**(13:54), TypeScript·전체 lint·build 통과. 기존 경고만 유지한다.

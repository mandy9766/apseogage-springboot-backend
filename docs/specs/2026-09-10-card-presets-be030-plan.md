# S15P21A308-278 / BE-030 Implementation Plan

> **For agentic workers:** Use superpowers:subagent-driven-development to implement this approved plan. Initial implementation approval excluded Git publication, branch merge, and new worktrees. Later explicit commit/push approval is recorded in Execution notes.

**Goal:** 기본 26개 프리셋의 불변 카탈로그와 사용자 직접 입력 정의·검증을 제공한다.

**Architecture:** Simulation 내부 `card` 도메인에서 정적 제품 정의와 개별 선택 입력을 분리한다. HTTP DTO·영속 CRUD·Engine 실행 입력을 새로 만들지 않는다. 공개 연결은 계약과 실제 JWT/Gateway 경로가 준비된 경우에만 기존 FE adapter로 이어간다.

**Tech Stack:** Java 21, 기존 Spring Boot 4, JUnit 5/AssertJ. 새 의존성 없음.

**Spec:** [승인 설계](2026-09-10-card-presets-be030.md). 사용자가 2026-09-10 `ㅇㅇ`로 권장 범위를 승인했다.

## Global Constraints

- 최종 원본의 26개·6개 분류·순서·제목·아이콘을 유지한다.
- 표시 예시와 사용자 입력값을 분리한다. 새 인스턴스의 금액·비율·기간은 비어 있으며 프리셋 예시나 AI 수치로 채우지 않는다.
- 입력의 null/0, DIRECT/BUTTERFLY 역할, 증감 방향, 단위·출처·사용자 확인, 분모·기간을 각각 보존한다.
- 미합의 유형/시간 의미는 내부 검토 상태로 보존하고 실행 가능한 CardEffect로 변환하지 않는다.
- 사용자 정의 입력은 명시적으로 선택한 공통 효과와 입력 의미를 사용한다.
- 기존 프론트·아키텍처·V1~V7·277 브랜치·원래 폴더의 418/ai.zip을 보존한다.
- 구현 위치는 기존 `.worktrees/be-card-scenario`, 브랜치는 `feature/be-card-presets-S15P21A308-278`이다.

## Task 1: 카탈로그와 개별 입력의 불변 모델·검증

**Files:**
- Create: `backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation/card/domain/CardPreset.java`
- Create: `backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation/card/domain/PresetInput.java`
- Create: `backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation/card/domain/PresetSelection.java`
- Create: `backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation/card/domain/PresetInputValidator.java`
- Create: `backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation/card/domain/PresetInputMappingPolicy.java` (생성과 검증의 공통 의미 조합 규칙; 최종 리뷰의 우회 방지 보완)
- Create: `backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation/card/infrastructure/StaticCardPresetCatalog.java`
- Create: `backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation/card/application/CardPresetService.java`
- Test: `backend/simulation-service/src/test/java/com/ssafy/apseogage/simulation/card/CardPresetServiceTest.java`
- Test: `backend/simulation-service/src/test/java/com/ssafy/apseogage/simulation/card/PresetInputValidatorTest.java`

**Interfaces:**
- `CardPresetService.list(CardPreset.Category category, String query)` returns `List<CardPreset>`; null category/query means all. Filter by title and preserve catalog order. Unknown preset selection returns the existing `RESOURCE_NOT_FOUND` business error, not an arbitrary fallback.
- `CardPresetService.select(String presetId)` returns `PresetSelection`, containing its immutable definition and fresh empty input values. The input copy/update API returns a new selection; no shared mutable collections.
- `CardPresetService.custom(String title, List<PresetInput> inputs)` builds a custom selection using explicitly supplied input semantics; there is no keyword inference and no persisted card ID.
- `PresetInputValidator.validate(PresetSelection selection)` returns an immutable result with missing fields, invalid fields and review reasons separated. Any applicable issue must prevent a resolved-input result. A clean result certifies only these internal input checks, not Engine/Twin eligibility.
- `CardPreset` contains typed category, kind, immutable direct/effect definitions, schedule constraints, related/conflict IDs, qualitative guidance and review reasons. Input definitions distinguish KRW/RATE/DAY and TOTAL/MONTHLY/PER_EXECUTION meanings; unresolved meaning is explicit.
- `PresetInput` preserves enabled/role/effect meaning/unit/value/direction/source/confirmation/period/rateBasis as independent values. Use exact integer money/day values and BigDecimal rates; no float/double financial conversion. Omitted input remains missing. New selection must not copy demo values or auto-confirm periods.

- [x] Write tests that fail against missing implementation, then use only minimal signatures/stubs if needed to observe assertion failures before implementing behavior.

```java
var first = service.select("hire-staff");
var second = service.select("hire-staff");
assertThat(first.preset().title()).isEqualTo("직원 채용");
assertThat(validator.validate(first).missingFields()).isNotEmpty();
assertThat(service.list(CardPreset.Category.EXTERNAL, "정산")).extracting(CardPreset::presetId)
    .containsExactly("settlement-delay");
```

The exact internal input record fields may be grouped into value records for type safety; keep the service signatures above and document the selected internal shape in the implementation report. Do not expose these as HTTP contracts.

- [x] Cover hand-derived behaviors: all 26 approved IDs can be selected without industry additions; category counts 5/5/5/4/3/4; relation references exist; filtering does not mutate catalog; empty/new/second selections remain empty after editing the first; custom title cannot infer effect or fill missing values.
- [x] Cover missing vs explicit zero; 15000 KRW and 0.10 RATE round trip; DAY never requires a KRW amount; disabled inputs preserve values while not blocking enabled complete effects; enabled incomplete effects block completion; negative/overprecision/fractional integer input is rejected; period offset 0 vs missing remains distinct.
- [x] Cover correct rateBasis for revenue/expense, cost decrease vs income increase, revenue decrease vs expense increase, missing source/confirmation, unmatched definition/unit, unresolved card mappings and custom unknown effects. Review must survive a caller changing numeric inputs or supplying a purported replacement definition.
- [x] Run targeted tests and observe failures. Use `:simulation-service:test --tests '*CardPresetServiceTest' --tests '*PresetInputValidatorTest'` with this workstation's Java 21/UTF-8 compilation setup.
- [x] Implement the smallest internal model, catalog and validators that pass. Known fixed total/monthly semantics come from the approved Spec. Ambiguous 26-card rows retain explicit review reasons; never reuse the 302 revenue-drop expense mapping. Guidance is qualitative, carries PRESET provenance and limitations, and supplies no generated financial result/rate/period.
- [x] Run targeted tests again, inspect source, and have a task reviewer check Spec compliance and code quality from the exact uncommitted diff.

## Task 2: 연결 조건·문서·전체 검증

**Files:**
- Modify: `docs/specs/2026-09-10-card-presets-be030.md`, this plan, `docs/CURRENT_STATE.md`.
- Modify: `backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation/card/README.md` (rules only; no method signatures).

**Interfaces:** Consumes the verified Task 1 behavior and latest remote evidence. Produces accurate local implementation/verification/connection status, without promoting public REVIEW contracts.

- [x] Fetch and compare Develop, 277, 302, 228. Inspect actual CARD-01/Gateway/auth code if those refs changed. Catalog read needs authenticated global routing; saving still needs business ownership. Do not merge refs without authorization.
- [x] If public CARD-01 remains unavailable, record the exact missing contract/path and retain the existing FE. If ready and actually runnable, use the existing FE/shared API client and test request mapping plus real HTTP before claiming integration.
- [x] Update Spec/current state/README with actual behavior, tests, unresolved mapping rows and unchanged-document reasons. Do not edit merged Specs, frozen architecture, requirement semantics, ERD or Event without a concrete task-caused discrepancy.
- [x] Run `:simulation-service:test :simulation-service:bootJar --rerun-tasks` and sum test XML failures/errors/skips. Verify JAR, `git diff --check`, new document links and task-only status.
- [x] Obtain final review of the complete code/docs diff and resolve substantive findings with covering tests. Report unrun frontend/HTTP/CI checks honestly. Leave all work uncommitted for user review.

## Execution notes

- Baseline HEAD `0312796`; original 278 Spec/CURRENT_STATE edits preserved.
- The user approved implementation, not public contract promotion or remote publication.
- Java 21 invocation uses the existing `.codex-tmp/be231-java21` runtime and UTF-8 compilation init script outside the repository; build/dependency settings remain unchanged.
- 복구 전 증거: 신규 27개 단위 테스트와 JAR 생성 확인, 독립 리뷰 수정/재검토 완료. 전체 114개 suite·492개 중 112개는 Docker 초기화/후속 context 오류로 실패했다.
- 사용자 요청에 따른 Docker 복구 후 최종 증거(2026-09-10 23:43 KST): 기존 소켓 폴더 두 곳을 백업·재생성해 엔진 정상 시작 확인. 같은 전체 명령 재실행 결과 **114개 suite·533개 테스트, 실패/오류/건너뜀 0개, JAR 빌드 성공(exit 0)**. 애플리케이션·빌드 설정 변경 없음. FE/실제 HTTP/CI는 실행하지 않았으며 공개 연동 완료로 표시하지 않는다. 상세 원인·백업·복구 범위는 Spec의 Docker 복구 절을 따른다.
- 이후 사용자가 현재 변경의 커밋·푸시를 별도로 승인했다. 발행 전 최신 Develop `0312796`과 기준 일치 확인, 23:54 KST 전체 **114개 suite·533개 테스트·JAR 빌드 재통과(exit 0, 2분)**. 공개 연동 미완료를 표시하는 Draft MR 인계만 준비하며 MR 생성/병합은 하지 않는다. 실제 발행 결과는 Git 이력과 저장소 밖 MR 본문을 따른다.

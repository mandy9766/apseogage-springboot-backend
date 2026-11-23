# 나비효과 추천(CARD-10) 안정화 — 짝 강제 스키마 · 제목 방향 · 부호 통일 · 카드 식별 · 로딩 표시

작성일: 2026-09-27

Jira: 미정 — 확인 필요

근거 Requirement:
- FR-AI-004 — 별도 나비효과 추천에서는 발생 가능 이유·**방향**·출처·한계를 설명한다
- FR-AI-010 — 잔액·이자·Cash Gap을 계산·수정하지 않는다. 불일치 시 AI 응답을 폐기한다
- FR-AI-011 — 실제 금융상품을 임의로 추천하지 않는다
- FR-AI-013 — AI 장애 시에도 직접 카드 편집·나비효과 직접 입력·Simulation 경로를 유지한다
- FR-SCN-014 — 나비효과의 비율과 기간은 사용자가 직접 입력·확정한다. AI 자동 수치 입력을 제공하지 않는다
- BR-042 — 추천은 출처·한계를 구분하며, 선택·입력 확정 후에만 반영한다
- NFR-034 — AI에는 필요한 마스킹·집계 데이터만 보내고 식별정보를 보내지 않는다

관련 API:
- CARD-10 `POST /businesses/{businessId}/stores/{storeId}/card-effect-recommendations` (`docs/api-spec/endpoints/card.md`)
- AI-I05 정성 추천 생성 (`docs/api-spec/internal/ai.md`)

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-16-card-effect-recommendations.md (§8 짝 검사·응답 전체 폐기 규칙 — 유지한다)
- docs/specs/2026-09-25-live-ripple-modal-layout.md (저장 초안 모달 추천 칩의 부호식 — 두 화면 공통식으로 채택한다)

요구사항과 차이:
- 없음

API 변경 여부:
- 없음 — CARD-10·AI-I05 요청·응답 필드와 enum 값은 그대로다. AI-I05 내부의 LLM 출력 스키마(구조화 출력)만 좁힌다

Event Contract 변경 여부:
- 없음

## 목표

2026-09-27 리허설에서 나온 나비효과 추천 문제를 실측으로 확인했다. 그 원인을 제거한다.

실측 방법: 로컬 `gpt-4o-mini`(temperature 0.2)로 실제 AI-I05를 호출했다. 그 응답을 실제 서버 검사 클래스(`RecommendationTextGuard` · `SafetyPolicyGuard`)에 넣고, `CardRecommendationService.shapeProblem`과 같은 형식 검사로 판정했다.

| 현상 (리허설 보고) | 실측 원인 |
|---|---|
| 나비효과에 다시 들어가면 "이 카드를 하면 따라올 수 있는 일"이 떴다 안 떴다 한다 | 직접 효과가 있는 카드(저장 초안 모달 조건)에서 LLM이 금액형 효과(`RECURRING_EXPENSE` 등)에 `rateBasis`를 붙인다. 서버 짝 검사(`UNEXPECTED_RATE_BASIS`)에 걸려 **응답 전체가 폐기**된다. 광고비 집행은 6회 중 4회, 직원 채용은 6회 중 6회 폐기됐다 |
| 좋은 효과("고객 유입 증가")가 −로 뜬다 | 칩 부호는 문장이 아니라 `effectType`·`direction`으로 정한다. LLM은 좋은 문장에 지출 종류를 붙이기도 한다. 실측 예: "광고비 집행이 매출 증가에 기여할 수 있습니다" → `RECURRING_EXPENSE`. 게다가 미리보기 모달(`simulation.tsx`)은 `direction`을 보지 않는다. 그래서 같은 추천도 두 화면에서 부호가 다를 수 있다 |
| 매출 %를 올려야 추천이 뜬다 | % 입력이 추천을 다시 요청하는 경로는 코드에 없다. 응답은 2~4초가 걸리는데, 기다리는 표시가 작은 회색 문장뿐이라 "입력해야 뜬다"로 보인 것으로 판단한다 |
| (조사 중 발견) 미리보기 흐름의 카드 식별 | 미리보기 모달은 한글 카드 제목을 키로 `presetId`를 찾는다(`presetIdOf`). 연결된 카드 선택(`ConnectedSimPick`)의 키는 프리셋 ID나 카드 ID다. 이 흐름에서는 조회가 실패해 **`run-ads`나 카드 ID 문자열이 `customTitle`로 LLM에 전달**된다 |

## 구현 범위

### 1. AI-I05 출력 스키마 — 효과 종류와 분모의 짝을 생성 단계에서 강제한다
`ai/ai-service/app/llm/prompts.py`의 `RECOMMENDATION_SCHEMA.properties.suggestions.items`를 `anyOf` 세 갈래로 바꾼다. 세 갈래의 다른 필드(`title` · `reason` · `direction` · `sourceKey` · `limitations`, `required`, `additionalProperties: false`)는 지금과 같다.

| 갈래 | `effectType` enum | `rateBasis` |
|---|---|---|
| 매출 비율 | `REVENUE_RATE_CHANGE` | `BASELINE_REVENUE` (card-effect.md "매출 효과의 조합") |
| 운영비 비율 | `EXPENSE_RATE_CHANGE` | `BASELINE_OPERATING_EXPENSE` · `BASELINE_COST_ITEM` (매출 분모 금지 — 2026-09-16 Spec 설계 8 ③) |
| 금액·기타 | `ONE_TIME_EXPENSE` · `RECURRING_EXPENSE` · `ONE_TIME_INCOME` · `RECURRING_INCOME` · `SETTLEMENT_DELAY` | `null` |

- 세 갈래 enum의 합집합은 지금의 7종과 같다. 지원 유형을 늘리거나 줄이지 않는다.
- `schemas.py`의 응답 모델(`SupportedEffectType` · `RateBasis`)은 바꾸지 않는다. 좁아진 것은 생성 쪽뿐이다.
- 실현 가능성 실측(2026-09-27, 스키마를 런타임에만 교체): GMS strict 구조화 출력이 `anyOf`를 받아들였다. 12회 모두 200이었고, 서버 검사를 12회 모두 통과했다.

### 2. AI-I05 프롬프트 — 제목을 고른 종류의 돈 방향으로 쓰게 한다 (FR-AI-004)
- `RECOMMENDATION_SCHEMA`의 `title` 설명과 `recommendation_boundary()` 규칙에 다음을 더한다.
  - 제목은 고른 `effectType`·`direction`이 뜻하는 **돈의 방향**을 말한다. 예: 매출 비율·증가면 "매출이 늘 수 있어요", 운영비 비율·증가면 "운영비가 늘 수 있어요"
  - 손님·인지도·서비스 품질처럼 매출로 이어지는 변화는 **매출 비율 변화**로 고른다
  - 방향을 알 수 없는 모호한 제목("정산 흐름이 영향을 받을 수 있어요")을 쓰지 않는다
- 숫자 금지 등 기존 절대 규칙 1~9는 그대로 둔다. 순서를 바꾸지 않고 새 규칙을 뒤에 붙인다.

### 3. 추천 칩 부호 — 두 화면에 한 식을 쓴다
- 부호식은 2026-09-25 Spec의 식을 쓴다: `(effectType === 'REVENUE_RATE_CHANGE' || effectType이 _INCOME으로 끝남) === (direction === 'INCREASE')`이면 `+`, 아니면 `−`
- `frontend/src/features/card-library/recommendation.ts`에 순수 함수 하나(`suggestionTone(suggestion): 'up' | 'down'`)를 둔다. 두 곳이 이 함수를 쓴다.
  - `frontend/src/features/card-effect/LiveCardEffects.tsx`: 인라인 식을 대체한다. 결과는 같다
  - `frontend/src/pages/ui/simulation.tsx`: `direction`을 무시하던 식을 대체한다. **동작이 바뀐다** — 운영비 감소 같은 좋은 방향이 이제 `+`로 뜬다
- 색·배경·`aria-label`은 각 화면의 지금 값을 유지한다.

### 4. 미리보기 모달 — 카드 ID를 카드 이름으로 보내지 않는다 (NFR-034)
`simulation.tsx`의 `ripAdvice` 요청 인자를 다음 순서로 정한다. `ripCard`는 모달이 연 카드의 키다.
1. `presetIdOf[ripCard]`(한글 제목 → 프리셋 ID)가 있으면: `presetId`를 그 값으로, `title`을 `ripCard`로 둔다. 지금 동작과 같다
2. 1이 없고 `ripCard`가 FE 프리셋 카탈로그(`findCardPreset`)에 있는 프리셋 ID면: `presetId = ripCard`, `title` = 그 프리셋의 제목
3. `ripCard`가 사용자 정의 카드 키(`custom:이름`, `customCardId`)면: `presetId = null`, `title` = 접두어를 뗀 이름. 사람이 쓴 카드명이라 지금처럼 `customTitle`로 보낸다 (구현 중 확인한 키 형태 — `simulation.tsx` `cardKeyOf`)
4. 모두 아니면(저장 카드 ID 등): **CARD-10을 부르지 않는다.** 추천 영역에 "이 카드는 추천을 준비하지 못했어요. 비율은 직접 입력할 수 있어요."를 보여주고, "매장 기준 정보를 확인할 수 없어요" 안내는 내지 않는다. 비율 입력·적용 경로는 그대로 둔다 (FR-AI-013)
- `customTitle`에는 사람이 읽는 카드 제목만 들어간다. ID 형식 문자열은 들어가지 않는다.

### 5. 추천 로딩 표시
- 두 모달에서 `status === 'REQUESTING'`이면, 추천 칩 자리에 비어 있는 자리표시 칩 2개를 보여준다(회색, `aria-hidden`, 클래스 `recommendation-placeholder`). 기존 "추천을 확인하고 있어요." 문장(`role="status"`)은 그대로 둔다.
- 자리표시 칩은 움직이지 않는 정지 표시다(애니메이션 없음 — reduced-motion 처리가 필요 없다). 누를 수 없다.
- 컴포넌트는 `LiveCardEffects.tsx`에 두고(`RecommendationPlaceholder`), 미리보기 모달이 가져다 쓴다. 새 파일을 만들지 않는다.

## 제외 범위

- 서버 짝 검사 완화, 또는 AI 응답의 `rateBasis`를 서버가 고쳐서 통과시키는 방식. "응답 전체 폐기" 원칙(FR-AI-010, 2026-09-16 Spec §8)은 유지한다
- 문장과 `effectType`이 맞는지 서버가 의미로 판정하는 검사. 이 Spec은 생성 단계의 규칙과 스키마로만 줄인다
- 추천 결과 캐시·재사용(모달을 다시 열 때 이전 추천 재사용)
- 백엔드 프리셋 카탈로그에 FE 전용 업종 프리셋 20종(`sns-ads` 등)을 추가하는 일. 연결 모드의 카드 선택은 서버 카탈로그만 보여줘서, 지금은 이 경로로 CARD-10이 호출되지 않는다
- 저장 초안 모달의 출처·한계 표기 복원. 2026-09-25 Spec의 사용자 결정을 유지한다
- 추천 칩 클릭으로 효과를 추가하거나 값을 채우는 것 (FR-SCN-014)
- CARD-10·AI-I05 API 계약 문서 수정

## 핵심 설계

1. **확률을 확정으로 바꾼다.** 폐기의 원인은 LLM이 짝을 틀리는 것이다. 이걸 프롬프트 문장만으로 줄이면 여전히 확률에 기댄다. strict 구조화 출력의 `anyOf`는 틀린 짝을 **생성할 수 없게** 한다. 서버 짝 검사는 마지막 그물로 그대로 둔다. 모델·프록시가 바뀌어 스키마가 약해져도 같은 규칙이 지켜진다.
2. **계약은 좁히지 않는다.** CARD-10 응답의 `effectType`·`rateBasis` enum은 그대로다. 생성 스키마가 좁아진 것은 이미 서버가 거부하던 조합을 만들지 않는 것일 뿐이다. 받을 수 있는 응답 집합은 바뀌지 않는다.
3. **AI Boundary.** 새 규칙은 문장의 방향만 다룬다. 금액·비율·기간은 여전히 생성하지 않는다. LLM 입력 필드는 늘리지 않는다. 4번은 LLM으로 나가는 값에서 식별자를 빼는 방향이다 (NFR-034).
4. **부호는 한 곳에서 정한다.** 식이 두 벌이면 한쪽만 고쳐지는 일이 되풀이된다. `recommendation.ts`는 이미 두 화면이 공유하는 추천 상태 모듈이라 새 파일을 만들지 않는다.
5. **트랜잭션·동시성·멱등성·Retry:** 해당 없음. 저장·Job·Event가 없는 동기 조회다. 늦은 응답 폐기 규칙(`useRecommendation`의 `requestId`/`key`)은 바꾸지 않는다.

## API 영향

- 없음. CARD-10·AI-I05의 요청·응답 형식이 같다.
- 4번의 3 경우에는 CARD-10 호출 자체가 줄어든다(클라이언트 판단).

## DB 영향

- 없음

## Event 영향

- 없음

## 예외 상황

| 상황 | 동작 |
|---|---|
| 프록시·모델이 `anyOf`를 거부해 스키마 오류가 난다 | AI-I05 기존 오류 경로로 간다 → CARD-10 `200 UNAVAILABLE`. 직접 입력은 유지한다 (FR-AI-013). 배포 전 실측으로 걸러낸다(테스트 기준 3) |
| LLM이 그래도 틀린 짝을 낸다 | 서버 짝 검사가 응답 전체를 폐기한다(현행 유지) |
| 제목에 숫자가 섞인다 | 기존 텍스트 검사가 폐기한다(현행 유지) |
| 미리보기 모달의 카드 키를 풀 수 없다 | CARD-10을 부르지 않고 안내 문장을 보여준다. 비율 입력·적용은 가능하다 |
| 로딩 중 모달을 닫거나 카드가 바뀐다 | 기존 취소·늦은 응답 폐기 규칙을 따른다. 자리표시 칩은 `REQUESTING`에서만 보인다 |

## 테스트 기준

**AI Service (pytest, `ai/ai-service/tests`)**
1. `RECOMMENDATION_SCHEMA`의 항목이 `anyOf` 3갈래이고, 갈래별 `effectType` enum·`rateBasis` 제약이 위 표와 같다. 세 갈래 enum의 합집합이 `SupportedEffectType`과 같다
2. `recommendation_boundary()`와 `title` 설명에 방향 규칙이 들어 있고, 기존 숫자 금지 규칙 문구가 남아 있다. 기존 `tests/` 전체가 통과한다

**실측 (수동, 배포 전 1회 — CI 아님)**

3. 2026-09-27 조사와 같은 방식으로 판정한다(실제 AI-I05 → 서버 검사 클래스). 조건은 `광고비 집행`·`직원 채용` × 직접 효과 `RECURRING_EXPENSE` 있음, 각 10회. 판정 기준:
   - 모든 호출이 200이다
   - 짝 검사(`UNEXPECTED_RATE_BASIS` · `MISSING_RATE_BASIS` · `EXPENSE_WITH_REVENUE_BASIS`) 폐기가 0건이다
   - 전체 통과율이 18/20 이상이다. 남은 폐기는 텍스트·안전 검사 사유여야 한다
   - 결과를 `docs/verification/`에 기록한다

**Frontend (vitest)**

4. `suggestionTone`: 매출 비율 증가 → up, 운영비 비율 감소 → up, 반복 지출 증가 → down, 반복 수입 감소 → down
5. `LiveCardEffects`: 기존 부호 테스트가 그대로 통과한다(동작 불변)
6. 미리보기 모달(`rippleAdvice.test.tsx`): `EXPENSE_RATE_CHANGE`+`DECREASE` 추천이 `+`로 보인다
7. 미리보기 모달: 카드 키가 한글 제목이면 기존처럼 `presetId`로 요청한다. 키가 FE 프리셋 ID(`run-ads`)면 `presetId: 'run-ads'`, `customTitle: null`로 요청한다. `custom:동네 전단지`면 `customTitle: '동네 전단지'`로 요청한다. 키를 풀 수 없으면(`card_…`) CARD-10을 부르지 않고 안내 문장을 보인다. 어느 경우에도 요청 본문의 `customTitle`에 ID 문자열이 없다
8. 두 모달: 요청이 진행 중일 때 자리표시 칩 2개가 보이고, 응답(성공·실패) 뒤 사라진다. 기존 "추천을 확인하고 있어요." 상태 문장이 유지된다
9. 추천 실패·미호출 상태에서도 비율 입력과 "시뮬레이션에 적용하기"가 동작한다 (FR-AI-013)
10. `npm run typecheck`와 전체 vitest가 통과한다

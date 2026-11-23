# 나비효과 추천(CARD-10) 안정화 실측 — 2026-09-27

Spec: `docs/specs/2026-09-27-butterfly-recommendation-stability.md` (테스트 기준 3)

## 방법
- AI-I05(`POST /internal/ai/recommendations`)를 FastAPI `TestClient`로 앱 안에서 호출했다. LLM은 실제 GMS 프록시이고, 모델은 로컬 `.env` 기준 `gpt-4o-mini`, temperature 0.2다.
- 응답을 Simulation의 실제 검사 클래스 `RecommendationTextGuard`·`SafetyPolicyGuard`(빌드 산출물)로 판정했다. 형식 검사는 `CardRecommendationService.shapeProblem`이 private이라 같은 조건을 옮겨 썼다.
  - 판정 순서는 `judge()`와 같다: 텍스트 → 형식 → 안전
- 요청 문맥은 저장 초안 모달과 같다. 직접 효과 `RECURRING_EXPENSE`·`INCREASE`를 싣고, 관찰 사실은 `HAS_SETTLEMENT_FLOW`·`HAS_RECURRING_OUTFLOW`, 허용 출처는 `PRESET`·`STORE_TWIN:*`·`GENERAL_HYPOTHESIS`다.
- 운영 서버·운영 데이터는 쓰지 않았다. 프로브 스크립트는 저장소에 넣지 않았다.

## 결과

| 조건 | 변경 전 (한 덩어리 스키마) | 변경 후 (`anyOf` 3갈래 + 제목 규칙) |
|---|---|---|
| 광고비 집행 · 직접 효과 있음 | 6회 중 통과 2, 폐기 4 (`UNEXPECTED_RATE_BASIS`) | **10회 중 통과 10** |
| 직원 채용 · 직접 효과 있음 | 6회 중 통과 0, 폐기 6 (`UNEXPECTED_RATE_BASIS`) | **10회 중 통과 10** |
| HTTP | 전부 200 | 전부 200 |

- 변경 전 폐기의 원인은 전부 같다. 금액형 효과(`RECURRING_EXPENSE`·`RECURRING_INCOME`)에 `rateBasis`가 붙었다.
- 변경 후 추천 49개의 종류와 방향:
  - `REVENUE_RATE_CHANGE`·`INCREASE`: 20개 (+)
  - `EXPENSE_RATE_CHANGE`·`INCREASE`: 29개 (−)
- 매출·고객을 말하는 제목에 지출 종류가 붙은 사례는 0건이다.
- 응답 시간은 1회 약 2~4초다.

## 판정
Spec 테스트 기준 3을 통과했다.
- 모든 호출이 200이다.
- 짝 검사 폐기가 0건이다.
- 통과율이 20/20이다(기준 18/20 이상).

## 한계
- 로컬 모델 설정 기준이다. 운영이 다른 모델을 쓰면 다시 측정해야 한다.
- 표본은 조건마다 10회다. LLM 출력은 확률적이라, 앞으로 폐기가 전혀 없다는 보장은 아니다. 짝 오류는 스키마가 막고, 텍스트·안전 검사는 그대로 동작한다.

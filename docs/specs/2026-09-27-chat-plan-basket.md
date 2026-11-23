# 챗봇 계획 바구니 (여러 계획을 함께 가정 계산)

작성일: 2026-09-27

Jira: S15P21A308-493 (Sprint 4)

근거 Requirement:
- FR-AI-005 (Tool 반환값만 금융 결과로 사용)
- FR-AI-010 (AI 는 잔액·Cash Gap 등을 직접 계산하지 않는다)
- FR-AI-016 (AI에게 물어보기)
- FR-AI-020 (질의응답은 조회·설명 전용 — 저장하지 않는다)
- FR-AI-021 (대화는 저장하지 않는다)

관련 API:
- AI-11 질의응답 (응답 필드 추가: `collect.items`, `actions[].payload.items`, 하위 호환)

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-27-chat-agent-and-area-insights.md
- docs/specs/2026-09-27-chat-launcher-and-sim-autopilot.md

요구사항과 차이:
- 없음

API 변경 여부:
- 있음 (응답 필드 추가, 하위 호환. 요청 변경 없음)

Event Contract 변경 여부:
- 없음

## 목표

2026-09-27 사용자 요청. 지금 가정 계산은 카드 한 장만 다룬다 — "직원 채용 월 120만원, 12월부터" 뒤에 "아 장비 렌탈도 같이" 라고 하면 장비 렌탈이 직원 채용을 **대체**한다. 대화에 나온 계획을 **바구니**로 모아 한 번에 계산한다.

| 사장님 말 | 동작 |
|---|---|
| 직원 채용 해볼까? 월 120만원, 12월부터 | 바구니 [직원 채용] → 계산 |
| 아 장비 렌탈도 같이 | [직원 채용, 장비 렌탈] — 장비 렌탈 금액을 되묻는다. 직원 채용은 남는다 |
| 월 30만원 | 두 계획을 **합쳐** 계산 |
| 아니 직원 말고 알바로 | 직원 채용 → 알바 채용으로 교체 |
| 장비 렌탈은 빼줘 | 바구니에서 뺀다 |

## 구현 범위 — 서버

1. `WHAT_IF_SIMULATE` 파라미터에 `items` 추가 — JSON 배열 문자열, 원소 `{presetId, title, flow, amount, startMonth, durationMonths}`(기존 단일 파라미터와 같은 뜻). 최대 5개. `items` 가 없으면 기존 단일 파라미터를 원소 하나로 본다(하위 호환).
2. 가드(`WhatIfDraftGuard`)·이어받기(`WhatIfCarryOver`)는 원소마다 적용한다 — 금액·시작 달·기간은 사장님이 대화(현재 + 앞선 사용자 턴)에서 말한 값만 남긴다. 원소가 하나일 때의 이어받기 동작은 지금과 같다(알바 3연타 회귀 금지). 원소가 여럿이면 빠진 값은 이어받지 않고 되묻는다(어느 계획의 값인지 결정적으로 가릴 수 없다).
3. 계산(`EphemeralPlanPreview`)에 여러 장 계산을 더한다 — 같은 Snapshot 위에서 카드들을 한 번에 `computePlacement`(시뮬레이션 화면과 같은 경로). 카드 ID 는 원소마다 다르게. 기존 한 장 계산은 여러 장 계산의 특수 경우로 둔다(결과 동일).
4. 도구 결과: 원소별 `presetId/title/amount/startMonth/durationMonths/missing` 목록 `items` 와 합친 결과(`months/baseline/plan/...` 기존 키). 하나라도 빠졌으면 `NEEDS_INPUT` — 첫 번째로 빠진 원소의 첫 번째 빠진 항목만 묻는다("「장비 렌탈」 계획을 계산하려면 한 달에 드는 금액을 알려 주세요…"). 원소별 기간 밖 시작 달은 기존 규칙(1년 뒤 보정)을 원소마다.
5. 응답:
   - `collect.items: CollectItem[]` — `CollectItem(title, presetId, amount, startMonth, durationMonths, missing)`. 가정 계산 턴에 늘 1개 이상. 기존 `collect` 최상위 필드는 **초점 원소**(빠진 게 있는 첫 원소, 없으면 마지막 원소)를 그대로 싣는다(하위 호환).
   - `actions[].payload.items: ActionPayloadItem[]` — `(presetId, title, amount, startMonth, durationMonths)`. 최상위 필드는 첫 원소(하위 호환).
   - 그래프 `MONTHLY_BALANCE` 의 `PLAN` 시리즈 = 바구니 전체를 합친 잔액. 라벨은 원소가 둘 이상이면 "계획 N개 함께".
   - 지표는 합친 결과로(기존 코드 그대로). 원소별 금액 지표 `WHAT_IF_ITEM_{n}_AMOUNT`(KRW, 라벨 "「제목」 한 달 금액"/"「제목」 금액") 를 더한다.
6. `WHAT_IF_BEST_START`·`WHAT_IF_LIMIT` 은 **바꾸지 않는다**(한 계획 기준). 바구니와 섞지 않는다 — 한계로 밝힌다.
7. 플래너(ai-service `prompts.py`) 규칙: 앞선 대화에 가정 계산 계획이 있고 사장님이 "~도 같이/추가로/그리고 ~도" → 앞 계획들 + 새 계획을 `items` 로, "~말고/대신/바꿔서" → 해당 원소 교체, "~빼줘/빼고" → 제외. 앞 계획의 값은 앞선 사용자 말에서 가져온다(짐작 금지 — 가드가 지운다). 계획이 하나면 `items` 대신 기존 단일 파라미터를 써도 된다.
8. 게이트웨이 계약(`AiPublicContract`: `ChatCollect.items`, `ChatCollectItem`, `ChatActionPayload.items`, `ChatActionPayloadItem`), `docs/api-spec/endpoints/ai.md` AI-11.

## 구현 범위 — 화면

1. 모은 조건 카드: `collect.items` 가 둘 이상이면 계획마다 한 줄(무엇 · 금액 · 시작 달 · 기간 칸, ✓/물어보는 중), 빠진 게 있는 첫 계획 강조. 하나면 지금 카드 그대로. 상태 문구 "계획 2개를 모으는 중이에요" / "계획 2개 조건이 다 모였어요 · 저장하지 않고 계산했어요".
2. 가정 계산 그래프 라벨이 "계획 N개 함께" 면 그대로 쓴다.
3. 이 조건 그대로 시뮬레이션 열기: `payload.items` 전부를 핸드오프에 담는다. `LiveScenarioEditor` 는 원소마다 카드 선택·금액·(기간 단계에서) 시작 달·기간을 채운다. 모르는 프리셋 원소는 건너뛰고 배너에 "「…」 카드는 직접 골라 주세요". [AI가 이어서 진행]은 채운 카드 전부로 진행.
4. `schema.d.ts` 계약 반영.

## 제외 범위

- 시작 달 찾기·한도 찾기의 바구니 적용. 바구니 저장(대화가 사라지면 바구니도 사라진다 — FR-AI-021).
- 비율·일수 카드(기존처럼 계산 안 함 — 그 원소는 UNSUPPORTED 안내).

## 핵심 설계

- 숫자는 엔진: 여러 장도 시뮬레이션 화면과 같은 `computePlacement` 한 번.
- 가드는 원소별 — 말하지 않은 값은 원소마다 지운다. 여러 원소에 금액이 뒤바뀌는 경우는 결정적으로 막을 수 없으므로 모은 조건 카드·지표에 원소별 금액을 보여 사장님이 확인하게 한다.
- 하위 호환: 원소 하나면 응답·동작이 지금과 같다.

## API 영향

AI-11 응답: `collect.items`, `actions[].payload.items` 추가. 기존 필드 변경 없음.

## DB 영향

없음.

## Event 영향

없음.

## 예외 상황

- 원소 6개 이상 → 앞 5개만, limitation "한 번에 5개까지 계산해요".
- 원소 중 UNSUPPORTED(비율 카드) → 그 원소를 빼고 계산하지 않고, 기존 UNSUPPORTED 안내로 되돌린다(부분 계산 금지).
- 같은 프리셋 두 번 → 하나로 합치지 않고 제목에 번호를 붙이지도 않는다 — 두 장 그대로(사장님 말 그대로).

## 테스트 기준

- 서버: 두 원소 합산 = 두 카드를 시뮬레이션 화면 경로로 계산한 값, 한 원소 결과가 기존과 동일(회귀), 원소별 가드(말하지 않은 금액 제거), 둘째 원소 금액 되묻기 문구, collect.items·payload.items, 교체·제외는 플래너 테스트(pytest), 원소 한도 5, UNSUPPORTED 원소, 계약 테스트.
- 화면: 여러 계획 카드 렌더·강조, 핸드오프 여러 장 채움(쓰기 없음)·자동 진행 여러 장, 한 원소 회귀.
- simulation·gateway 전체, AI pytest, 계약 복제 검사, 프론트 전체.

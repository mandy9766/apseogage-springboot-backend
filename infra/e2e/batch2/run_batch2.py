# -*- coding: utf-8 -*-
"""배치2 — 오늘 바꾼 지키기형 목표(V6 → V7)가 실제로 효과가 있는지.

**질문**: 통장이 넉넉한 가게에서 V6 는 왜 순위를 못 매겼고, V7 은 왜 매기는가.

| 시나리오 | 정책 | 기대 |
|---|---|---|
| D1 | `V6_20260908` | 목표 = 매출 × 30%, 비교 대상 = **월말 잔액**. 통장 2억이 목표를 압도 → **미달 0원** → 후보가 전부 동점이라 순위가 무의미 |
| D2 | `V7_20260921` | 목표 = 그 달 순현금 × 30%, 비교 대상 = **그 달 순현금**. 통장 크기와 무관 → 배치마다 **실제로 갈림** |
| D3 | 두 결과 대조 | 같은 달의 목표선이 각자 공식대로 서로 다른 값이어야 한다 |

D3 이 이 배치의 핵심이다. 같은 가게·같은 카드·같은 Twin 에 **정책만 바꿔** 두 번 돌리고,
2026-09(순현금 +430만, 매출 1,450만)의 목표선을 비교한다:

- V6 → 1,450만 × 30% = **435만** (매출 기준)
- V7 → 430만 × 30% = **129만** (순현금 기준)

그리고 적자달(2027-01, 순현금 −70만)은 V7 에서 **비율을 곱하지 않은 −70만 그대로**여야 한다.
곱하면 −21만이 되어 "적자를 49만 더 내도 통과"로 부호가 뒤집힌다.

사전 준비는 batch1/README.md 와 같다(같은 스택·같은 목 서버). 실행:

    python infra/e2e/batch2/run_batch2.py
"""
from __future__ import annotations

import os
import sys
import threading
import time
import uuid

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import common as c  # noqa: E402
from common import check  # noqa: E402

sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "batch1"))
import fin_mock  # noqa: E402

LABEL = "e2e batch2"
RICH_TWIN = 103  # 개시 잔액 2억 — V6 를 무력화시키는 조건 그대로

# 목 서버의 계절 기준선에서 뽑은 값. 기대값을 코드가 아니라 같은 원천에서 만든다.
SEPTEMBER = 0
JANUARY = 4  # 2027-01 — 순현금 −70만인 적자달


def seed(scenario_id: str) -> int:
    version_pk = c.seed_scenario(scenario_id, RICH_TWIN, LABEL)
    # 성수기(5월)와 적자달(1월)이 섞인 허용월 — 배치에 따라 순현금이 크게 갈린다.
    c.seed_card(version_pk, "card_aircon", "에어컨 교체", 5_000_000, [1, 4, 8], cost_rate=0.02)
    c.seed_card(version_pk, "card_ad", "광고 집행", 2_000_000, [2, 5, 7],
                sales_rate=0.05, cost_rate=0.01)
    return version_pk


def run_policy(scenario: str, policy: dict) -> dict:
    """정책 하나로 접수→Worker→저장까지 태우고 1등 후보의 월별 목표표를 돌려준다."""
    scenario_id = f"scn_e2e_{scenario.lower()}_" + uuid.uuid4().hex[:8]
    seed(scenario_id)
    status, body = c.submit(scenario_id, RICH_TWIN, policy)
    check(scenario, f"{policy['policyVersion']} 접수", status == 202, f"status={status}")
    if status != 202:
        return {}
    final = c.wait_for_job(body["jobId"])
    check(scenario, "Job 이 SUCCEEDED 로 끝난다", final == "SUCCEEDED", f"status={final}")
    if final != "SUCCEEDED":
        return {}
    goal = c.goal_of(body["jobId"])
    goal["_jobId"] = body["jobId"]
    return goal


def month_row(goal: dict, index: int) -> dict:
    label = fin_mock.month_label(index)
    return next((m for m in goal.get("monthly", []) if m.get("month") == label), {})


def scenario_d1_v6() -> dict:
    print("\n=== D1. 통장 2억 + V6 → 목표가 무력화된다 ===")
    goal = run_policy("D1", c.V6_POLICY)
    if not goal:
        return {}
    september = month_row(goal, SEPTEMBER)
    expected = round(fin_mock.REVENUE[SEPTEMBER] * 0.30)
    check("D1", "목표선이 '매출 × 30%' 다",
          september.get("targetBalance") == expected,
          f"target={september.get('targetBalance'):,} / 매출 {fin_mock.REVENUE[SEPTEMBER]:,}×0.3={expected:,}")
    check("D1", "비교 대상이 월말 잔액이고 2억이 목표를 압도한다",
          (september.get("endingBalance") or 0) > expected * 10,
          f"endingBalance={september.get('endingBalance'):,}")
    check("D1", "그래서 미달이 한 푼도 안 난다 — 후보를 줄 세울 수 없다",
          goal.get("totalShortfall") == 0 and goal.get("shortfallMonthCount") == 0,
          f"미달 {goal.get('shortfallMonthCount')}개월 / 합계 {goal.get('totalShortfall')}원")
    print(f"       근거: {c.selection_reason(goal['_jobId'])}")
    return goal


def scenario_d2_v7() -> dict:
    print("\n=== D2. 같은 가게 + V7 → 흐름 기준이라 실제로 갈린다 ===")
    goal = run_policy("D2", c.V7_POLICY)
    if not goal:
        return {}
    september = month_row(goal, SEPTEMBER)
    net = fin_mock.REVENUE[SEPTEMBER] - fin_mock.EXPENSE[SEPTEMBER]
    expected = round(net * 0.30)
    check("D2", "목표선이 '그 달 순현금 × 30%' 다",
          september.get("targetBalance") == expected,
          f"target={september.get('targetBalance'):,} / 순현금 {net:,}×0.3={expected:,}")
    check("D2", "통장 2억을 쳐다보지 않는다 — 목표가 V6 보다 훨씬 작다",
          september.get("targetBalance") < round(fin_mock.REVENUE[SEPTEMBER] * 0.30),
          f"V7 {september.get('targetBalance'):,} < V6 {round(fin_mock.REVENUE[SEPTEMBER]*0.30):,}")
    check("D2", "미달이 실제로 발생해 순위가 갈린다",
          (goal.get("totalShortfall") or 0) > 0,
          f"미달 {goal.get('shortfallMonthCount')}개월 / 합계 {goal.get('totalShortfall'):,}원")

    january = month_row(goal, JANUARY)
    raw = fin_mock.REVENUE[JANUARY] - fin_mock.EXPENSE[JANUARY]
    check("D2", "적자달 목표는 비율을 곱하지 않은 원값 (부호 뒤집힘 방지)",
          january.get("targetBalance") == raw == january.get("baselineNetCashflow"),
          f"target={january.get('targetBalance'):,} / 기준 순현금 {raw:,} "
          f"(비율을 곱했다면 {round(raw*0.30):,})")
    print(f"       근거: {c.selection_reason(goal['_jobId'])}")
    return goal


def scenario_d3_compare(v6: dict, v7: dict):
    print("\n=== D3. 두 정책 대조 — 같은 입력, 다른 목표선 ===")
    if not v6 or not v7:
        check("D3", "두 실행 결과가 모두 필요하다", False)
        return
    v6_september, v7_september = month_row(v6, SEPTEMBER), month_row(v7, SEPTEMBER)
    check("D3", "같은 달의 목표선이 정책마다 다르다",
          v6_september.get("targetBalance") != v7_september.get("targetBalance"),
          f"V6 {v6_september.get('targetBalance'):,} vs V7 {v7_september.get('targetBalance'):,}")
    check("D3", "V6 는 못 갈랐고 V7 은 갈랐다",
          v6.get("totalShortfall") == 0 and (v7.get("totalShortfall") or 0) > 0,
          f"V6 미달 {v6.get('totalShortfall'):,}원 / V7 미달 {v7.get('totalShortfall'):,}원")
    check("D3", "V6 저장분이 V6 규칙으로 계산된다 (하위 호환)",
          v6_september.get("targetBalance") == round(fin_mock.REVENUE[SEPTEMBER] * 0.30))
    # 두 정책 모두 접수·저장에 성공했다는 것이 곧 V29 CHECK 가 두 리터럴을 받는다는 증거다.
    check("D3", "V29 CHECK 가 V6·V7 두 조합을 모두 받는다",
          bool(v6.get("monthly")) and bool(v7.get("monthly")),
          "두 정책 모두 goal_evaluation 저장됨")


def main():
    threading.Thread(target=fin_mock.serve, args=(9099,), daemon=True).start()
    time.sleep(1)
    c.clean_previous(LABEL)
    try:
        v6 = scenario_d1_v6()
        v7 = scenario_d2_v7()
        scenario_d3_compare(v6, v7)
    except Exception as failure:  # noqa: BLE001
        check("배치2", "실행 중 예외", False, repr(failure))
    return c.report()


if __name__ == "__main__":
    sys.exit(main())

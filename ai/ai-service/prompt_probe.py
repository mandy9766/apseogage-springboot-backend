# -*- coding: utf-8 -*-
"""프롬프트 제어 실험 — 앱 코드를 바꾸지 않고 변형만 실제 LLM에 던져 비교한다.

측정: 결과 N / 카드당 남은 월 수 / 3항목 검증 통과 / 소요.
사용: .venv/Scripts/python.exe prompt_probe.py
"""
import asyncio, json, sys, time
sys.stdout.reconfigure(encoding='utf-8', errors='replace')

from app.config import Settings
from app.llm.client import StructuredLlm
from app.llm import prompts
from app import reduction

M12 = ["2026-09", "2026-10", "2026-11", "2026-12", "2027-01", "2027-02",
       "2027-03", "2027-04", "2027-05", "2027-06", "2027-07", "2027-08"]
SC = [90, 85, 78, 70, 64, 58, 52, 46, 40, 34, 28, 22]

TARGET, FLOOR = 200, 20


def fixture():
    """비잠금 12장 × 12개월 + 잠금 1장. 잠금이 규칙 2를 계속 지키는지 같이 본다."""
    cards = []
    for i in range(12):
        cards.append({"cardId": "c%02d" % i, "locked": False,
                      "months": [{"month": m, "score": (SC[j] + i * 3) % 101}
                                 for j, m in enumerate(M12)]})
    cards.append({"cardId": "locked_x", "locked": True,
                  "months": [{"month": "2026-12", "score": 50}]})
    return cards


def keep_plan(cards, target_n, floor_n):
    """Backend 가 정하는 '카드당 남길 개수'. 결정론적 산수다 — AI 에게 맡기지 않는다.

    전부 1개에서 시작해 곱이 target 을 넘지 않는 선까지 하나씩 올린다.
    점수 폭이 큰 카드(고를 값어치가 큰 카드)부터 여유를 준다.
    """
    free = [c for c in cards if not c.get("locked")]
    plan = {c["cardId"]: 1 for c in free}
    n = 1
    order = sorted(free, key=lambda c: -(max(m["score"] for m in c["months"])
                                         - min(m["score"] for m in c["months"])))
    changed = True
    while changed:
        changed = False
        for c in order:
            cid, cur = c["cardId"], plan[c["cardId"]]
            if cur >= len(c["months"]):
                continue
            if n // cur * (cur + 1) <= target_n:
                n = n // cur * (cur + 1)
                plan[cid] = cur + 1
                changed = True
    return plan, n


def user_message_v0(cards):
    return prompts.search_reduction_user_message(
        {"operatingPolicy": "KEEP_RESERVE", "currentN": product(cards),
         "targetN": TARGET, "floorN": FLOOR, "cards": cards})


def user_message_v2(cards, plan):
    """V2 — 카드마다 '남길 개수'를 Backend 가 계산해 못박는다."""
    lines = [
        "운영 유형: KEEP_RESERVE",
        f"현재 조합 수(N): {product(cards)}",
        f"목표 조합 수: {TARGET}",
        f"다양성 하한: {FLOOR}",
        "",
        "아래 '남길 개수'는 서버가 계산한 값입니다. 정확히 그 개수만 남기십시오.",
        "당신이 고를 것은 '몇 개'가 아니라 '어느 달'입니다.",
        "",
        "카드별 허용월과 점수 (score가 낮을수록 먼저 제거할 후보):",
    ]
    for c in cards:
        if c.get("locked"):
            lines.append(f"  - {c['cardId']} (locked — 건드리지 마십시오. 원본 그대로 돌려주십시오)")
        else:
            lines.append(f"  - {c['cardId']} (남길 개수: 정확히 {plan[c['cardId']]}개)")
        for m in c["months"]:
            lines.append(f"      {m['month']}: score={m['score']}")
    return "\n".join(lines)


RULES_V2 = """
절대 규칙:
1. 각 카드가 원래 가진 허용월 목록 밖의 월을 제안하지 마십시오. 부분집합만 남기십시오.
2. locked=true인 카드는 절대 건드리지 마십시오 — 원래 허용월을 그대로 돌려주십시오.
3. 응답에 모든 카드를 포함하십시오. 카드를 통째로 빼거나 months를 0개로 만들지
   마십시오 — 빠진 카드는 전체 제안이 버려집니다.
4. score가 낮은 월부터 먼저 제거하십시오. score는 0~100으로 정규화된 값이며
   원 단위 금액이 아닙니다 — 금액을 계산하거나 추정하지 마십시오.
5. 각 카드에 적힌 '남길 개수'를 정확히 지키십시오. 더 남기거나 덜 남기지 마십시오.
   조합 수 계산은 서버가 이미 끝냈습니다 — 당신은 곱셈을 하지 않아도 됩니다."""

SYS_V2_SAFE = (
    "당신은 자동 배치 탐색공간을 줄이는 역할입니다. 각 카드에서 어느 실행 월을 "
    "남길지 고릅니다. 실제 계산은 하지 않습니다.\n\n"
    "성향: 점수가 가장 높은 달을 우선 남기되, 서로 붙어 있는 달만 고르지 말고 "
    "기간이 겹치지 않게 퍼뜨리십시오." + RULES_V2)

SYS_V2_AGGR = (
    "당신은 자동 배치 탐색공간을 줄이는 역할입니다. 각 카드에서 어느 실행 월을 "
    "남길지 고릅니다. 실제 계산은 하지 않습니다.\n\n"
    "성향: 점수가 가장 높은 달을 남기십시오. 점수가 같으면 이른 달을 고르십시오."
    + RULES_V2)


def product(cards):
    n = 1
    for c in cards:
        if not c.get("locked"):
            n *= len(c["months"])
    return n


def result_n(cards, proposal):
    by = {c["cardId"]: c for c in proposal}
    n = 1
    for c in cards:
        if c.get("locked"):
            continue
        n *= len(by.get(c["cardId"], {}).get("months") or [])
    return n


async def run(client, label, system, user, temp):
    t0 = time.time()
    try:
        data = await client.complete(system=system, user=user,
                                     schema_name="probe", schema=prompts.SEARCH_REDUCTION_SCHEMA,
                                     temperature=temp, timeout=60.0)
    except Exception as e:
        return {"변형": label, "오류": type(e).__name__}
    secs = round(time.time() - t0, 1)
    cards = fixture()
    prop = data.get("reducedCards") or []
    valid = reduction.validate_round(cards, prop)
    by = {c["cardId"]: len(c.get("months") or []) for c in prop}
    free_counts = sorted(by[c["cardId"]] for c in cards if not c.get("locked") and c["cardId"] in by)
    return {"변형": label, "temp": temp, "검증": "통과" if valid else "실패",
            "결과 N": result_n(cards, prop), "카드당 월수": free_counts,
            "잠금 카드 월수": by.get("locked_x"), "소요": "%ss" % secs}


async def main():
    cfg = Settings()
    client = StructuredLlm(cfg)
    cards = fixture()
    n0 = product(cards)
    plan, planned_n = keep_plan(cards, TARGET, FLOOR)
    print("입력: 비잠금 12장 × 12개월 + 잠금 1장")
    print("시작 N = %s   목표 = %d   하한 = %d" % (f"{n0:,}", TARGET, FLOOR))
    print("Backend 가 계산한 남길 개수 = %s  → 예상 N = %d\n"
          % (sorted(plan.values(), reverse=True), planned_n))

    u0, u2 = user_message_v0(cards), user_message_v2(cards, plan)
    jobs = [
        run(client, "V0 현재(안전형)", prompts.SEARCH_REDUCTION_SYSTEM_CONSERVATIVE, u0, 0.0),
        run(client, "V0 현재(과감형)", prompts.SEARCH_REDUCTION_SYSTEM_AGGRESSIVE, u0, 0.7),
        run(client, "V2 개수지시(안전형)", SYS_V2_SAFE, u2, 0.0),
        run(client, "V2 개수지시(과감형)", SYS_V2_AGGR, u2, 0.7),
    ]
    rows = await asyncio.gather(*jobs)
    print("%-20s %5s %6s %16s %-28s %s"
          % ("변형", "temp", "검증", "결과 N", "카드당 월수(12장)", "소요"))
    for r in rows:
        if "오류" in r:
            print("%-20s  오류: %s" % (r["변형"], r["오류"]))
            continue
        print("%-20s %5s %6s %16s %-28s %s"
              % (r["변형"], r["temp"], r["검증"], f"{r['결과 N']:,}",
                 str(r["카드당 월수"]), r["소요"]))
    print("\n잠금 카드 월수(1개 유지돼야 함): %s"
          % [r.get("잠금 카드 월수") for r in rows if "오류" not in r])


asyncio.run(main())

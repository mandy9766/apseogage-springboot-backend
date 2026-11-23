# -*- coding: utf-8 -*-
"""역산 목표를 주면 지키는가 — 라운드 목표 N / 카드당 평균 개수 / 카드별 정확한 개수 비교."""
import asyncio, sys, time, math
sys.stdout.reconfigure(encoding='utf-8', errors='replace')
from app.config import Settings
from app.llm.client import StructuredLlm
from app.llm import prompts
from app import reduction
from prompt_probe import fixture, keep_plan, product, TARGET, FLOOR
from cascade_probe import server_n

HEAD = ("당신은 자동 배치 탐색공간을 줄이는 역할입니다. 어느 카드의 어느 실행 월을 "
        "남길지 고릅니다. 금액을 계산하거나 추정하지 않습니다.\n\n")
TAIL = """
절대 규칙:
1. 원래 허용월 목록 밖의 월을 제안하지 마십시오. 부분집합만 남기십시오.
2. locked=true 인 카드는 절대 건드리지 마십시오 — 원래 허용월 그대로 돌려주십시오.
3. 모든 카드를 응답에 포함하고, 어떤 카드도 months 를 0개로 만들지 마십시오.
4. score 가 낮은 월부터 먼저 제거하십시오. score 는 0~100 정규화 값입니다."""

def msg(cards, extra_lines):
    lines = [f"현재 조합 수(N): {product(cards):,}", f"최종 목표 조합 수: {TARGET}",
             f"다양성 하한: {FLOOR}"] + extra_lines + ["", "카드별 허용월과 점수:"]
    for c in cards:
        tag = " (locked — 원본 그대로)" if c.get("locked") else ""
        lines.append(f"  - {c['cardId']}{tag}")
        lines.append("      " + ", ".join(f"{m['month']}:{m['score']}" for m in c["months"]))
    return "\n".join(lines)

def per_card_msg(cards, plan):
    lines = [f"현재 조합 수(N): {product(cards):,}", f"목표 조합 수: {TARGET}",
             f"다양성 하한: {FLOOR}", "", "카드별 허용월과 점수 (남길 개수는 서버가 역산한 값입니다):"]
    for c in cards:
        if c.get("locked"):
            lines.append(f"  - {c['cardId']} (locked — 원본 그대로)")
        else:
            lines.append(f"  - {c['cardId']} — 남길 개수: 정확히 {plan[c['cardId']]}개")
        lines.append("      " + ", ".join(f"{m['month']}:{m['score']}" for m in c["months"]))
    return "\n".join(lines)

async def one(client, label, system, user, temp):
    cards = fixture(); t0 = time.time()
    try:
        d = await client.complete(system=system, user=user, schema_name="b",
                                  schema=prompts.SEARCH_REDUCTION_SCHEMA,
                                  temperature=temp, timeout=90.0)
    except Exception as e:
        return {"label": label, "temp": temp, "err": type(e).__name__}
    prop = d.get("reducedCards") or []
    by = {c["cardId"]: len(c.get("months") or []) for c in prop}
    return {"label": label, "temp": temp, "N": server_n(cards, prop),
            "검증": reduction.validate_round(cards, prop),
            "월수": sorted(by.get(c["cardId"], 0) for c in cards if not c.get("locked")),
            "초": round(time.time() - t0, 1)}

async def main():
    client = StructuredLlm(Settings())
    cards = fixture(); n0 = product(cards); free = 12
    plan, planned = keep_plan(cards, TARGET, FLOOR)

    # 형님 방식: 3라운드에 걸쳐 균등하게 줄인다 → 라운드당 (n0/target)^(1/3) 배
    r1_target = int(n0 / ((n0 / TARGET) ** (1 / 3)))
    r1_per_card = (r1_target) ** (1 / free)
    print("시작 N = %s   최종 목표 = %d" % (f"{n0:,}", TARGET))
    print("역산: 1라운드 목표 N = %s  → 카드당 %.2f개 (12장 기준)" % (f"{r1_target:,}", r1_per_card))
    print("한방 역산: 카드별 개수 %s → N = %d\n" % (sorted(plan.values(), reverse=True), planned))

    A = HEAD + "성향: 목표에 확실히 닿도록 줄이십시오." + TAIL
    jobs = []
    for temp in (0.0, 0.7):
        jobs.append(one(client, "① 라운드목표 N만", A,
                        msg(cards, ["", f"이번 라운드 목표: 조합 수를 {r1_target:,} 이하로 만드십시오.",
                                    "조합 수 = 카드마다 남긴 달 개수를 전부 곱한 값입니다."]), temp))
        jobs.append(one(client, "② 목표N+카드당평균", A,
                        msg(cards, ["", f"이번 라운드 목표: 조합 수를 {r1_target:,} 이하로 만드십시오.",
                                    f"역산하면 **카드당 약 {r1_per_card:.1f}개**만 남기면 됩니다.",
                                    "잠기지 않은 카드 12장 전부에 이 개수를 적용하십시오."]), temp))
        jobs.append(one(client, "③ 카드별 정확한 개수", A, per_card_msg(cards, plan), temp))
    rows = await asyncio.gather(*jobs)
    print("%-20s %5s %20s %-34s %s" % ("주는 방식", "temp", "서버가 센 N", "카드당 월수", "초"))
    for r in sorted(rows, key=lambda x: (x["label"], x["temp"])):
        if "err" in r:
            print("%-20s %5s 오류 %s" % (r["label"], r["temp"], r["err"])); continue
        print("%-20s %5s %20s %-34s %s"
              % (r["label"], r["temp"], f"{r['N']:,}", str(r["월수"]), r["초"]))
    print("\n1라운드 목표 %s 를 기준으로 달성 여부:" % f"{r1_target:,}")
    for r in sorted(rows, key=lambda x: (x["label"], x["temp"])):
        if "err" not in r:
            print("  %-20s temp %.1f  %s" % (r["label"], r["temp"],
                  "달성" if r["N"] <= r1_target else "미달 (%.0f배 초과)" % (r["N"] / r1_target)))

asyncio.run(main())

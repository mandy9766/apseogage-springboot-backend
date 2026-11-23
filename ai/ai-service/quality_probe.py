# -*- coding: utf-8 -*-
"""V2 가 고른 달이 실제로 점수 상위인가 — 개수만 맞추고 아무거나 고르면 축소가 무의미하다."""
import asyncio, sys, time
sys.stdout.reconfigure(encoding='utf-8', errors='replace')
from app.config import Settings
from app.llm.client import StructuredLlm
from app.llm import prompts
from prompt_probe import (fixture, keep_plan, user_message_v2, SYS_V2_SAFE, SYS_V2_AGGR,
                          TARGET, FLOOR, product)

async def main():
    client = StructuredLlm(Settings())
    cards = fixture()
    plan, planned = keep_plan(cards, TARGET, FLOOR)
    u = user_message_v2(cards, plan)
    scores = {c["cardId"]: {m["month"]: m["score"] for m in c["months"]} for c in cards}

    for label, sysmsg, temp in [("안전형", SYS_V2_SAFE, 0.0), ("과감형", SYS_V2_AGGR, 0.7)]:
        t0 = time.time()
        d = await client.complete(system=sysmsg, user=u, schema_name="q",
                                  schema=prompts.SEARCH_REDUCTION_SCHEMA,
                                  temperature=temp, timeout=60.0)
        print("=== %s (%.1fs) ===" % (label, time.time() - t0))
        hit = tot = 0
        for c in d.get("reducedCards") or []:
            cid = c["cardId"]
            if cid == "locked_x":
                continue
            sc = scores[cid]
            k = plan[cid]
            top = [m for m, _ in sorted(sc.items(), key=lambda x: -x[1])[:k]]
            picked = c.get("months") or []
            inter = len(set(picked) & set(top))
            hit += inter; tot += k
            print("  %-6s 남길 %d개 | 고른 달 %-28s 점수 %-14s | 상위%d 일치 %d/%d"
                  % (cid, k, ",".join(picked), ",".join(str(sc[m]) for m in picked), k, inter, k))
        print("  → 상위 점수 달 적중률 %d/%d (%.0f%%)\n" % (hit, tot, hit / tot * 100))

asyncio.run(main())

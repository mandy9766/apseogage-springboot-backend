# -*- coding: utf-8 -*-
"""기존 프롬프트에서 '곱셈 금지' 규칙만 뒤집으면 되는가 — 최소 변경 검증."""
import asyncio, sys, time
sys.stdout.reconfigure(encoding='utf-8', errors='replace')
from app.config import Settings
from app.llm.client import StructuredLlm
from app.llm import prompts
from app import reduction
from prompt_probe import fixture, product, TARGET, FLOOR
from cascade_probe import server_n

BASE_HEAD = ("당신은 자동 배치 탐색공간을 줄이는 역할입니다. 어느 카드의 어느 실행 월을 "
             "남길지 고릅니다. 실제 계산은 하지 않습니다.\n\n")

# 규칙 1~4·6 은 기존 그대로. 5번만 바꾼다.
def rules(rule5):
    return f"""
절대 규칙:
1. 각 카드가 원래 가진 허용월 목록 밖의 월을 제안하지 마십시오. 부분집합만 남기십시오.
2. locked=true인 카드는 절대 건드리지 마십시오 — 원래 허용월을 그대로 돌려주십시오.
3. 응답에 모든 카드를 포함하십시오. 카드를 통째로 빼거나 months를 0개로 만들지
   마십시오 — 빠진 카드는 전체 제안이 버려집니다.
4. score가 낮은 월부터 먼저 제거하십시오. score는 0~100으로 정규화된 값이며
   원 단위 금액이 아닙니다 — 금액을 계산하거나 추정하지 마십시오.
{rule5}
6. floorN 밑으로는 줄이지 마십시오 — 다양성을 위해 최소한 이 개수는 남아야 합니다."""

R5_ORIG = ("5. 몇 개가 남았는지 세거나 곱셈을 하지 마십시오. 실제 개수는 서버가 셉니다.\n"
           "   당신은 어느 월을 남길지만 고르면 됩니다.")

R5_MULT = ("5. 카드마다 남긴 달의 개수를 **전부 곱해** 조합 수를 구하십시오. 그 값이 목표\n"
           "   조합 수 이하가 될 때까지 달을 더 빼십시오. 목표를 넘으면 아직 덜 줄인 것입니다.")

R5_MULT_HINT = ("5. 카드마다 남긴 달의 개수를 **전부 곱해** 조합 수를 구하십시오. 그 값이 목표\n"
                "   조합 수 이하가 될 때까지 달을 더 빼십시오. 조합 수는 곱이라서 줄어드는 속도가\n"
                "   매우 빠릅니다 — 카드가 10장 넘으면 카드당 1~3개만 남겨야 목표에 닿습니다.")

VARIANTS = [
    ("기존 그대로",        BASE_HEAD + "성향: 조금만 줄이십시오. 목표(targetN)를 넘기는 선에서 선택지를 최대한 남기십시오." + rules(R5_ORIG)),
    ("곱셈 허용만",        BASE_HEAD + "성향: 목표(targetN)에 확실히 닿도록 과감히 줄이십시오." + rules(R5_MULT)),
    ("곱셈 + 규모 힌트",   BASE_HEAD + "성향: 목표(targetN)에 확실히 닿도록 과감히 줄이십시오." + rules(R5_MULT_HINT)),
]

async def one(client, label, system, temp):
    cards = fixture()
    user = prompts.search_reduction_user_message(
        {"operatingPolicy": "KEEP_RESERVE", "currentN": product(cards),
         "targetN": TARGET, "floorN": FLOOR, "cards": cards})
    t0 = time.time()
    try:
        d = await client.complete(system=system, user=user, schema_name="m",
                                  schema=prompts.SEARCH_REDUCTION_SCHEMA,
                                  temperature=temp, timeout=90.0)
    except Exception as e:
        return {"label": label, "temp": temp, "err": type(e).__name__}
    prop = d.get("reducedCards") or []
    n = server_n(cards, prop)
    by = {c["cardId"]: len(c.get("months") or []) for c in prop}
    return {"label": label, "temp": temp, "N": n, "목표": n <= TARGET,
            "검증": reduction.validate_round(cards, prop),
            "월수": sorted(by[c["cardId"]] for c in cards if not c.get("locked")),
            "초": round(time.time() - t0, 1)}

async def main():
    c = StructuredLlm(Settings())
    print("시작 N = %s   목표 = %d\n" % (f"{product(fixture()):,}", TARGET))
    jobs = []
    for label, sysmsg in VARIANTS:
        for temp in (0.0, 0.7):
            jobs.append(one(c, label, sysmsg, temp))
    rows = await asyncio.gather(*jobs)
    print("%-16s %5s %20s %8s %-30s %s" % ("변형", "temp", "서버가 센 N", "목표달성", "카드당 월수", "초"))
    for r in rows:
        if "err" in r:
            print("%-16s %5s  오류 %s" % (r["label"], r["temp"], r["err"])); continue
        print("%-16s %5s %20s %8s %-30s %s"
              % (r["label"], r["temp"], f"{r['N']:,}", "O" if r["목표"] else "X",
                 str(r["월수"]), r["초"]))

asyncio.run(main())

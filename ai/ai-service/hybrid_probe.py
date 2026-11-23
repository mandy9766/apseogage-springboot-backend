# -*- coding: utf-8 -*-
"""V4 = 개수는 Backend(산수) + 어느 달은 우선순위 계단(LLM 판단)"""
import asyncio, sys, time
sys.stdout.reconfigure(encoding='utf-8', errors='replace')
from app.config import Settings
from app.llm.client import StructuredLlm
from app import reduction
from prompt_probe import fixture, keep_plan, product, TARGET, FLOOR
from cascade_probe import PRIORITIES, CASCADE_SCHEMA, server_n

SYSTEM = (
    "당신은 자동 배치 탐색공간을 줄이는 역할입니다. 각 카드에서 어느 실행 월을 "
    "남길지 고릅니다. 금액을 계산하거나 추정하지 않습니다.\n\n"
    "**남길 개수는 서버가 이미 정했습니다.** 카드마다 적힌 개수를 정확히 지키십시오. "
    "조합 수 계산도 서버가 끝냈습니다 — 곱셈을 하지 않아도 됩니다.\n\n"
    "당신이 할 일은 '몇 개'가 아니라 **'어느 달'** 입니다. 아래 우선순위를 1번부터 "
    "순서대로 적용해 남길 달을 고르십시오. 앞 기준으로 우열이 갈리면 거기서 정하고, "
    "갈리지 않으면 다음 기준을 봅니다.\n"
    + PRIORITIES
    + """

절대 규칙:
A. 원래 허용월 목록 밖의 월을 제안하지 마십시오. 부분집합만 남기십시오.
B. locked=true 인 카드는 절대 건드리지 마십시오 — 원래 허용월 그대로 돌려주십시오.
C. 모든 카드를 응답에 포함하고, 카드마다 적힌 '남길 개수'를 정확히 맞추십시오.
D. score 는 0~100 정규화 값입니다. 원 단위 금액이 아닙니다.
appliedPriorities 에는 실제로 판단에 쓴 우선순위 번호를 적으십시오.
estimatedN 은 서버가 다시 세므로 0 을 넣어도 됩니다."""
)

def user_message(cards, plan):
    lines = ["운영 유형: KEEP_RESERVE", f"목표 조합 수: {TARGET}", f"다양성 하한: {FLOOR}", "",
             "카드별 허용월과 점수:"]
    for c in cards:
        if c.get("locked"):
            lines.append(f"  - {c['cardId']} (locked — 원본 그대로)")
        else:
            lines.append(f"  - {c['cardId']} — 남길 개수: 정확히 {plan[c['cardId']]}개")
        lines.append("      " + ", ".join(f"{m['month']}:{m['score']}" for m in c["months"]))
    return "\n".join(lines)

async def one(client, temp, tag):
    cards = fixture(); plan, planned = keep_plan(cards, TARGET, FLOOR)
    t0=time.time()
    d = await client.complete(system=SYSTEM, user=user_message(cards, plan),
                              schema_name="hybrid", schema=CASCADE_SCHEMA,
                              temperature=temp, timeout=90.0)
    secs=round(time.time()-t0,1)
    prop=d.get("reducedCards") or []
    n=server_n(cards,prop)
    by={c["cardId"]:(c.get("months") or []) for c in prop}
    obey=all(len(by.get(c["cardId"],[]))==plan[c["cardId"]] for c in cards if not c.get("locked"))
    sc={c["cardId"]:{m["month"]:m["score"] for m in c["months"]} for c in cards}
    hit=tot=0
    for c in cards:
        if c.get("locked"): continue
        k=len(by.get(c["cardId"],[]))
        if not k: continue
        top={m for m,_ in sorted(sc[c["cardId"]].items(),key=lambda x:-x[1])[:k]}
        hit+=len(set(by[c["cardId"]])&top); tot+=k
    return {"tag":tag,"검증":"통과" if reduction.validate_round(cards,prop) else "실패",
            "서버N":n,"계획N":planned,"개수준수":obey,"목표도달":n<=TARGET,
            "적중":"%d/%d"%(hit,tot),"우선순위":d.get("appliedPriorities"),
            "잠금":len(by.get("locked_x",[]))==1,"소요":"%ss"%secs}

async def main():
    c=StructuredLlm(Settings()); cards=fixture()
    plan,planned=keep_plan(cards,TARGET,FLOOR)
    print("시작 N = %s → Backend 계획 N = %d (개수 %s)\n"
          %(f"{product(cards):,}",planned,sorted(plan.values(),reverse=True)))
    rows=await asyncio.gather(*[one(c,0.0,"안전형 #1"),one(c,0.0,"안전형 #2"),
                                one(c,0.7,"과감형 #1"),one(c,0.7,"과감형 #2")])
    print("%-10s %-5s %10s %8s %8s %8s %-12s %s"%("","검증","서버N","계획대로","목표도달","적중률","쓴 우선순위","소요"))
    for r in rows:
        print("%-10s %-5s %10s %8s %8s %8s %-12s %s"
              %(r["tag"],r["검증"],f"{r['서버N']:,}",r["개수준수"],r["목표도달"],
                r["적중"],str(r["우선순위"]),r["소요"]))
    print("\n잠금 카드 유지:",[r["잠금"] for r in rows])

asyncio.run(main())

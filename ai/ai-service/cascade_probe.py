# -*- coding: utf-8 -*-
"""V3 — 한 라운드 안에서 LLM 이 우선순위를 계단식으로 적용하게 한다.

우선순위 1 적용 → 곱해본다 → 목표 미달이면 2번 추가 → ... → 목표 도달하면 멈춤.
곱셈은 모델이 하되 **서버가 다시 센다** — 모델 산수는 방향 조종용이지 신뢰 대상이 아니다.

측정: 결과 N / 목표 도달 / 카드당 월 수 / 상위점수 적중률 / 모델이 쓴 우선순위 / 반복 일관성.
"""
import asyncio, json, sys, time
sys.stdout.reconfigure(encoding='utf-8', errors='replace')

from app.config import Settings
from app.llm.client import StructuredLlm
from app.llm import prompts
from app import reduction
from prompt_probe import fixture, product, TARGET, FLOOR

# ── 스키마: 남길 달 + 쓴 우선순위 + 모델이 센 N ──────────────────────
CASCADE_SCHEMA = {
    "type": "object", "additionalProperties": False,
    "required": ["reducedCards", "appliedPriorities", "estimatedN"],
    "properties": {
        "reducedCards": {
            "type": "array",
            "description": "카드마다 남길 허용월. 모든 카드를 포함해야 한다.",
            "items": {
                "type": "object", "additionalProperties": False,
                "required": ["cardId", "months"],
                "properties": {
                    "cardId": {"type": "string"},
                    "months": {"type": "array", "items": {"type": "string"}},
                },
            },
        },
        "appliedPriorities": {
            "type": "array",
            "description": "실제로 적용한 우선순위 번호를 적용한 순서대로. 목표에 닿아 멈춘 지점까지만.",
            "items": {"type": "integer"},
        },
        "estimatedN": {
            "type": "integer",
            "description": "남긴 달 개수를 전부 곱한 값. 서버가 다시 세므로 틀려도 된다.",
        },
    },
}

PRIORITIES = """
우선순위 (1번이 가장 중요):
1. 지출 집중 회피 — 큰 일회성 지출이 같은 달에 겹치지 않게 서로 다른 달로 흩으십시오.
2. 정책 정합 — KEEP_RESERVE 이므로 돈이 나가는 카드는 뒤쪽 달, 매출을 올리는 카드는
   앞쪽 달을 남기십시오. 앞에서 번 돈으로 뒤의 지출을 감당하는 순서입니다.
3. 기간 말 여유 — 여러 달에 걸쳐 효과가 이어지는 카드는 앞쪽 달을 남기십시오.
   기간 끝에 붙이면 효과가 잘려 계산에서 빠집니다.
4. 점수 — 위 세 기준으로 우열이 갈리지 않으면 score 가 낮은 달부터 제거하십시오."""

CASCADE_SYSTEM = (
    "당신은 자동 배치 탐색공간을 줄이는 역할입니다. 각 카드에서 어느 실행 월을 "
    "남길지 고릅니다. 금액을 계산하거나 추정하지 않습니다.\n\n"
    "조합 수 = 카드마다 남긴 달 개수를 **전부 곱한 값**입니다. 카드 12장이 각각 "
    "12달이면 12를 12번 곱한 값이라 매우 큽니다. 달을 하나 빼는 것으로는 거의 "
    "줄지 않습니다 — 목표에 닿으려면 카드당 1~3개만 남겨야 하는 경우가 많습니다.\n\n"
    "절차 — 아래 우선순위를 1번부터 순서대로 적용하십시오.\n"
    "  (1) 그 기준으로 뺄 달을 고른다\n"
    "  (2) 카드마다 남은 개수를 전부 곱해 조합 수를 구한다\n"
    "  (3) 목표 이하이고 하한 이상이면 거기서 멈춘다\n"
    "  (4) 아직 목표를 넘으면 다음 우선순위를 **추가로** 적용해 더 뺀다\n"
    "  (5) 4번까지 다 써도 목표를 넘으면, 목표에 닿을 때까지 score 낮은 달을 더 뺀다\n\n"
    "appliedPriorities 에는 실제로 적용한 번호만 순서대로 적으십시오.\n"
    + PRIORITIES
    + """

절대 규칙:
A. 각 카드가 원래 가진 허용월 목록 밖의 월을 제안하지 마십시오. 부분집합만 남기십시오.
B. locked=true 인 카드는 절대 건드리지 마십시오 — 원래 허용월을 그대로 돌려주십시오.
C. 응답에 모든 카드를 포함하십시오. 어떤 카드도 months 를 0개로 만들지 마십시오.
D. 하한(floorN) 밑으로는 내려가지 마십시오.
E. score 는 0~100 정규화 값입니다. 원 단위 금액이 아니며 금액을 추정하지 마십시오."""
)


def user_message(cards):
    lines = [
        "운영 유형: KEEP_RESERVE",
        f"현재 조합 수(N): {product(cards):,}",
        f"목표 조합 수: {TARGET}",
        f"다양성 하한: {FLOOR}",
        "",
        "카드별 허용월과 점수:",
    ]
    for c in cards:
        tag = " (locked — 건드리지 마십시오)" if c.get("locked") else ""
        lines.append(f"  - {c['cardId']}{tag}")
        lines.append("      " + ", ".join(f"{m['month']}:{m['score']}" for m in c["months"]))
    return "\n".join(lines)


def server_n(cards, proposal):
    by = {c["cardId"]: c for c in proposal}
    n = 1
    for c in cards:
        if c.get("locked"):
            continue
        n *= len(by.get(c["cardId"], {}).get("months") or [])
    return n


async def one(client, temp, tag):
    cards = fixture()
    t0 = time.time()
    try:
        d = await client.complete(system=CASCADE_SYSTEM, user=user_message(cards),
                                  schema_name="cascade", schema=CASCADE_SCHEMA,
                                  temperature=temp, timeout=90.0)
    except Exception as e:
        return {"tag": tag, "오류": type(e).__name__}
    secs = round(time.time() - t0, 1)
    prop = d.get("reducedCards") or []
    valid = reduction.validate_round(cards, prop)
    n = server_n(cards, prop)
    by = {c["cardId"]: (c.get("months") or []) for c in prop}
    counts = sorted(len(by.get(c["cardId"], [])) for c in cards if not c.get("locked"))
    scores = {c["cardId"]: {m["month"]: m["score"] for m in c["months"]} for c in cards}
    hit = tot = 0
    for c in cards:
        if c.get("locked"):
            continue
        k = len(by.get(c["cardId"], []))
        if not k:
            continue
        top = {m for m, _ in sorted(scores[c["cardId"]].items(), key=lambda x: -x[1])[:k]}
        hit += len(set(by[c["cardId"]]) & top)
        tot += k
    return {"tag": tag, "temp": temp, "검증": "통과" if valid else "실패",
            "서버가 센 N": n, "모델이 센 N": d.get("estimatedN"),
            "목표 도달": n <= TARGET, "하한 위반": n < FLOOR,
            "카드당 월수": counts, "쓴 우선순위": d.get("appliedPriorities"),
            "상위점수 적중": "%d/%d" % (hit, tot),
            "잠금 유지": len(by.get("locked_x", [])) == 1, "소요": "%ss" % secs}


async def main():
    client = StructuredLlm(Settings())
    cards = fixture()
    print("입력: 비잠금 12장 × 12개월 + 잠금 1장")
    print("시작 N = %s   목표 = %d   하한 = %d\n" % (f"{product(cards):,}", TARGET, FLOOR))
    jobs = [one(client, 0.0, "안전형 #1"), one(client, 0.0, "안전형 #2"),
            one(client, 0.7, "과감형 #1"), one(client, 0.7, "과감형 #2")]
    rows = await asyncio.gather(*jobs)
    for r in rows:
        if "오류" in r:
            print("%-10s 오류: %s" % (r["tag"], r["오류"]))
            continue
        print("%-10s %s  서버N=%-12s 모델N=%-12s %s  하한위반=%s"
              % (r["tag"], r["검증"], f"{r['서버가 센 N']:,}", f"{r['모델이 센 N']:,}",
                 "목표달성" if r["목표 도달"] else "미달", r["하한 위반"]))
        print("%-10s   카드당 월수 %s" % ("", r["카드당 월수"]))
        print("%-10s   쓴 우선순위 %s | 상위점수 적중 %s | 잠금유지 %s | %s\n"
              % ("", r["쓴 우선순위"], r["상위점수 적중"], r["잠금 유지"], r["소요"]))


asyncio.run(main())

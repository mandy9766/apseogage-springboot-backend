# -*- coding: utf-8 -*-
"""배치1 — 자동 배치 탐색이 세 가지 결말로 제대로 갈리는지 실제 스택에 대고 확인한다.

| 시나리오 | 상황 | 기대 결말 |
|---|---|---|
| A | 카드 2장 × 허용월 3개 (N=9) | `OPTIMAL` — 전수 탐색 완주, 축소 없음 |
| B | 카드 20장 × 허용월 12개 (12^20) | 접수 거절 없음 → 축소 발동 → `BEST_IN_REDUCED`/`BEST_SO_FAR`, 두 번 돌려 같은 답 |
| C | 개시 잔액 500만 + 큰 지출 카드 | `INFEASIBLE` — 그런데 Job 은 `FAILED` 가 아니라 `SUCCEEDED` |

**진짜로 도는 것**: Gateway 를 뺀 Simulation 공개 경로(`/internal/operating-profiles`)
→ Outbox → Kafka `SIMULATION_JOB_REQUESTED` → Worker 선점 → Engine → DB 저장 → 결과 조회.
Financial 만 목(`fin_mock.py`)이다 — 12개월 기준선을 실제로 만들려면 POS·계좌 수집부터
태워야 해서 배치1 범위를 벗어난다.

사전 준비는 README.md 를 따른다. 실행:

    python infra/e2e/batch1/run_batch1.py            # A·B·C 전부
    python infra/e2e/batch1/run_batch1.py --only A   # 하나만
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import threading
import time
import uuid

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import common as c  # noqa: E402
from common import check, kafka_messages, month, optimization_of, placements_of, psql, seed_card  # noqa: E402

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import fin_mock  # noqa: E402

LABEL = "e2e batch1"


def seed_scenario(scenario_id: str, twin_version: int) -> int:
    return c.seed_scenario(scenario_id, twin_version, LABEL)


def submit(scenario_id: str, twin_version: int, auto_place: bool = True):
    return c.submit(scenario_id, twin_version, auto_place=auto_place)


def wait_for_job(job_id: str, timeout_seconds: int = 240) -> str:
    return c.wait_for_job(job_id, timeout_seconds)


def compare_perspectives(scenario: str, job_id: str):
    """두 관점이 실제로 다른 답을 내는지. 지표가 같으면 엔진이 하나로 합친다(FR-OPT-008)."""
    keep = json.loads(placements_of(job_id, "KEEP_RESERVE") or "{}")
    revenue = json.loads(placements_of(job_id, "MAX_REVENUE") or "{}")
    differing = sorted(card for card in keep if keep.get(card) != revenue.get(card))
    check(scenario, "안정형과 최고매출형이 서로 다른 배치를 고른다",
          bool(keep) and bool(revenue) and bool(differing),
          f"{len(differing)}/{len(keep)}장 다름"
          + (f" (예: {differing[0]} {keep[differing[0]]} vs {revenue[differing[0]]})" if differing else ""))

    reasons = psql(f"""
        SELECT string_agg(k.selection_reason, ' || ' ORDER BY k.perspective)
          FROM simulation.optimization_candidate k
          JOIN simulation.optimization_run r ON r.optimization_run_id = k.optimization_run_id
          JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id
         WHERE j.public_id = '{job_id}' AND k.selected""")
    print(f"       근거: {reasons}")


def distinct_revenue_totals(job_id: str) -> list[str]:
    """최고매출형 후보들의 계획 매출이 실제로 갈리는지 — 근거 문장에서 금액을 뽑는다."""
    rows = psql(f"""
        SELECT DISTINCT k.selection_reason
          FROM simulation.optimization_candidate k
          JOIN simulation.optimization_run r ON r.optimization_run_id = k.optimization_run_id
          JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id
         WHERE j.public_id = '{job_id}' AND k.perspective = 'MAX_REVENUE'
           AND k.selection_reason LIKE '%계획 매출%'""")
    amounts = set()
    for line in rows.splitlines():
        for token in line.replace("(", " ").replace(")", " ").split():
            if token.endswith("원") and token[:-1].isdigit():
                amounts.add(token)
    return sorted(amounts)


# ── 시나리오 ────────────────────────────────────────────────────────────────

def scenario_a():
    print("\n=== A. 카드 2장 × 허용월 3개 → 전수 탐색 완주 ===")
    scenario_id = "scn_e2e_a_" + uuid.uuid4().hex[:8]
    version_pk = seed_scenario(scenario_id, 101)
    # 에어컨: 성수기(5월)와 적자달(1월)이 섞인 허용월. 설치 뒤 3개월간 전기료가 2% 는다.
    seed_card(version_pk, "card_aircon", "에어컨 교체", 5_000_000, [1, 4, 8], cost_rate=0.02)
    # 광고: 매출 나비효과 창이 성수기/비수기 어디에 걸리느냐로 최고매출형이 갈린다.
    seed_card(version_pk, "card_ad", "광고 집행", 2_000_000, [2, 5, 7], sales_rate=0.05, cost_rate=0.01)

    before = kafka_messages()
    status, body = submit(scenario_id, 101)
    check("A", "autoPlace=true 는 202 접수", status == 202, f"status={status}")
    if status != 202:
        return
    job_id = body["jobId"]
    check("A", "jobId·QUEUED 응답", body["status"] == "QUEUED" and body["type"] == "OPTIMIZATION")

    final = wait_for_job(job_id)
    check("A", "Job 이 SUCCEEDED 로 끝난다", final == "SUCCEEDED", f"status={final}")

    run = optimization_of(job_id)
    check("A", "탐색 감사 행이 저장된다", bool(run))
    if not run:
        return
    check("A", "전수 탐색이라 resultState=OPTIMAL", run["resultState"] == "OPTIMAL", run["resultState"])
    check("A", "축소를 타지 않는다 (reductionRounds=0)", run["reductionRounds"] == 0,
          f"rounds={run['reductionRounds']}")
    check("A", "조합 9개를 전부 생성한다", run["generated"] == 9, f"generated={run['generated']}")

    perspectives = psql(f"""
        SELECT string_agg(DISTINCT k.perspective, ',' ORDER BY k.perspective)
          FROM simulation.optimization_candidate k
          JOIN simulation.optimization_run r ON r.optimization_run_id = k.optimization_run_id
          JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id
         WHERE j.public_id = '{job_id}' AND k.selected""")
    check("A", "안정형·최고매출형 두 관점이 함께 나온다",
          perspectives == "KEEP_RESERVE,MAX_REVENUE", perspectives)
    compare_perspectives("A", job_id)
    totals = distinct_revenue_totals(job_id)
    check("A", "계획 매출이 배치마다 갈린다 (평평한 매출이면 전부 같다)", len(totals) > 1,
          " / ".join(totals))

    goal = psql(f"""
        SELECT goal_evaluation::text FROM simulation.optimization_run r
          JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id
         WHERE j.public_id = '{job_id}'""")
    parsed = json.loads(goal) if goal else {}
    monthly = parsed.get("monthly") or []
    check("A", "goalEvaluation 이 12개월", len(monthly) == 12, f"months={len(monthly)}")
    check("A", "V7 필드(baselineNetCashflow·netCashflow)가 저장된다",
          bool(monthly) and "baselineNetCashflow" in monthly[0] and "netCashflow" in monthly[0],
          ", ".join(sorted(monthly[0].keys())) if monthly else "")
    if len(monthly) == 12:
        # 2027-01 은 기준 순현금이 -70만인 적자달 — 목표에 비율을 곱하지 않아야 한다.
        january = next((m for m in monthly if m.get("month") == "2027-01"), None)
        check("A", "적자달 목표는 비율을 곱하지 않은 원값",
              january is not None and january.get("targetBalance") == january.get("baselineNetCashflow"),
              f"target={january and january.get('targetBalance')}, "
              f"base={january and january.get('baselineNetCashflow')}")

    check("A", "Kafka 로 접수 이벤트가 실제로 나갔다", kafka_messages() > before,
          f"{before} → {kafka_messages()}")


def scenario_b():
    print("\n=== B. 카드 20장 × 허용월 12개 → 축소 발동 + 결정론 ===")
    scenario_id = "scn_e2e_b_" + uuid.uuid4().hex[:8]
    version_pk = seed_scenario(scenario_id, 101)
    for i in range(20):
        # 허용월 12개 전부. 12^20 은 long 으로 셀 수 없는 크기다.
        # 카드마다 지출·매출·비용 세 효과를 다 준다 — 지출만 있으면 최고매출형이 가를
        # 것이 없어 두 관점이 사실상 같은 답을 낸다(첫 실행에서 실제로 그랬다).
        # 비율을 카드마다 흔들어 성수기/비수기 선택이 순위에 실제로 반영되게 한다.
        seed_card(version_pk, f"card_{i:02d}", f"부하 카드 {i}", 1_500_000 + i * 100_000,
                  list(range(12)),
                  sales_rate=round(0.03 + (i % 5) * 0.01, 2),
                  cost_rate=round(0.01 + (i % 3) * 0.005, 3))

    status, body = submit(scenario_id, 101)
    check("B", "12^20 도 거절 없이 202 로 접수된다 (상한 거절 폐지)", status == 202, f"status={status}")
    if status != 202:
        return
    first_job = body["jobId"]
    final = wait_for_job(first_job)
    check("B", "Job 이 SUCCEEDED 로 끝난다", final == "SUCCEEDED", f"status={final}")

    run = optimization_of(first_job)
    if not run:
        check("B", "탐색 감사 행이 저장된다", False)
        return
    check("B", "축소를 실제로 탄다 (reductionRounds>0)", run["reductionRounds"] > 0,
          f"뺀 슬롯 {run['reductionRounds']}개")
    check("B", "최적이라 부르지 않는다 (BEST_IN_REDUCED/BEST_SO_FAR)",
          run["resultState"] in ("BEST_IN_REDUCED", "BEST_SO_FAR"), run["resultState"])
    check("B", "축소 후 조합이 n-max(100만) 이하로 내려온다", run["generated"] <= 1_000_000,
          f"generated={run['generated']:,}")
    compare_perspectives("B", first_job)
    totals = distinct_revenue_totals(first_job)
    check("B", "계획 매출이 배치마다 갈린다", len(totals) > 1, " / ".join(totals[:4]))

    first_placements = placements_of(first_job)
    status2, body2 = submit(scenario_id, 101)
    if status2 == 202:
        wait_for_job(body2["jobId"])
        check("B", "같은 입력 두 번 → 배치가 완전히 동일 (NFR-002 결정론)",
              placements_of(body2["jobId"]) == first_placements and bool(first_placements))
    else:
        check("B", "재실행 접수", False, f"status={status2}")


def scenario_c():
    print("\n=== C. 통장 500만 + 큰 지출 → 유효 후보 0건 ===")
    scenario_id = "scn_e2e_c_" + uuid.uuid4().hex[:8]
    version_pk = seed_scenario(scenario_id, 102)  # 개시 잔액 500만
    seed_card(version_pk, "card_big1", "설비 교체", 15_000_000, [0, 1, 2])
    seed_card(version_pk, "card_big2", "인테리어", 20_000_000, [0, 1, 2])

    status, body = submit(scenario_id, 102)
    check("C", "접수는 정상 202", status == 202, f"status={status}")
    if status != 202:
        return
    job_id = body["jobId"]
    final = wait_for_job(job_id)
    check("C", "후보가 0건이어도 Job 은 FAILED 가 아니라 SUCCEEDED", final == "SUCCEEDED",
          f"status={final}")

    run = optimization_of(job_id)
    check("C", "resultState=INFEASIBLE", bool(run) and run["resultState"] == "INFEASIBLE",
          run.get("resultState", "(행 없음)"))
    check("C", "Cash Gap 으로 걸러진 후보가 실제로 있다", bool(run) and run["rejected"] > 0,
          f"rejected={run.get('rejected')}")


# ── 진입점 ──────────────────────────────────────────────────────────────────

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--only", choices=["A", "B", "C"], help="시나리오 하나만 실행")
    parser.add_argument("--mock-port", type=int, default=9099)
    parser.add_argument("--keep-data", action="store_true", help="이전 실행 데이터를 지우지 않는다")
    args = parser.parse_args()

    threading.Thread(target=fin_mock.serve, args=(args.mock_port,), daemon=True).start()
    time.sleep(1)

    if not args.keep_data:
        c.clean_previous(LABEL)

    chosen = {"A": [scenario_a], "B": [scenario_b], "C": [scenario_c]}.get(
        args.only, [scenario_a, scenario_b, scenario_c])
    for run in chosen:
        try:
            run()
        except Exception as failure:  # noqa: BLE001 — 한 시나리오 실패가 나머지를 막지 않는다
            check(run.__name__, "시나리오 실행 중 예외", False, repr(failure))

    return c.report()


if __name__ == "__main__":
    sys.exit(main())

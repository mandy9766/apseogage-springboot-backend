# -*- coding: utf-8 -*-
"""배치 스크립트들이 같이 쓰는 것 — 시딩·호출·검증 헬퍼.

배치1(탐색 결말 3종)과 배치2(V6/V7 대비)가 같은 가게·같은 접수 경로를 쓴다.
실제로 도는 구간은 **CARD-06 접수 → Outbox → Kafka → Worker → Engine → DB** 전부이고,
Financial(FIN-I01)만 `batch1/fin_mock.py` 로 대신한다.
"""
from __future__ import annotations

import json
import os
import subprocess
import sys
import urllib.error
import urllib.request
import uuid

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "batch1"))
import fin_mock  # noqa: E402

SIMULATION_URL = "http://localhost:8082"
PG_CONTAINER = "apseogage-postgres"
KAFKA_CONTAINER = "apseogage-kafka"
PG_USER, PG_DB = "apseogage", "apseogage"

BUSINESS_ID, STORE_ID, USER_ID = 77, 42, 7

V7_POLICY = {"profileType": "KEEP_RESERVE", "reserveRatio": 0.30,
             "basis": "BASELINE_NET_CASHFLOW", "targetMetric": "MONTH_NET_CASHFLOW",
             "policyVersion": "V7_20260921"}
V6_POLICY = {"profileType": "KEEP_RESERVE", "reserveRatio": 0.30,
             "basis": "BASELINE_REVENUE", "targetMetric": "MONTH_END_CASH_BALANCE",
             "policyVersion": "V6_20260908"}

PASS, FAIL = "PASS", "FAIL"
results: list[tuple[str, str, str]] = []


def check(scenario: str, name: str, ok: bool, detail: str = ""):
    results.append((scenario, PASS if ok else FAIL, f"{name}{(' — ' + detail) if detail else ''}"))
    print(f"  [{PASS if ok else FAIL}] {name}{(' — ' + detail) if detail else ''}")


def report() -> int:
    print("\n" + "=" * 70)
    failed = [r for r in results if r[1] == FAIL]
    for scenario, verdict, name in results:
        print(f"{verdict:4} | {scenario:3} | {name}")
    print("=" * 70)
    print(f"{len(results) - len(failed)}/{len(results)} 통과")
    return 1 if failed else 0


# ── DB ──────────────────────────────────────────────────────────────────────

def psql(sql: str) -> str:
    # -q 가 없으면 INSERT/DELETE 의 명령 태그("INSERT 0 1")까지 stdout 에 섞여
    # RETURNING 값을 그대로 쓸 수 없다.
    out = subprocess.run(
        ["docker", "exec", "-i", PG_CONTAINER, "psql", "-U", PG_USER, "-d", PG_DB,
         "-v", "ON_ERROR_STOP=1", "-q", "-At", "-c", sql],
        capture_output=True, text=True, encoding="utf-8")
    if out.returncode != 0:
        raise RuntimeError(f"psql 실패:\n{out.stderr.strip()}")
    return out.stdout.strip()


def month(index: int) -> str:
    return fin_mock.month_label(index) + "-01"


# ── 시딩 ────────────────────────────────────────────────────────────────────
# 시나리오·카드 생성 API 는 Financial 의 twin-view 계약 4개를 더 요구한다. 배치의
# 관심사는 탐색·목표 계산이므로 그쪽은 SQL 로 심고 CARD-06 부터 진짜 경로를 탄다.

def seed_scenario(scenario_id: str, twin_version: int, label: str) -> int:
    scenario_pk = psql(f"""
        INSERT INTO simulation.scenario
          (business_id, store_id, created_by_user_id, name, status, created_at, updated_at, public_id)
        VALUES ({BUSINESS_ID}, {STORE_ID}, {USER_ID}, '{label}', 'DRAFT', now(), now(), '{scenario_id}')
        RETURNING scenario_id""")
    version_pk = psql(f"""
        INSERT INTO simulation.scenario_version
          (scenario_id, base_twin_version_id, version_no, created_at, created_by_user_id)
        VALUES ({scenario_pk}, {twin_version}, 1, now(), {USER_ID})
        RETURNING scenario_version_id""")
    psql(f"UPDATE simulation.scenario SET current_version_id = {version_pk} "
         f"WHERE scenario_id = {scenario_pk}")
    return int(version_pk)


def seed_card(version_pk: int, card_id: str, title: str, amount: int,
              allowed_idx: list[int], sales_rate: float | None = None,
              cost_rate: float | None = None):
    """AUTO_PLACED 카드 하나. 기본 배치는 허용월 중 첫 달이다.

    지출만 있는 카드는 최고매출형이 가를 것이 없어 두 관점이 거의 같은 답을 낸다.
    그래서 나비효과를 함께 얹는다:

    - `sales_rate`: 배치 2개월 뒤부터 3개월간 기준 매출이 그 비율만큼 는다.
      창이 성수기(5·8월)에 걸리느냐 비수기(1·2월)에 걸리느냐로 계획 매출이 갈린다.
    - `cost_rate`: 배치한 달부터 3개월간 기준 운영비가 그 비율만큼 는다.
    """
    card_pk = psql(f"""
        INSERT INTO simulation.scenario_card
          (scenario_version_id, public_id, kind, action_type, title, status, source,
           locked, enabled, user_confirmed, created_at, updated_at, schedule_mode,
           creation_method, ai_summary_status, run_duration_months)
        VALUES ({version_pk}, '{card_id}', 'DECISION', 'EQUIPMENT', '{title}', 'READY',
                'USER_INPUT', false, true, true, now(), now(), 'AUTO_PLACED',
                'DIRECT', 'NONE', 1)
        RETURNING scenario_card_id""")
    # 금액형 효과는 결제 조건이 필수다 — 없으면 접수에서 INCOMPLETE_CARD_EXISTS 로 막힌다.
    payment_terms = '{"mode":"LUMP_SUM","installmentMonths":1,"upfrontRate":0}'
    psql(f"""
        INSERT INTO simulation.scenario_card_effect
          (scenario_card_id, public_id, name, direction, effect_type, input_mode, value_type,
           unit, amount, payment_terms, recurrence, start_offset_month, duration_months, display_order,
           created_at, effect_source, user_confirmed, period_anchor, effect_role, enabled,
           value_direction, value_operation, scope_type, change_cause)
        VALUES ({card_pk}, '{card_id}_cost', '일회성 지출', 'OUT', 'ONE_TIME', 'DIRECT', 'AMOUNT',
                'AMOUNT', {amount}, CAST('{payment_terms}' AS jsonb), 'NONE', 0, 1, 0, now(),
                'USER', true, 'EACH_EXECUTION', 'DIRECT', true, 'INCREASE', 'DELTA', 'STORE',
                'COST_CHANGE')""")
    if sales_rate is not None:
        psql(f"""
            INSERT INTO simulation.scenario_card_effect
              (scenario_card_id, public_id, name, direction, effect_type, input_mode, value_type,
               unit, rate, rate_basis, recurrence, start_offset_month, duration_months, display_order,
               created_at, effect_source, user_confirmed, period_anchor, effect_role, enabled,
               value_direction, value_operation, scope_type, change_cause)
            VALUES ({card_pk}, '{card_id}_sales', '매출 나비효과', 'IN', 'SALES_RATE', 'DIRECT', 'RATE',
                    'RATE', {sales_rate}, 'BASELINE_REVENUE', 'NONE', 2, 3, 1, now(), 'USER', true,
                    'FIRST_EXECUTION', 'BUTTERFLY', true, 'INCREASE', 'DELTA', 'STORE', 'SALES_VOLUME')""")
    if cost_rate is not None:
        psql(f"""
            INSERT INTO simulation.scenario_card_effect
              (scenario_card_id, public_id, name, direction, effect_type, input_mode, value_type,
               unit, rate, rate_basis, recurrence, start_offset_month, duration_months, display_order,
               created_at, effect_source, user_confirmed, period_anchor, effect_role, enabled,
               value_direction, value_operation, scope_type, change_cause)
            VALUES ({card_pk}, '{card_id}_cost_rate', '지출 나비효과', 'OUT', 'COST_RATE', 'DIRECT', 'RATE',
                    'RATE', {cost_rate}, 'BASELINE_OPERATING_EXPENSE', 'NONE', 0, 3, 2, now(), 'USER', true,
                    'FIRST_EXECUTION', 'BUTTERFLY', true, 'INCREASE', 'DELTA', 'STORE', 'USER_ESTIMATE')""")
    psql(f"""
        INSERT INTO simulation.scenario_card_execution_month
          (scenario_card_id, execution_month, selection_source, created_at, is_confirmed, display_order)
        VALUES ({card_pk}, DATE '{month(allowed_idx[0])}', 'AUTO_PLACED', now(), true, 0)""")
    values = ", ".join(f"({card_pk}, DATE '{month(i)}', now())" for i in allowed_idx)
    psql(f"INSERT INTO simulation.scenario_card_allowed_month"
         f"(scenario_card_id, allowed_month, created_at) VALUES {values}")


def clean_previous(label: str):
    """이전 실행 잔재 제거.

    ON DELETE CASCADE 가 없으므로 FK 역순으로 지운다. 범위는 이 배치가 만든
    사업장(77) · 이름({label}) 뿐이다 — 다른 데이터는 건드리지 않는다.
    """
    scope = f"""
        (SELECT v.scenario_version_id FROM simulation.scenario_version v
           JOIN simulation.scenario s ON s.scenario_id = v.scenario_id
          WHERE s.business_id = {BUSINESS_ID} AND s.name = '{label}')"""
    psql(f"""
        DELETE FROM simulation.optimization_candidate
         WHERE optimization_run_id IN (SELECT optimization_run_id FROM simulation.optimization_run
                                        WHERE scenario_version_id IN {scope});
        DELETE FROM simulation.optimization_run WHERE scenario_version_id IN {scope};
        DELETE FROM simulation.simulation_result
         WHERE simulation_run_id IN (SELECT simulation_run_id FROM simulation.simulation_run
                                      WHERE scenario_version_id IN {scope});
        DELETE FROM simulation.simulation_timeline
         WHERE simulation_run_id IN (SELECT simulation_run_id FROM simulation.simulation_run
                                      WHERE scenario_version_id IN {scope});
        DELETE FROM simulation.scenario_evaluation WHERE scenario_version_id IN {scope};
        DELETE FROM simulation.simulation_run WHERE scenario_version_id IN {scope};
        DELETE FROM simulation.simulation_job WHERE scenario_version_id IN {scope};
        DELETE FROM simulation.scenario_card_effect
         WHERE scenario_card_id IN (SELECT scenario_card_id FROM simulation.scenario_card
                                     WHERE scenario_version_id IN {scope});
        DELETE FROM simulation.scenario_card_execution_month
         WHERE scenario_card_id IN (SELECT scenario_card_id FROM simulation.scenario_card
                                     WHERE scenario_version_id IN {scope});
        DELETE FROM simulation.scenario_card_allowed_month
         WHERE scenario_card_id IN (SELECT scenario_card_id FROM simulation.scenario_card
                                     WHERE scenario_version_id IN {scope});
        DELETE FROM simulation.scenario_card WHERE scenario_version_id IN {scope};
        UPDATE simulation.scenario SET current_version_id = NULL
         WHERE business_id = {BUSINESS_ID} AND name = '{label}';
        DELETE FROM simulation.scenario_version WHERE scenario_version_id IN {scope};
        DELETE FROM simulation.scenario WHERE business_id = {BUSINESS_ID} AND name = '{label}';""")


# ── HTTP ────────────────────────────────────────────────────────────────────

def call(method: str, path: str, body: dict | None = None, headers: dict | None = None):
    request = urllib.request.Request(
        SIMULATION_URL + path, method=method,
        data=json.dumps(body).encode() if body is not None else None)
    request.add_header("Content-Type", "application/json")
    request.add_header("X-User-Id", str(USER_ID))
    request.add_header("X-Business-Id", str(BUSINESS_ID))
    request.add_header("X-Store-Id", str(STORE_ID))
    request.add_header("X-Internal-Caller", "e2e")
    for key, value in (headers or {}).items():
        request.add_header(key, value)
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            raw = response.read().decode()
            return response.status, (json.loads(raw) if raw else None)
    except urllib.error.HTTPError as error:
        raw = error.read().decode()
        return error.code, (json.loads(raw) if raw else None)


def submit(scenario_id: str, twin_version: int, policy: dict = None, auto_place: bool = True):
    return call("POST", "/internal/operating-profiles", {
        "businessId": BUSINESS_ID, "storeId": STORE_ID, "scenarioId": scenario_id,
        "operatingPolicy": policy or V7_POLICY, "autoPlace": auto_place,
        "expectedScenarioVersion": 1, "expectedTwinVersion": twin_version,
    }, {"Idempotency-Key": str(uuid.uuid4())})


def wait_for_job(job_id: str, timeout_seconds: int = 240) -> str:
    """Worker 가 Kafka 신호를 받아 끝낼 때까지 기다린다."""
    import time
    deadline = time.time() + timeout_seconds
    last = ""
    while time.time() < deadline:
        last = psql(f"SELECT status FROM simulation.simulation_job WHERE public_id = '{job_id}'")
        if last in ("SUCCEEDED", "FAILED", "CANCELLED"):
            return last
        time.sleep(2)
    return f"TIMEOUT(last={last})"


def optimization_of(job_id: str) -> dict:
    row = psql(f"""
        SELECT r.result_state, r.reduction_rounds, r.generated_candidates,
               r.evaluated_candidates, r.rejected_by_constraint, r.public_id
          FROM simulation.optimization_run r
          JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id
         WHERE j.public_id = '{job_id}'""")
    if not row:
        return {}
    state, rounds, generated, evaluated, rejected, public_id = row.split("|")
    return {"resultState": state, "reductionRounds": int(rounds),
            "generated": int(generated), "evaluated": int(evaluated),
            "rejected": int(rejected), "optimizationId": public_id}


def goal_of(job_id: str) -> dict:
    """1등 후보의 월별 목표 평가(12칸). V7/V6 판정의 정본이다."""
    raw = psql(f"""
        SELECT r.goal_evaluation::text
          FROM simulation.optimization_run r
          JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id
         WHERE j.public_id = '{job_id}'""")
    return json.loads(raw) if raw else {}


def placements_of(job_id: str, perspective: str = "KEEP_RESERVE") -> str:
    """추천안의 (카드→월) 배정. `modified_conditions` JSONB 에 들어 있다."""
    raw = psql(f"""
        SELECT k.modified_conditions::text
          FROM simulation.optimization_candidate k
          JOIN simulation.optimization_run r ON r.optimization_run_id = k.optimization_run_id
          JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id
         WHERE j.public_id = '{job_id}' AND k.selected AND k.perspective = '{perspective}'""")
    if not raw:
        return ""
    # 키 순서가 달라도 같은 배치면 같다고 봐야 한다 — 정렬해 비교한다.
    return json.dumps(json.loads(raw), sort_keys=True, ensure_ascii=False)


def selection_reason(job_id: str, perspective: str = "KEEP_RESERVE") -> str:
    return psql(f"""
        SELECT k.selection_reason
          FROM simulation.optimization_candidate k
          JOIN simulation.optimization_run r ON r.optimization_run_id = k.optimization_run_id
          JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id
         WHERE j.public_id = '{job_id}' AND k.selected AND k.perspective = '{perspective}'""")


def kafka_messages() -> int:
    out = subprocess.run(
        ["docker", "exec", KAFKA_CONTAINER, "/opt/kafka/bin/kafka-console-consumer.sh",
         "--bootstrap-server", "localhost:9092", "--topic", "SIMULATION_JOB_REQUESTED",
         "--from-beginning", "--timeout-ms", "5000"],
        capture_output=True, text=True, encoding="utf-8")
    return len([line for line in out.stdout.splitlines() if line.strip()])

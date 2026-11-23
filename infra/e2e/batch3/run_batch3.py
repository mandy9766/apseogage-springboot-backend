# -*- coding: utf-8 -*-
"""배치3 — 실사용 중 벌어지는 사고 상황에서 접수·Job·Kafka 계약이 버티는지.

배치1·2 가 "계산이 맞는가"를 봤다면 여기는 **"사용자가 버튼을 연타하고, 취소하고,
그 와중에 Kafka 가 죽어도 요청이 사라지지 않는가"** 를 본다.

| 시나리오 | 상황 | 기대 |
|---|---|---|
| E1 | 같은 Idempotency-Key 로 두 번 | 자원 1개, 같은 jobId, `200 reused` |
| E2 | 같은 키 + 다른 본문 | `409 IDEMPOTENCY_KEY_REUSED`, 새 실행 없음 |
| E3 | 다른 사업장 같은 키 | 독립 Job 2개 (키는 사업장 안에서만 유일하다) |
| E4 | 이미 RUNNING Job 이 있을 때 접수 | `409` 가 아니라 `202 QUEUED` — 거절이 아니라 대기 |
| E5 | QUEUED Job 취소 | `CANCELLED`, 탐색이 시작되지 않는다 |
| E6 | Kafka 를 내린 채 접수 | Job·Outbox 는 DB 에 남고, Kafka 가 돌아오면 그때 실행된다 |

E6 은 Outbox 패턴의 핵심이다 — 접수 성공을 Kafka 가 아니라 **DB commit** 으로 판정하므로
브로커가 죽어 있어도 요청이 증발하면 안 된다(event-contract §3).

사전 준비는 batch1/README.md 와 같다. 실행:

    python infra/e2e/batch3/run_batch3.py
    python infra/e2e/batch3/run_batch3.py --skip-kafka-outage   # E6 만 건너뛴다
"""
from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
import threading
import time
import uuid

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import common as c  # noqa: E402
from common import check  # noqa: E402

sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "batch1"))
import fin_mock  # noqa: E402

LABEL = "e2e batch3"
TWIN = 101  # 개시 잔액 2,000만
OTHER_BUSINESS = 78  # E3 전용 — 사업장 경계를 넘는지 본다


def seed(scenario_id: str, business_id: int = c.BUSINESS_ID) -> int:
    """카드 2장 × 허용월 3개. 탐색이 금방 끝나야 취소·경합을 관찰하기 편하다."""
    scenario_pk = c.psql(f"""
        INSERT INTO simulation.scenario
          (business_id, store_id, created_by_user_id, name, status, created_at, updated_at, public_id)
        VALUES ({business_id}, {c.STORE_ID}, {c.USER_ID}, '{LABEL}', 'DRAFT', now(), now(), '{scenario_id}')
        RETURNING scenario_id""")
    version_pk = int(c.psql(f"""
        INSERT INTO simulation.scenario_version
          (scenario_id, base_twin_version_id, version_no, created_at, created_by_user_id)
        VALUES ({scenario_pk}, {TWIN}, 1, now(), {c.USER_ID})
        RETURNING scenario_version_id"""))
    c.psql(f"UPDATE simulation.scenario SET current_version_id = {version_pk} "
           f"WHERE scenario_id = {scenario_pk}")
    c.seed_card(version_pk, "card_aircon", "에어컨 교체", 5_000_000, [1, 4, 8], cost_rate=0.02)
    c.seed_card(version_pk, "card_ad", "광고 집행", 2_000_000, [2, 5, 7], sales_rate=0.05)
    return version_pk


def submit_raw(scenario_id: str, key: str, policy: dict = None, twin: int = TWIN,
               business_id: int = c.BUSINESS_ID):
    """Idempotency-Key 를 직접 지정해 접수한다 — 연타·재사용을 재현하려면 키를 고정해야 한다."""
    return c.call("POST", "/internal/operating-profiles", {
        "businessId": business_id, "storeId": c.STORE_ID, "scenarioId": scenario_id,
        "operatingPolicy": policy or c.V7_POLICY, "autoPlace": True,
        "expectedScenarioVersion": 1, "expectedTwinVersion": twin,
    }, {"Idempotency-Key": key, "X-Business-Id": str(business_id)})


def job_count(business_id: int = c.BUSINESS_ID) -> int:
    return int(c.psql(f"SELECT count(*) FROM simulation.simulation_job "
                      f"WHERE business_id = {business_id} AND job_type = 'OPTIMIZATION'"))


# ── E1·E2 — 연타와 키 재사용 ────────────────────────────────────────────────

def scenario_e1_e2():
    print("\n=== E1·E2. 버튼 연타와 같은 키 재사용 ===")
    scenario_id = "scn_e2e_e1_" + uuid.uuid4().hex[:8]
    seed(scenario_id)
    key = "e2e-key-" + uuid.uuid4().hex[:8]

    before = job_count()
    first_status, first = submit_raw(scenario_id, key)
    check("E1", "첫 접수는 202", first_status == 202, f"status={first_status}")
    if first_status != 202:
        return

    second_status, second = submit_raw(scenario_id, key)
    check("E1", "같은 키 재요청은 새 Job 을 만들지 않는다 (200 reused)",
          second_status == 200, f"status={second_status}")
    check("E1", "같은 jobId 를 돌려준다",
          second and second.get("jobId") == first["jobId"],
          f"{first['jobId']} vs {second and second.get('jobId')}")
    check("E1", "Job 자원은 1개뿐이다", job_count() == before + 1,
          f"{before} → {job_count()}")

    # 같은 키인데 본문이 다르다 — 조용히 덮어쓰면 사용자가 요청한 적 없는 계산이 돈다.
    conflict_status, conflict = submit_raw(scenario_id, key, policy=c.V6_POLICY)
    check("E2", "같은 키 + 다른 본문은 409 로 거절한다",
          conflict_status == 409, f"status={conflict_status}")
    check("E2", "오류 코드가 IDEMPOTENCY_KEY_REUSED",
          bool(conflict) and conflict.get("code") == "IDEMPOTENCY_KEY_REUSED",
          conflict and conflict.get("code"))
    check("E2", "거절이므로 새 실행이 생기지 않는다", job_count() == before + 1,
          f"총 {job_count()}건")
    c.wait_for_job(first["jobId"])


# ── E3 — 사업장 경계 ────────────────────────────────────────────────────────

def scenario_e3():
    print("\n=== E3. 다른 사업장이 같은 키를 써도 섞이지 않는다 ===")
    key = "shared-key-" + uuid.uuid4().hex[:8]
    mine = "scn_e2e_e3a_" + uuid.uuid4().hex[:8]
    theirs = "scn_e2e_e3b_" + uuid.uuid4().hex[:8]
    seed(mine)
    seed(theirs, business_id=OTHER_BUSINESS)

    status_a, a = submit_raw(mine, key)
    status_b, b = submit_raw(theirs, key, business_id=OTHER_BUSINESS)
    check("E3", "두 사업장 모두 접수된다", status_a == 202 and status_b == 202,
          f"{status_a} / {status_b}")
    check("E3", "서로 다른 Job 이다 — 키는 사업장 안에서만 유일하다",
          bool(a) and bool(b) and a.get("jobId") != b.get("jobId"),
          f"{a and a.get('jobId')} vs {b and b.get('jobId')}")
    if a:
        c.wait_for_job(a["jobId"])
    if b:
        c.wait_for_job(b["jobId"])


# ── E4 — 실행 중인 Job 이 있어도 거절하지 않는다 ────────────────────────────

def scenario_e4():
    print("\n=== E4. 이미 RUNNING Job 이 있어도 202 QUEUED 로 받아 둔다 ===")
    scenario_id = "scn_e2e_e4_" + uuid.uuid4().hex[:8]
    version_pk = seed(scenario_id)
    # 같은 사업장에서 다른 계산이 이미 돌고 있는 상태를 만든다.
    c.psql(f"""
        INSERT INTO simulation.simulation_job
          (business_id, store_id, scenario_version_id, job_type, trigger_type, status,
           retry_count, max_retries, requested_at, created_at, updated_at,
           generated_candidate_count, evaluated_candidate_count, valid_candidate_count, public_id,
           twin_version_no, operation_scope, scenario_public_id, scenario_version_no, attempt_no,
           processed_count, retryable)
        VALUES ({c.BUSINESS_ID}, {c.STORE_ID}, {version_pk}, 'SIMULATION', 'USER_REQUESTED', 'RUNNING',
                0, 3, now(), now(), now(), 0, 0, 0, 'job_{uuid.uuid4().hex[:26]}',
                999, 'SIMULATION', '{scenario_id}', 1, 1, 0, false)""")

    status, body = submit_raw(scenario_id, "e4-" + uuid.uuid4().hex[:8])
    check("E4", "거절(409)이 아니라 접수(202)다 — 사용자에게는 대기이지 실패가 아니다",
          status == 202, f"status={status}")
    if status == 202:
        queued = c.psql(f"SELECT status FROM simulation.simulation_job "
                        f"WHERE public_id = '{body['jobId']}'")
        check("E4", "대기열에 남는다 — 앞의 Job 이 끝나면 워커가 집어간다",
              queued in ("QUEUED", "RUNNING", "SUCCEEDED"), f"status={queued}")

    # 막아 두었던 가짜 Job 을 치운다. "사업장당 RUNNING 하나"(INF-004)가 워커의 선점 조건이라,
    # 이 행을 RUNNING 으로 남겨 두면 **이 사업장의 다음 Job 이 영영 선점되지 않는다** —
    # 실제로 첫 실행에서 E5·E6 의 Job 이 그것 때문에 QUEUED 로 굳었다.
    # (운영에서는 lease 만료 복구가 이 상황을 풀지만, 이 가짜 행은 lease 가 없어 아무도 못 줍는다.)
    c.psql(f"""
        UPDATE simulation.simulation_job SET status = 'SUCCEEDED', updated_at = now()
         WHERE business_id = {c.BUSINESS_ID} AND status = 'RUNNING' AND job_type = 'SIMULATION'""")
    check("E4", "앞의 Job 이 끝나면 대기하던 Job 이 실제로 실행된다",
          c.wait_for_job(body["jobId"]) == "SUCCEEDED" if status == 202 else False)


# ── E5 — 취소 ───────────────────────────────────────────────────────────────

def scenario_e5():
    print("\n=== E5. 접수 직후 취소하면 계산이 돌지 않는다 ===")
    scenario_id = "scn_e2e_e5_" + uuid.uuid4().hex[:8]
    seed(scenario_id)
    status, body = submit_raw(scenario_id, "e5-" + uuid.uuid4().hex[:8])
    if status != 202:
        check("E5", "접수", False, f"status={status}")
        return
    job_id = body["jobId"]

    cancel_status, cancel = c.call("POST", f"/internal/simulation-jobs/{job_id}/cancel",
                                   {"businessId": c.BUSINESS_ID})
    check("E5", "취소 요청이 받아들여진다 (QUEUED 면 200, RUNNING 이면 202)",
          cancel_status in (200, 202), f"status={cancel_status}")

    final = c.wait_for_job(job_id, timeout_seconds=120)
    check("E5", "Job 이 CANCELLED 로 끝난다 — 성공으로 둔갑하지 않는다",
          final == "CANCELLED", f"status={final} (응답 {cancel and cancel.get('status')})")
    saved = c.psql(f"""
        SELECT count(*) FROM simulation.optimization_run r
          JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id
         WHERE j.public_id = '{job_id}'""")
    check("E5", "취소된 Job 의 부분 결과는 공개하지 않는다", saved == "0", f"저장된 탐색 {saved}건")


# ── E6 — Kafka 장애 중 접수 ─────────────────────────────────────────────────

def scenario_e6():
    print("\n=== E6. Kafka 가 죽어 있어도 요청이 증발하지 않는다 (Outbox) ===")
    scenario_id = "scn_e2e_e6_" + uuid.uuid4().hex[:8]
    seed(scenario_id)
    print("       Kafka 중지 중...")
    subprocess.run(["docker", "stop", c.KAFKA_CONTAINER], capture_output=True, text=True)
    try:
        status, body = submit_raw(scenario_id, "e6-" + uuid.uuid4().hex[:8])
        check("E6", "브로커가 없어도 접수는 성공한다 — 성공 판정은 DB commit 이지 Kafka 가 아니다",
              status == 202, f"status={status}")
        if status != 202:
            return
        job_id = body["jobId"]
        persisted = c.psql(f"SELECT status FROM simulation.simulation_job WHERE public_id = '{job_id}'")
        check("E6", "Job 이 DB 에 남아 있다", persisted in ("QUEUED", "RUNNING"), f"status={persisted}")
        outbox = c.psql(f"""
            SELECT count(*) FROM simulation.outbox_event
             WHERE payload::text LIKE '%{job_id}%'""")
        check("E6", "발행 대기 Outbox 행이 남는다 — 브로커가 돌아오면 그때 나간다",
              outbox != "0", f"outbox {outbox}건")
    finally:
        print("       Kafka 재기동 중...")
        subprocess.run(["docker", "start", c.KAFKA_CONTAINER], capture_output=True, text=True)
        for _ in range(24):
            health = subprocess.run(
                ["docker", "inspect", "--format", "{{.State.Health.Status}}", c.KAFKA_CONTAINER],
                capture_output=True, text=True).stdout.strip()
            if health == "healthy":
                break
            time.sleep(5)

    final = c.wait_for_job(job_id, timeout_seconds=240)
    check("E6", "브로커가 돌아오면 그 Job 이 실제로 실행된다",
          final == "SUCCEEDED", f"status={final}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--skip-kafka-outage", action="store_true",
                        help="E6(브로커 중지)을 건너뛴다 — 다른 작업과 스택을 공유할 때")
    args = parser.parse_args()

    threading.Thread(target=fin_mock.serve, args=(9099,), daemon=True).start()
    time.sleep(1)
    c.clean_previous(LABEL)
    # E3 이 쓰는 다른 사업장도 같은 이름으로 심으므로 함께 지운다.
    saved_business = c.BUSINESS_ID
    c.BUSINESS_ID = OTHER_BUSINESS
    c.clean_previous(LABEL)
    c.BUSINESS_ID = saved_business

    steps = [scenario_e1_e2, scenario_e3, scenario_e4, scenario_e5]
    if not args.skip_kafka_outage:
        steps.append(scenario_e6)
    for step in steps:
        try:
            step()
        except Exception as failure:  # noqa: BLE001
            check(step.__name__, "시나리오 실행 중 예외", False, repr(failure))
    return c.report()


if __name__ == "__main__":
    sys.exit(main())

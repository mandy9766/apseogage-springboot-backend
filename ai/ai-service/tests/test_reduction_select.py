"""`reduction.select_proposal` — 안전형·과감형 중 하나를 고르는 순수 함수

(AI-011, Spec 2026-09-15-ai011-langgraph-parallel-reduction §테스트 기준).

LLM을 부르지 않는다. `(카드 상태, 결과 N)` 튜플을 직접 만들어 넣는다 — 카드
내용 자체는 이 함수가 보지 않으므로 어느 쪽이 채택됐는지 구분할 표식만 담는다.
"""

from __future__ import annotations

from app.reduction import select_proposal

SAFE = [{"who": "safe"}]
AGGRESSIVE = [{"who": "aggressive"}]


def test_both_reach_target_picks_less_reduced():
    """둘 다 목표를 달성하면 그중 가장 덜 줄인 것을 채택하고 종료한다."""
    winner = select_proposal(
        current_n=625, target_n=200, floor_n=20, remaining_rounds=3,
        safe=(SAFE, 180), aggressive=(AGGRESSIVE, 24),
    )
    assert winner == (SAFE, 180)


def test_both_meet_required_speed_picks_less_reduced():
    """둘 다 필요 속도를 만족하면(목표는 미달) 가장 덜 줄인 것을 채택한다."""
    # 625 -> 200, 남은 3라운드: 필요 배수 = (625/200)**(1/3) ≈ 1.46배.
    winner = select_proposal(
        current_n=625, target_n=200, floor_n=20, remaining_rounds=3,
        safe=(SAFE, 400),  # 625/400 ≈ 1.56배 — 만족
        aggressive=(AGGRESSIVE, 250),  # 625/250 = 2.5배 — 만족
    )
    assert winner == (SAFE, 400)


def test_only_aggressive_meets_speed():
    """안전형만 필요 속도에 미달하면 과감형을 채택한다."""
    winner = select_proposal(
        current_n=625, target_n=200, floor_n=20, remaining_rounds=3,
        safe=(SAFE, 480),  # 625/480 ≈ 1.30배 — 미달
        aggressive=(AGGRESSIVE, 250),  # 2.5배 — 만족
    )
    assert winner == (AGGRESSIVE, 250)


def test_both_miss_speed_picks_more_reduced():
    """둘 다 필요 속도에 미달하면 더 많이 줄인 쪽을 채택한다."""
    winner = select_proposal(
        current_n=625, target_n=200, floor_n=1, remaining_rounds=1,
        # 마지막 라운드 — 필요 배수 = 625/200 = 3.125배. 둘 다 못 미친다.
        safe=(SAFE, 500),  # 1.25배
        aggressive=(AGGRESSIVE, 450),  # 1.39배
    )
    assert winner == (AGGRESSIVE, 450)


def test_below_floor_is_rejected_when_target_not_reached():
    """목표 미달인 안이 하한 밑이면 탈락하고, 남은 안이 채택된다."""
    winner = select_proposal(
        current_n=100, target_n=10, floor_n=30, remaining_rounds=1,
        safe=(SAFE, 40),  # 하한(30) 이상 — 유효
        aggressive=(AGGRESSIVE, 20),  # 하한 밑 — 탈락
    )
    assert winner == (SAFE, 40)


def test_both_below_floor_and_target_unmet_reverts():
    """목표도 못 미치고 둘 다 하한 밑이면 `None` — 라운드를 되돌린다."""
    winner = select_proposal(
        current_n=100, target_n=5, floor_n=30, remaining_rounds=1,
        safe=(SAFE, 15),
        aggressive=(AGGRESSIVE, 20),
    )
    assert winner is None


def test_target_reached_overrides_floor():
    """목표를 달성한 안은 하한 미만이어도 채택한다 — 목표 달성이 하한보다 먼저다.

    `stop_reason()`도 TARGET_REACHED를 FLOOR_REACHED보다 먼저 확인한다 —
    두 함수가 같은 라운드를 다르게 판정하면 안 된다.
    """
    winner = select_proposal(
        current_n=60, target_n=200, floor_n=20, remaining_rounds=3,
        safe=(SAFE, 18),  # 하한(20) 미만이지만 목표(200)는 이미 달성
        aggressive=(AGGRESSIVE, 8),
    )
    assert winner == (SAFE, 18)


def test_required_speed_gets_stricter_as_rounds_run_out():
    """같은 (현재, 목표)라도 남은 라운드가 적을수록 필요 속도가 엄격해진다."""
    safe = (SAFE, 400)  # 625/400 ≈ 1.56배
    aggressive = (AGGRESSIVE, 390)  # 625/390 ≈ 1.60배

    # 남은 3라운드 — 필요 배수 ≈ 1.46배. 둘 다 만족 -> 덜 줄인 안(safe).
    winner_early = select_proposal(
        current_n=625, target_n=200, floor_n=1, remaining_rounds=3,
        safe=safe, aggressive=aggressive,
    )
    assert winner_early == safe

    # 마지막 라운드 — 필요 배수 = 3.125배. 둘 다 미달 -> 더 많이 줄인 안(aggressive).
    winner_last = select_proposal(
        current_n=625, target_n=200, floor_n=1, remaining_rounds=1,
        safe=safe, aggressive=aggressive,
    )
    assert winner_last == aggressive


def test_one_candidate_missing_uses_the_other():
    """한쪽이 `None`(검증 실패·응답 실패)이면 남은 안으로 판정한다."""
    winner = select_proposal(
        current_n=625, target_n=200, floor_n=20, remaining_rounds=1,
        safe=None,
        aggressive=(AGGRESSIVE, 180),
    )
    assert winner == (AGGRESSIVE, 180)

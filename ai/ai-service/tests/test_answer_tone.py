"""요약·결과 설명의 말투 지시 (Spec 2026-09-26-ai-answer-polish 3·5).

운영 LLM 이 "~입니다" 로 숫자를 줄줄이 옮기고("현금 유입은 …입니다. 현금 유출은 …입니다."),
결과 설명에서는 "자금 부족 시작은 없음, 자금 부족 회복은 없음…" 을 썼다. 여기서 확인하는 것은
지시문이 말투·문장 수·나열 금지를 요구하면서도 **검증 규칙(원 단위 그대로, 새 숫자 금지)은
그대로 두는지**다.
"""

from __future__ import annotations

from app.llm import prompts

MONTH = prompts._PURPOSE_GUIDE["DIAGNOSTICS_SUMMARY"]
YEAR = prompts._PURPOSE_GUIDE["DIAGNOSTICS_YEAR_SUMMARY"]
EXPLANATION = prompts._PURPOSE_GUIDE["RESULT_EXPLANATION"]


def test_summaries_ask_for_owner_tone_in_two_or_three_sentences():
    for guide in (MONTH, YEAR):
        assert "~예요/~어요" in guide
        assert "2~3문장" in guide
        assert "여는 말 없이" in guide
        assert "나열하지 마십시오" in guide


def test_summaries_keep_exact_won_and_forbid_new_numbers():
    """말투를 바꿔도 검증 규칙은 약해지지 않는다 — 반올림하면 원 단위 대조에서 폐기된다."""
    for guide in (MONTH, YEAR):
        assert "원 단위 값을 그대로" in guide
        assert "새 숫자" in guide
        assert "전망" in guide


def test_month_summary_calls_deposits_deposits():
    assert "'매출' 이라고 부르지 말고 '입금' 이라고 부르십시오" in MONTH
    assert "가게 입금(통장 기준)" in MONTH


def test_month_summary_uses_the_server_gap_with_label_direction():
    """차이는 서버가 준 지표다. 모델은 방향을 라벨에서 읽고 값은 그대로 쓴다."""
    assert "최근 1년 월평균보다" in MONTH
    assert "'더'·'덜'" in MONTH
    assert "진행 중" in MONTH


def test_year_summary_mentions_the_monthly_average():
    assert "월평균 순현금흐름" in YEAR


def test_result_explanation_forbids_listing_absent_fields():
    assert "~예요/~어요" in EXPLANATION
    assert "나열하지 마십시오" in EXPLANATION

    when = prompts.EXPLANATION_SCHEMA["properties"]["sections"]["properties"]["when"]["description"]
    assert "'10월 12일'" in when
    assert "한 문장으로만" in when
    # 예전 지시가 시점마다 "없음" 을 적게 만들었다.
    assert "'없음' 인 시점" not in when


def test_month_prompt_lists_the_new_metrics_verbatim():
    message = prompts.narrative_user_message({
        "purpose": "DIAGNOSTICS_SUMMARY",
        "metrics": [
            {
                "code": "NET_CASH_FLOW_VS_YEAR_AVERAGE",
                "label": "9월 순현금흐름이 최근 1년 월평균보다 덜 남은 금액(이번 달은 아직 진행 중)",
                "value": 760000,
                "unit": "KRW",
                "period": {"from": "2026-09-01", "to": "2026-09-30"},
            },
        ],
        "sources": ["STORE"],
    })

    assert MONTH in message
    assert (
        "9월 순현금흐름이 최근 1년 월평균보다 덜 남은 금액(이번 달은 아직 진행 중): 760,000원 "
        "[NET_CASH_FLOW_VS_YEAR_AVERAGE]"
    ) in message

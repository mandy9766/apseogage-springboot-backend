"""챗봇 정확성·말투 지시 (Spec 2026-09-26-chat-accuracy-and-tone 1·3·5).

0926 20:15 운영 리허설:
- "올해 제일 잘 된 달?" → "2026년 1월" (실제 7월). 월별 목록에서 모델이 최대 달을 골랐다.
- "요즘 장사 어때? 한 줄로" → "~입니다" 숫자 네 문장.
- 최적 시작 달 둘째 문장 "…지금 그대로보다 적은 돈은 2,212,567원이에요(28,607,399원)".
"""

from __future__ import annotations

from app.llm import prompts
from app.llm.prompts import narrative_boundary, narrative_user_message

CHAT = prompts._PURPOSE_GUIDE["CHAT_ANSWER"]

RANKING_METRICS = [
    {"code": "SALES_BEST_MONTH", "label": "조회 기간 중 매출(입금 기준)이 가장 많은 달(2026년 7월)",
     "value": 25_987_766, "unit": "KRW"},
    {"code": "SALES_2026_01", "label": "2026-01 매출(입금 기준)", "value": 23_725_515, "unit": "KRW"},
]


def test_chat_answer_uses_owner_tone_and_short_answers():
    assert "'~예요/~어요' 말투" in CHAT
    assert "'~입니다'로 끝내지 마십시오" in CHAT
    assert "첫 문장이 곧 답입니다" in CHAT
    assert "2~3문장" in CHAT
    assert "'한 줄'·'짧게'·'간단히'" in CHAT
    assert "headline 한 문장만" in CHAT
    assert "숫자를 나열하지 마십시오" in CHAT
    assert "2~3개만" in CHAT


def test_chat_answer_keeps_the_verification_rules():
    """말투를 바꿔도 기존 규칙은 남는다."""
    assert "대신 채우지 마십시오" in CHAT
    assert "숫자와 날짜를 전혀 쓰지 마십시오" in CHAT
    assert "PLAN_TIGHTEST_MONTH_END_BALANCE" in CHAT


def test_extremes_only_from_server_ranking_metrics():
    assert "SALES_BEST_MONTH" in CHAT and "NET_CASH_FLOW_WORST_MONTH" in CHAT
    assert "월별 목록을 보고 가장 큰 값·작은 값을 스스로 고르지 마십시오" in CHAT
    assert "순위 지표가 없으면 어느 달이 가장 많거나 적다고 말하지 마십시오" in CHAT


def test_ranking_metric_is_listed_with_its_month():
    prompt = narrative_user_message({
        "purpose": "CHAT_ANSWER",
        "question": "올해 장사가 제일 잘 된 달이랑 제일 힘들었던 달은 언제야?",
        "metrics": RANKING_METRICS,
        "today": "2026-09-26",
    })
    assert (
        "조회 기간 중 매출(입금 기준)이 가장 많은 달(2026년 7월): 25,987,766원 [SALES_BEST_MONTH]"
    ) in prompt


def test_judgment_only_from_average_gap_metric():
    assert "NET_CASH_FLOW_VS_MONTHLY_AVERAGE" in CHAT
    assert "'더'·'덜'" in CHAT
    assert "진행 중" in CHAT
    assert "그 지표가 없으면 좋다·나쁘다를 판단하지 마십시오" in CHAT


def test_one_line_question_gets_an_explicit_length_rule():
    one_line = narrative_user_message({
        "purpose": "CHAT_ANSWER",
        "question": "요즘 우리 가게 장사 어때? 한 줄로 말해줘",
        "metrics": RANKING_METRICS,
    })
    assert "이번 질문은 짧은 답을 원합니다: headline 한 문장만 쓰고 body 는 빈 배열로 두십시오." in one_line

    plain = narrative_user_message({
        "purpose": "CHAT_ANSWER",
        "question": "요즘 우리 가게 장사 어때?",
        "metrics": RANKING_METRICS,
    })
    assert "이번 질문은 짧은 답을 원합니다" not in plain

    # 요약 용도는 질문이 없다 — 붙지 않는다.
    summary = narrative_user_message({"purpose": "DIAGNOSTICS_SUMMARY", "question": "짧게", "metrics": []})
    assert "이번 질문은 짧은 답을 원합니다" not in summary


def test_best_start_second_sentence_shape():
    guide = prompts._BEST_START_GUIDE
    assert "○○○○년 ○월에 시작하면 1년 중 가장 적은 잔액이 ○○원으로 지금보다 ○○원 줄어요." in guide
    assert "적은 돈은" not in guide


def test_every_purpose_ends_sentences_with_yeyo():
    for purpose in ("CHAT_ANSWER", "CHAT_SMALL_TALK", "DIAGNOSTICS_SUMMARY", "RESULT_EXPLANATION",
                    "PLAN_TRADEOFF", "ANOMALY_EXPLANATION", "CARD_IMPACT_SUMMARY"):
        boundary = narrative_boundary(purpose)
        assert "'~예요/~어요'" in boundary
        assert "'~입니다'·'~습니다'로 끝내지 마십시오" in boundary


def test_settlement_quotes_stay_verbatim():
    """정산 설명은 인용 문장을 그대로 복사한다 — 말투 규칙의 예외다."""
    boundary = narrative_boundary("SETTLEMENT_ASSUMPTION_REVIEW")
    assert "그대로 복사하라고 준 인용 문장은 예외" in boundary

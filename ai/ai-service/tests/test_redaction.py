"""자유 텍스트 마스킹 (`S15P21A308-341` 2차).

**보존 테스트가 탐지 테스트만큼 중요하다.** 금액·기간·비율·metric code 를
훼손하면 모델이 맞게 말한 문장이 교차검증에서 폐기된다 (`FR-AI-010`) —
개인정보를 지키려다 기능을 깨뜨리는 것이다.
"""

from __future__ import annotations

import pytest

from app.llm.prompts import narrative_user_message, tool_plan_user_message
from app.llm.redaction import MASK, redact, redact_turns


class TestDetects:
    """형태가 정해진 것과 문맥이 분명한 것을 지운다."""

    @pytest.mark.parametrize(
        "raw,leaked",
        [
            ("문의는 hong@example.com 으로 주세요", "hong@example.com"),
            ("a@b.co 로 보내줘", "a@b.co"),
            ("연락처 010-1234-5678 입니다", "010-1234-5678"),
            ("01012345678 로 전화 주세요", "01012345678"),
            ("+82 10-1234-5678", "10-1234-5678"),
            ("주민번호 900101-1234567 확인", "900101-1234567"),
            ("토큰 eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abc123 입니다",
             "eyJhbGciOiJIUzI1NiJ9"),
            ("Bearer abcdef1234567890 로 호출", "abcdef1234567890"),
            ("Authorization: Token1234567890", "Token1234567890"),
            ("키는 sk-abcdefghijklmnop 야", "sk-abcdefghijklmnop"),
            ("api_key-ABCDEFGH1234", "api_key-ABCDEFGH1234"),
            ("비밀번호는 hunter2222 입니다", "hunter2222"),
            ("password=SuperSecret1", "SuperSecret1"),
        ],
    )
    def test_removes(self, raw, leaked):
        out = redact(raw)
        assert leaked not in out, out
        assert MASK in out

    @pytest.mark.parametrize(
        "raw,leaked",
        [
            ("계좌번호 110-234-567890 으로 입금됐어", "110-234-567890"),
            ("입금 1102345678 확인해줘", "1102345678"),
            ("이체 계좌 3333-01-1234567", "3333-01-1234567"),
        ],
    )
    def test_removes_account_in_context(self, raw, leaked):
        """계좌는 **문맥어가 있을 때만** 지운다."""
        out = redact(raw)
        assert leaked not in out, out
        assert MASK in out

    def test_keeps_account_context_word(self):
        """번호만 가리고 문맥어는 남긴다 — 모델이 무슨 이야기인지 알아야 한다."""
        out = redact("계좌 110-234-567890 잔액 알려줘")
        assert "계좌" in out
        assert "잔액" in out
        assert "110-234-567890" not in out


class TestPreserves:
    """확정 데이터를 훼손하지 않는다 — 교차검증의 기준값이다 (FR-AI-010)."""

    @pytest.mark.parametrize(
        "text",
        [
            "8월 순현금흐름은 1,240,000원입니다",
            "안전마진이 -800000 원이야",
            "2026-09-10 기준으로 알려줘",
            "2026-09 매출 얼마야",
            "재료비 비중 25.5% 인가요",
            "SALES_2026_08 지표 보여줘",
            "미분류 거래 3건 있어",
            "최근 3개월 순현금흐름은 어때?",
            "이 계획에서 가장 위험한 달은 언제야?",
            "지난달 대비 재료비가 얼마나 늘었어?",
            "2026-11-14 에 부족해진다고 했는데 왜?",
            "기말 잔액 5,600,000원 과 최저 잔액 1,200,000원 차이는?",
        ],
    )
    def test_unchanged(self, text):
        assert redact(text) == text

    def test_long_digits_without_context_survive(self):
        """문맥 없는 숫자열은 건드리지 않는다.

        금액과 계좌를 형태로 구분할 수 없다. 오탐을 줄이는 대신 미탐을
        받아들인 선택이고, 그 한계를 계약에 적었다.
        """
        assert redact("매출이 1102345678 원이야") == "매출이 1102345678 원이야"

    def test_date_is_not_mistaken_for_rrn(self):
        """`2026-09-10`(4-2-2)과 주민번호(6-7)는 형태가 다르다."""
        assert redact("2026-09-10") == "2026-09-10"

    def test_business_registration_number_is_not_a_rrn(self):
        """사업자번호 `123-45-67890`(3-2-5)도 주민번호가 아니다."""
        assert redact("사업자 123-45-67890") == "사업자 123-45-67890"


class TestEdges:
    def test_none_and_empty(self):
        assert redact(None) is None
        assert redact("") == ""

    def test_caps_length(self):
        out = redact("가" * 10_000)
        assert len(out) <= 4_000

    def test_fully_redacted_question_is_not_empty_string(self):
        """전부 가려져도 빈 문자열이 되지 않는다 — 호출자가 '값 없음'과 구분한다."""
        assert redact("hong@example.com") == MASK

    def test_multiple_kinds_in_one_text(self):
        out = redact("hong@example.com 이고 010-1234-5678 이며 계좌 110-234-567890")
        assert "hong@example.com" not in out
        assert "010-1234-5678" not in out
        assert "110-234-567890" not in out

    def test_turns_keep_role(self):
        turns = redact_turns([{"role": "USER", "content": "hong@example.com"}])
        assert turns[0]["role"] == "USER"
        assert turns[0]["content"] == MASK

    def test_turns_none(self):
        assert redact_turns(None) == []


class TestAppliedAtPromptBoundary:
    """**모듈이 있는 것으로는 부족하다.** 실제 프롬프트에 적용되는지 본다."""

    METRICS = [{"code": "SALES", "label": "매출", "value": 1_240_000, "unit": "KRW"}]

    def test_narrative_question_is_redacted(self):
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "hong@example.com 로 입금된 거 뭐야",
            "metrics": self.METRICS,
        })
        assert "hong@example.com" not in prompt
        assert MASK in prompt

    def test_narrative_metrics_survive(self):
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "8월 매출 알려줘",
            "metrics": self.METRICS,
        })
        # 지표는 구조화 데이터라 마스킹 대상이 아니다. 금액이 그대로 있어야 한다.
        assert "1,240,000" in prompt or "1240000" in prompt
        assert "SALES" in prompt

    def test_tool_plan_question_is_redacted(self):
        prompt = tool_plan_user_message({
            "question": "010-1234-5678 로 결제된 거 알려줘",
            "asOf": "2026-09-10",
            "availableTools": [{"code": "STORE_FINANCIAL_READ", "description": "d",
                                "parameters": []}],
        })
        assert "010-1234-5678" not in prompt
        assert MASK in prompt

    def test_tool_plan_history_is_redacted(self):
        prompt = tool_plan_user_message({
            "question": "이어서 알려줘",
            "asOf": "2026-09-10",
            "history": [{"role": "USER", "content": "계좌 110-234-567890 알려줘"}],
            "availableTools": [{"code": "STORE_FINANCIAL_READ", "description": "d",
                                "parameters": []}],
        })
        assert "110-234-567890" not in prompt

    def test_tool_plan_as_of_survives(self):
        """기준일이 지워지면 모델이 연도를 찍는다 (Spec E21)."""
        prompt = tool_plan_user_message({
            "question": "지난 3개월 매출",
            "asOf": "2026-09-10",
            "availableTools": [{"code": "STORE_FINANCIAL_READ", "description": "d",
                                "parameters": []}],
        })
        assert "2026-09-10" in prompt

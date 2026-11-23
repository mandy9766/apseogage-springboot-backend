"""챗봇 답변 프롬프트가 무엇을 싣는지 고정한다 (`S15P21A308-451`).

여기 있는 지시가 빠졌을 때 실제로 나온 답변을 각 테스트에 적어 둔다. 프롬프트는
눈으로 봐서는 무엇이 빠졌는지 알 수 없고, 빠져도 조용히 나쁜 답변이 나올 뿐이다.
"""

from app.llm.prompts import (
    EXPLANATION_SCHEMA,
    NARRATIVE_SCHEMA,
    narrative_schema,
    narrative_user_message,
)

METRICS = [
    {"code": "SALES_2026_08", "label": "2026-08 매출", "value": 34_600_000, "unit": "KRW"},
]


class TestReferenceDate:
    """'저번 달' 을 풀려면 오늘이 며칠인지 알아야 한다."""

    def test_chat_prompt_states_today(self):
        # 없을 때: "저번달 매출에 대한 정보는 없습니다. ... 2026-08 매출은
        # 34,600,000원입니다." — 없다고 해 놓고 바로 그 값을 인용했다.
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "저번달 매출은?",
            "metrics": METRICS,
            "today": "2026-09-17",
        })
        assert "2026-09-17" in prompt
        assert "저번 달" in prompt

    def test_today_defaults_to_server_date(self):
        # 호출자가 주지 않아도 기준일이 빠지지 않는다.
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "저번달 매출은?",
            "metrics": METRICS,
        })
        assert "오늘 날짜:" in prompt

    def test_other_purposes_do_not_get_it(self):
        # 진단 요약은 대상 월이 이미 정해져 있다. 기준일을 더하면 모델이
        # 그 날짜를 문장에 쓰고 교차검증에서 폐기된다.
        prompt = narrative_user_message({
            "purpose": "DIAGNOSTICS_SUMMARY",
            "metrics": METRICS,
        })
        assert "오늘 날짜:" not in prompt


class TestNoIrrelevantMetrics:
    """질문에 답할 수치가 없을 때 다른 지표로 문단을 채우지 않는다."""

    def test_guide_forbids_substituting_other_metrics(self):
        # 없을 때: "재작년 7월매출은?" → "현재 현금 잔액은 18,400,000원입니다."
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "재작년 7월 매출은?",
            "metrics": METRICS,
        })
        assert "대신 채우지 마십시오" in prompt

    def test_no_data_answer_carries_no_digits(self):
        # 확정 시점이 없으면 문장의 모든 날짜가 검증 실패다. "2024년 7월 자료가
        # 없습니다" 가 통째로 폐기돼 사용자에게는 답이 사라진 것으로 보였다.
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "재작년 7월 매출은?",
            "metrics": METRICS,
        })
        assert "숫자와 날짜를 전혀 쓰지 마십시오" in prompt

    def test_guide_forbids_denying_given_metrics(self):
        # 반대 실수: 안전마진을 다 받고서 "구체적인 수치는 제공되지 않았습니다".
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "계획대로 가면 안전해?",
            "metrics": METRICS,
        })
        assert "'제공되지 않았다'" in prompt

    def test_headline_does_not_force_a_citation(self):
        # "최소 하나 인용한다" 였던 자리. 그 지시가 답할 수치가 없을 때도
        # 인용을 강제해 아무 지표나 끌어오게 만들었다.
        headline = NARRATIVE_SCHEMA["properties"]["headline"]["description"]
        assert "최소 하나" not in headline
        assert "다른 지표를 대신 인용하지 않는다" in headline


class TestDemoUpgradeGuides:
    """Spec 2026-09-26 C1·C2·C4 — 계획 위험·알림·매출 구분."""

    def _prompt(self, metrics):
        return narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "계획대로 가면 안전해?",
            "metrics": metrics,
            "today": "2026-09-26",
        })

    def test_verdict_is_shown_by_label_not_by_number(self):
        # 값(순서 번호)을 보여 주면 "위험 판정 2건" 이 나온다.
        prompt = self._prompt([{
            "code": "PLAN_RISK_VERDICT", "label": "계획 위험 판정: 잔액 부족",
            "value": 2, "unit": "COUNT",
        }])
        line = next(l for l in prompt.splitlines() if "PLAN_RISK_VERDICT]" in l)
        assert "잔액 부족" in line
        assert "2건" not in line
        assert "숫자로 적지 마십시오" in line

    def test_tightest_month_guide(self):
        prompt = self._prompt([{
            "code": "PLAN_TIGHTEST_MONTH_END_BALANCE", "label": "가장 빠듯한 달(2027-03) 월말 잔액",
            "value": 21_034_500, "unit": "KRW",
        }])
        assert "가장 빠듯해요" in prompt
        assert "21,034,500원 [PLAN_TIGHTEST_MONTH_END_BALANCE]" in prompt

    def test_alert_and_sales_basis_guides(self):
        prompt = self._prompt(METRICS)
        assert "ALERT_" in prompt
        assert "원인을 단정하지 말고" in prompt
        assert "'매출(POS 기준)'" in prompt and "'입금 기준'" in prompt

    def test_tool_plan_routes_alert_questions(self):
        from app.llm.prompts import TOOL_PLAN_SYSTEM
        assert "어제 매출 왜 줄었어?" in TOOL_PLAN_SYSTEM
        assert "ALERT_READ" in TOOL_PLAN_SYSTEM


class TestLimitationsAreAboutData:
    """`limitations` 는 화면에 그대로 나간다. 프롬프트 규칙이 새면 사용자가 본다."""

    def test_narrative_schema_forbids_copying_rules(self):
        description = NARRATIVE_SCHEMA["properties"]["limitations"]["description"]
        assert "옮겨 적지 않는다" in description
        assert "일반론" in description

    def test_explanation_schema_defines_the_field_by_its_reader(self):
        """금지 목록이 아니라 "누가 읽는 문장인가" 로 정의한다 (S15P21A308-456).

        "옮겨 적지 마라" 를 넣었더니 표현만 바꿔서 왔다 — 금지형 대신 자기 행동
        보고("계산된 수치 외의 숫자를 사용하지 않았습니다") 로. 금지 목록을
        늘리는 싸움이라 정의를 바꿨다.
        """
        description = EXPLANATION_SCHEMA["properties"]["limitations"]["description"]
        assert "사장님이 읽고 판단에 쓰는 문장" in description
        assert "네 행동을 보고하는 문장" in description

    def test_result_explanation_uses_explanation_schema(self):
        assert narrative_schema("RESULT_EXPLANATION") is EXPLANATION_SCHEMA


# ── 대화 답변 (S15P21A308-453) ────────────────────────────────

from app.llm.prompts import CONVERSATIONAL_SCHEMA, narrative_schema  # noqa: E402


class TestConversationalPrompt:
    """인사·능력 안내. 수치를 싣지 않고, 무엇을 말할지는 서버가 준다."""

    PAYLOAD = {
        "purpose": "CHAT_CAPABILITY",
        "question": "뭘 도와줄 수 있어?",
        "answerable": ["내 가게의 매출·재료비"],
        "unavailable": ["동네 평균 비교 — 지금은 외부 자료를 쓸 수 없습니다"],
        "suggestedQuestions": ["최근 3개월 순현금흐름은 어때?"],
    }

    def test_lists_what_the_server_says_is_possible(self):
        prompt = narrative_user_message(self.PAYLOAD)
        assert "지금 답할 수 있는 것:" in prompt
        assert "내 가게의 매출·재료비" in prompt

    def test_explains_what_is_blocked(self):
        prompt = narrative_user_message(self.PAYLOAD)
        assert "지금 쓸 수 없는 근거" in prompt
        assert "외부 자료를 쓸 수 없습니다" in prompt

    def test_carries_suggested_questions_verbatim(self):
        prompt = narrative_user_message(self.PAYLOAD)
        assert "최근 3개월 순현금흐름은 어때?" in prompt

    def test_never_asks_for_metrics(self):
        # 수치를 실을 자리가 없다. 있으면 모델이 인용하고, 그 숫자는 조회된 적이 없다.
        prompt = narrative_user_message(self.PAYLOAD)
        assert "인용 가능한 수치" not in prompt

    def test_forbids_digits(self):
        prompt = narrative_user_message(self.PAYLOAD)
        assert "숫자와 날짜를 쓰지 마십시오" in prompt

    def test_forbids_inventing_features(self):
        # 능력 안내는 목록을 사실로 못 박는다.
        assert "적힌 것만 말하십시오" in narrative_user_message(self.PAYLOAD)
        # 인사는 목록 밖 기능을 금지한다.
        assert "지어내지 마십시오" in narrative_user_message(
            {**self.PAYLOAD, "purpose": "CHAT_SMALL_TALK"})

    def test_small_talk_greets_then_guides(self):
        prompt = narrative_user_message(
            {**self.PAYLOAD, "purpose": "CHAT_SMALL_TALK", "intent": "GREETING"})
        assert "만날 때 하는 인사" in prompt
        assert "지금 답할 수 있는 것:" in prompt

    def test_farewell_must_not_say_hello(self):
        # "ㅂㅇ" 에 "안녕하세요" 로 답하던 자리다 (S15P21A308-454).
        prompt = narrative_user_message(
            {**self.PAYLOAD, "purpose": "CHAT_SMALL_TALK", "intent": "FAREWELL"})
        assert "'안녕하세요' 로 답하지 마십시오" in prompt
        assert "배웅" in prompt

    def test_complaint_apologises_instead_of_cheering(self):
        prompt = narrative_user_message(
            {**self.PAYLOAD, "purpose": "CHAT_SMALL_TALK", "intent": "COMPLAINT"})
        assert "응원하지 마십시오" in prompt
        assert "사과" in prompt

    def test_backchannel_does_not_greet(self):
        # "오호라" 에 "안녕하세요" 가 나왔다. 이미 대화 중이다.
        prompt = narrative_user_message(
            {**self.PAYLOAD, "purpose": "CHAT_SMALL_TALK", "intent": "BACKCHANNEL"})
        assert "인사하지 마십시오" in prompt

    def test_tone_is_restrained(self):
        # "열심히 하시는 모습이 정말 멋집니다" 까지 나왔다. 금융 도구다.
        prompt = narrative_user_message(
            {**self.PAYLOAD, "purpose": "CHAT_SMALL_TALK", "intent": "GREETING"})
        assert "응원·덕담·감탄을 하지 마십시오" in prompt
        assert "한두 문장으로 끝내십시오" in prompt

    def test_unknown_intent_is_ignored_not_fatal(self):
        # 새 종류가 생겨도 프롬프트가 깨지지 않는다.
        prompt = narrative_user_message(
            {**self.PAYLOAD, "purpose": "CHAT_SMALL_TALK", "intent": "NOPE"})
        assert "지금 답할 수 있는 것:" in prompt

    def test_nothing_answerable_is_said_plainly(self):
        prompt = narrative_user_message({**self.PAYLOAD, "answerable": []})
        assert "없습니다" in prompt

    def test_uses_the_conversational_schema(self):
        assert narrative_schema("CHAT_SMALL_TALK") is CONVERSATIONAL_SCHEMA
        assert narrative_schema("CHAT_CAPABILITY") is CONVERSATIONAL_SCHEMA

    def test_schema_has_no_limitations(self):
        # 인용한 자료가 없으니 자료의 한계도 없다. 요구하면 모델이 빈칸을
        # 자기 지시문으로 채운다 (S15P21A308-451 에서 겪었다).
        assert "limitations" not in CONVERSATIONAL_SCHEMA["properties"]


class TestIntentClassification:
    """애매하면 DATA 로 기울인다 — 분류 오류의 손해가 비대칭이다."""

    def test_tool_plan_schema_offers_intent(self):
        from app.llm.prompts import TOOL_PLAN_SCHEMA

        kinds = TOOL_PLAN_SCHEMA["properties"]["intent"]["enum"]
        assert kinds[0] == "DATA", "기본값이 맨 앞이다"
        # 잡담을 종류별로 나눈다 (S15P21A308-454). 한 종류로 뭉치면 "ㅂㅇ"(작별)에
        # "안녕하세요" 로 답하고 불만과 맞장구를 구분하지 못한다.
        assert {"GREETING", "FAREWELL", "THANKS", "BACKCHANNEL",
                "COMPLAINT", "IDENTITY", "CHITCHAT"} <= set(kinds)

    def test_prompt_separates_hello_from_goodbye(self):
        from app.llm.prompts import TOOL_PLAN_SYSTEM

        assert "ㅎㅇ" in TOOL_PLAN_SYSTEM and "ㅂㅇ" in TOOL_PLAN_SYSTEM

    def test_prompt_tells_the_model_to_read_history_first(self):
        # "그게 몇월인데" 가 인사로 분류돼 대화가 끊겼다.
        from app.llm.prompts import TOOL_PLAN_SYSTEM

        assert "이전 대화를 먼저 보십시오" in TOOL_PLAN_SYSTEM
        assert "그게 몇월인데" in TOOL_PLAN_SYSTEM

    def test_tool_plan_prompt_leans_to_data(self):
        from app.llm.prompts import TOOL_PLAN_SYSTEM

        assert "애매하면 DATA를 고르십시오" in TOOL_PLAN_SYSTEM
        # 판단을 요구하는 질문은 수치가 필요하다.
        assert "이번 달 괜찮아?" in TOOL_PLAN_SYSTEM


class TestStrictSchemaInvariant:
    """strict 구조화 출력의 규칙을 테스트로 고정한다.

    `additionalProperties: false` 인 객체는 **모든 속성이 required** 여야 한다.
    하나라도 빠지면 LLM 호출이 422 로 떨어지고, 그러면 챗봇이 질문 종류와
    상관없이 전부 "지금은 답변을 만들 수 없습니다" 가 된다 — 실제로 그랬다.
    스키마를 눈으로 봐서는 알 수 없는 종류의 실수다.
    """

    def _check(self, node, path="root"):
        if not isinstance(node, dict):
            return
        if node.get("type") == "object" and node.get("additionalProperties") is False:
            properties = set(node.get("properties", {}))
            required = set(node.get("required", []))
            assert properties == required, (
                f"{path}: required 와 properties 가 다르다. "
                f"빠진 것={sorted(properties - required)}"
            )
        for key, child in (node.get("properties") or {}).items():
            self._check(child, f"{path}.{key}")
        if "items" in node:
            self._check(node["items"], f"{path}[]")

    def test_every_strict_object_requires_all_properties(self):
        from app.llm import prompts

        for name in dir(prompts):
            if not name.endswith("_SCHEMA"):
                continue
            self._check(getattr(prompts, name), name)


class TestWhatIf:
    """말로 하는 시뮬레이션 (Spec 2026-09-26-ai-chat-demo-upgrade §E)."""

    WHAT_IF_METRICS = [
        {"code": "WHAT_IF_PLAN_MIN_BALANCE", "label": "이 계획대로면 가장 낮은 월말 잔액",
         "value": 24_300_000, "unit": "KRW"},
        {"code": "WHAT_IF_ENDING_GAP", "label": "1년 뒤 지금 그대로보다 적게 남는 돈",
         "value": 9_000_000, "unit": "KRW"},
    ]

    def test_planner_picks_what_if_for_hypotheticals(self):
        from app.llm.prompts import TOOL_PLAN_SYSTEM

        assert "WHAT_IF_SIMULATE" in TOOL_PLAN_SYSTEM
        assert "~해도 괜찮을까?" in TOOL_PLAN_SYSTEM
        # 금액을 지어내지 않는다. 서버가 되묻는다.
        assert "말하지 않았으면 amount를 넣지 마십시오" in TOOL_PLAN_SYSTEM
        # 저장한 계획의 결과 질문은 가정 질문이 아니다.
        assert "저장한 계획대로 가면?" in TOOL_PLAN_SYSTEM

    def test_narrative_gets_what_if_guide_only_with_what_if_metrics(self):
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "12월에 알바 한 명 더 뽑으면?",
            "metrics": self.WHAT_IF_METRICS,
        })
        assert "가정 계산" in prompt
        assert "2~3문장" in prompt
        assert "직접 계산하지 마십시오" in prompt
        assert "저장했다" in prompt
        assert "24,300,000원" in prompt

        plain = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "8월 매출은?",
            "metrics": METRICS,
        })
        assert "가정 계산" not in plain

    def test_headline_is_a_sentence_and_body_does_not_repeat_it(self):
        # 0926 리허설: "이 계획대로면 가장 빠듯한 달과 잔액 이 계획대로면 2026년 09월이 …" —
        # 번호 목록 "(1) 가장 빠듯한 달과 …" 을 headline 에 제목처럼 옮기고 body 에서 되풀이했다
        # (Spec 2026-09-26-ai-answer-polish 4).
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "12월부터 월 120만원으로 알바 한 명 뽑으면 어때?",
            "metrics": self.WHAT_IF_METRICS,
        })
        assert "headline 은 제목이 아니라 완결된 문장" in prompt
        assert "headline 에 쓴 달·금액을 다시 쓰지 말고" in prompt
        assert "(1)" not in prompt
        # 계획 시작 전 달을 "가장 빠듯한 달" 로 고르지 않는다. 같은 달 지금 그대로와의 차이를 말한다.
        assert "계획 시작 전 달을 고르지 마십시오" in prompt
        assert "같은 달 지금 그대로보다" in prompt


class TestPlanBasket:
    """계획 바구니 — 여러 계획을 함께 가정 계산 (Spec 2026-09-27-chat-plan-basket)."""

    def test_planner_adds_plans_with_items(self):
        from app.llm.prompts import TOOL_PLAN_SYSTEM

        assert "계획 바구니" in TOOL_PLAN_SYSTEM
        for phrase in ('"~도 같이"', '"~도 추가로"', '"그리고 ~도"'):
            assert phrase in TOOL_PLAN_SYSTEM
        assert "앞 계획들 + 새 계획을 items에 넣습니다" in TOOL_PLAN_SYSTEM
        # 예시: 앞 계획은 앞선 말의 값 그대로, 새 계획은 말하지 않은 금액 없이.
        assert '"아 장비 렌탈도 같이"' in TOOL_PLAN_SYSTEM
        assert '{"presetId":"hire-staff","amount":"1200000","startMonth":"2026-12"}' in TOOL_PLAN_SYSTEM
        assert '{"title":"장비 렌탈","flow":"MONTHLY_EXPENSE"}' in TOOL_PLAN_SYSTEM
        assert "최대 5개" in TOOL_PLAN_SYSTEM

    def test_planner_replaces_and_removes(self):
        from app.llm.prompts import TOOL_PLAN_SYSTEM

        for phrase in ('"~말고 ~로"', '"~대신 ~"', '"~를 ~로 바꿔서"'):
            assert phrase in TOOL_PLAN_SYSTEM
        assert "그 계획만 새 계획으로 바꾸고 나머지는 그대로 둡니다" in TOOL_PLAN_SYSTEM
        assert '"아니 직원 말고 알바로"' in TOOL_PLAN_SYSTEM
        for phrase in ('"~는 빼줘"', '"~빼고"'):
            assert phrase in TOOL_PLAN_SYSTEM
        assert "그 계획을 목록에서 뺍니다" in TOOL_PLAN_SYSTEM

    def test_planner_copies_only_said_values_and_keeps_explore_single(self):
        from app.llm.prompts import TOOL_PLAN_SYSTEM

        assert "앞선 사장님 말에 있는 값만" in TOOL_PLAN_SYSTEM
        assert "한 계획의 값을 다른 계획에 옮겨 적지 마십시오" in TOOL_PLAN_SYSTEM
        assert "계획 하나로만 부릅니다. items를 넣지 마십시오" in TOOL_PLAN_SYSTEM

    def test_narrative_speaks_of_plans_together_only_with_item_metrics(self):
        together = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "월 30만원",
            "metrics": TestWhatIf.WHAT_IF_METRICS + [
                {"code": "WHAT_IF_ITEM_1_AMOUNT", "label": "「직원 채용」 한 달 금액",
                 "value": 1_200_000, "unit": "KRW"},
                {"code": "WHAT_IF_ITEM_2_AMOUNT", "label": "「장비 렌탈」 한 달 금액",
                 "value": 300_000, "unit": "KRW"},
            ],
        })
        assert "계획 여러 개를 **함께** 한 결과" in together
        assert "금액을 더해 합계를 만들지 마십시오" in together

        single = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "12월에 알바 한 명 더 뽑으면?",
            "metrics": TestWhatIf.WHAT_IF_METRICS,
        })
        assert "계획 여러 개를" not in single


class TestPartialPeriodAndAreaComparison:
    """기간 라벨과 상권 비교 기준 (Spec 2026-09-26-ai-answer-polish 1·2)."""

    def test_day_labelled_sales_are_not_called_monthly(self):
        # 0926 리허설: "어제" 하루치 546,000원을 "2026-09 매출(POS 기준)" 로 말했다.
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "어제 매출 왜 줄었어?",
            "metrics": [{"code": "POS_SALES_2026_09", "label": "9월 25일 매출(POS 기준)",
                         "value": 546_000, "unit": "KRW"}],
            "today": "2026-09-26",
        })
        assert "9월 25일 매출(POS 기준): 546,000원" in prompt
        assert "한 달 매출이라고 말하지 말고 이름에 적힌 기간을 그대로 밝히십시오" in prompt

    def test_area_comparison_uses_only_the_ratio_month(self):
        # 0926 리허설: 9월 1~26일 입금액을 동네 한 달 평균과 비교해 "낮습니다" 라고 했다.
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "우리 가게 매출이 우리 동네 한식당 평균보다 높아?",
            "metrics": [
                {"code": "STORE_VS_AREA_AVG_RATIO",
                 "label": "2026년 8월 매출(POS 기준)의 상권 점포당 월평균 대비 비율",
                 "value": 61.3, "unit": "PERCENT"},
            ],
            "today": "2026-09-26",
        })
        assert "2026년 8월 매출(POS 기준)의 상권 점포당 월평균 대비 비율: 61.3%" in prompt
        assert "STORE_VS_AREA_AVG_RATIO 의 값과 그 이름에 적힌 달·기준으로만" in prompt
        assert "그 지표가 없으면 높다·낮다를 판단하지 마십시오" in prompt
        assert "상권 월평균과 견주지 마십시오" in prompt

class TestExploreTools:
    """최적 시작 달·한도 찾기 (Spec 2026-09-26-chat-explore-tools §A·§B)."""

    BEST_START_METRICS = [
        {"code": "BEST_START_BEST_MIN_BALANCE", "label": "가장 여유 있는 시작 달에 시작하면 (시작 달부터) 가장 낮은 월말 잔액",
         "value": 8_000_000, "unit": "KRW"},
        {"code": "BEST_START_RESERVE_BREACH_COUNT", "label": "최소 유지 잔액보다 낮아지는 시작 달 수",
         "value": 3, "unit": "COUNT"},
    ]
    LIMIT_METRICS = [
        {"code": "LIMIT_MAX_AMOUNT", "label": "최소 유지 잔액을 지키는 최대 한 달 금액",
         "value": 1_040_000, "unit": "KRW"},
        {"code": "LIMIT_STEP", "label": "찾은 금액의 단위", "value": 10_000, "unit": "KRW"},
    ]

    def test_planner_routes_start_month_and_limit_questions(self):
        from app.llm.prompts import TOOL_PLAN_SYSTEM

        assert "WHAT_IF_BEST_START" in TOOL_PLAN_SYSTEM
        assert "언제 하는 게 제일 좋아/안전해?" in TOOL_PLAN_SYSTEM
        assert "몇 월에(부터) 하는 게 나아?" in TOOL_PLAN_SYSTEM
        assert "WHAT_IF_LIMIT" in TOOL_PLAN_SYSTEM
        assert "얼마까지 늘려도 괜찮아?" in TOOL_PLAN_SYSTEM
        assert "최대 얼마까지 써도 돼?" in TOOL_PLAN_SYSTEM
        # 서버가 찾는 값은 AI 가 넣지 않는다.
        assert "startMonth는 넣지 않습니다" in TOOL_PLAN_SYSTEM
        assert "amount는 넣지 않습니다" in TOOL_PLAN_SYSTEM
        # 둘 다 말한 "~하면?" 은 기존 가정 계산으로 남는다.
        assert "시작 달과 금액을 다 말한 \"~하면?\"은 WHAT_IF_SIMULATE입니다" in TOOL_PLAN_SYSTEM

    def test_best_start_guide_compares_without_commanding(self):
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "인테리어 500만원 언제 하는 게 제일 안전해?",
            "metrics": self.BEST_START_METRICS,
        })
        assert "비교 결과로만 말하십시오" in prompt
        # Spec 2026-09-26-chat-accuracy-and-tone 5 — 둘째 문장 모양이 바뀌었다.
        assert "지금보다 ○○원 줄어요" in prompt
        assert "8,000,000원" in prompt
        assert "3건" in prompt
        # 단건 가정 계산 지시·한도 지시는 붙지 않는다.
        assert "'만약 ~하면?' 가정 계산" not in prompt
        assert "한도 찾기" not in prompt

    def test_limit_guide_only_with_limit_metrics(self):
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "월 인건비 얼마까지 늘려도 괜찮아?",
            "metrics": self.LIMIT_METRICS,
        })
        assert "한도 찾기" in prompt
        assert "0원 밑으로 내려가지 않는 기준" in prompt
        assert "1,040,000원" in prompt
        assert "시작 달마다 계산해" not in prompt

        plain = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "8월 매출은?",
            "metrics": METRICS,
        })
        assert "한도 찾기" not in plain
        assert "비교 결과로만" not in plain


class TestChatDemoPolish2:
    """시연 흐름 다듬기 2 (Spec 2026-09-26-chat-demo-polish-2 2·4·5·9)."""

    def test_best_start_compares_yearly_minimum(self):
        # 0926 14:40 리허설: 늘 마지막 달(2027년 8월)을 골랐다 — "시작 달부터 끝까지" 를 비교해서다.
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "인테리어 500만원, 언제 하는 게 제일 좋아?",
            "metrics": TestExploreTools.BEST_START_METRICS,
        })
        assert "1년 중 가장 적은 잔액" in prompt
        assert "'지금 그대로와 같아요'" in prompt
        assert "'언제 해도 1년 중 가장 적은 잔액은 같아요'" in prompt
        assert "이 달 이후 어느 달에 시작해도 같음" in prompt
        assert "'가장 좋아요'" in prompt  # 권하는 말 금지 목록

    def test_limit_guide_forbids_iso_dates_and_restating_opener(self):
        # 리허설: "인건비를 늘릴 수 있는 최대 금액과… 가장 빠듯한 달은 2027-08-01…"
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "월 인건비 얼마까지 늘려도 괜찮아?",
            "metrics": TestExploreTools.LIMIT_METRICS,
            "timepoints": [
                {"code": "LIMIT_MIN_MONTH_AT_LIMIT", "label": "그 금액이면 가장 빠듯한 달", "date": "2027-08-01"},
                {"code": "LIMIT_FIRST_SHORT_MONTH_OVER", "label": "한 단계 더 쓰면 처음 모자라는 달", "date": None},
            ],
        })
        assert "첫 문장은 바로 금액입니다" in prompt
        assert "질문을 되풀이하는 여는 말을 쓰지 마십시오" in prompt
        assert "'2027-08-01' 같은 표기는 쓰지 마십시오" in prompt
        # 월 단위 시점은 연·월로 보여 준다 — 모델이 ISO 날짜를 옮길 거리가 없다.
        assert "그 금액이면 가장 빠듯한 달: 2027년 8월 [LIMIT_MIN_MONTH_AT_LIMIT]" in prompt
        assert "빠듯한 달: 2027-08-01" not in prompt
        assert "처음 모자라는 달: 해당 없음" in prompt

    def test_other_timepoints_keep_iso_dates(self):
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "언제 가장 빠듯해?",
            "metrics": METRICS,
            "timepoints": [{"code": "PLAN_MIN_BALANCE_DATE", "label": "가장 낮은 날", "date": "2026-10-12"}],
        })
        assert "가장 낮은 날: 2026-10-12 [PLAN_MIN_BALANCE_DATE]" in prompt

    def test_planner_names_limit_card_from_owner_words(self):
        from app.llm.prompts import TOOL_PLAN_SYSTEM

        assert 'title="인건비 증가"' in TOOL_PLAN_SYSTEM
        assert "전혀 말하지 않았을 때만" in TOOL_PLAN_SYSTEM
        # 추천 질문 "…1년 뒤 잔액은 얼마야?" 의 1년을 기간으로 옮기지 않는다.
        assert '"1년 뒤"는 기간이 아닙니다' in TOOL_PLAN_SYSTEM

    def test_follow_ups_must_be_answerable(self):
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "8월 매출은?",
            "metrics": METRICS,
        })
        assert "답할 수 있는 질문만 쓰십시오" in prompt
        assert "공사 기간" in prompt

    def test_every_narrative_starts_with_the_answer(self):
        from app.llm.prompts import narrative_boundary

        for purpose in ("CHAT_ANSWER", "DIAGNOSTICS_SUMMARY", "RESULT_EXPLANATION", "CARD_IMPACT_SUMMARY"):
            assert "첫 문장이 곧 답입니다" in narrative_boundary(purpose)


class TestAreaInsights:
    """상권 순위·추세·2호점 (Spec 2026-09-27-chat-agent-and-area-insights)."""

    def test_planner_routes_each_area_question(self):
        from app.llm.prompts import TOOL_PLAN_SYSTEM

        # 순위·등수 → RANKING, 추세·흐름·우리 가게와 흐름 비교 → TREND, 2호점·확장·새 매장 → EXPANSION.
        assert "COMMERCIAL_AREA_RANKING" in TOOL_PLAN_SYSTEM
        assert "우리 동네 몇 등이야?" in TOOL_PLAN_SYSTEM
        assert "등수" in TOOL_PLAN_SYSTEM
        assert "COMMERCIAL_AREA_TREND" in TOOL_PLAN_SYSTEM
        assert "동네 시장이랑 우리 가게 추세 비교해줘" in TOOL_PLAN_SYSTEM
        assert "COMMERCIAL_AREA_EXPANSION" in TOOL_PLAN_SYSTEM
        assert "2호점 어디에 내면 좋아?" in TOOL_PLAN_SYSTEM
        assert "새 매장 어디에 낼까?" in TOOL_PLAN_SYSTEM
        # 단순 동네 평균은 기존 조회 그대로.
        assert "기존 COMMERCIAL_AREA_READ입니다" in TOOL_PLAN_SYSTEM
        assert "우리 동네 같은 업종 평균이랑 비교하면 어때?" in TOOL_PLAN_SYSTEM
        # 추세는 서버가 가게 매출을 함께 읽는다 — 금융 조회를 따로 고르지 않는다.
        assert "STORE_FINANCIAL_READ를 따로 고르지 마십시오" in TOOL_PLAN_SYSTEM

    @staticmethod
    def _prompt(code: str, label: str, value, unit: str) -> str:
        return narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "상권 질문",
            "metrics": [{"code": code, "label": label, "value": value, "unit": unit}],
            "today": "2026-09-27",
        })

    def test_rank_guide_by_prefix(self):
        prompt = self._prompt("AREA_RANK_POSITION", "강남구 한식음식점 22개 동 중 우리 동네(역삼1동) 순위(등)", 3, "COUNT")
        assert "몇 등인지입니다" in prompt
        assert "'○등'·'○개 동'으로 쓰고 '건'을 붙이지 마십시오" in prompt
        assert "'가장 높은'·'1위'는 AREA_RANK_TOP_PER_STORE 의 동에만" in prompt
        assert "첫 문장이 바로 답입니다" in prompt
        assert "'~예요/~어요' 말투" in prompt
        # 다른 상권 가이드는 섞이지 않는다.
        assert "2호점 후보 비교입니다" not in prompt
        assert "분기별 흐름 비교입니다" not in prompt

    def test_trend_guide_by_prefix(self):
        prompt = self._prompt("AREA_TREND_AREA_CHANGE", "역삼1동 한식음식점 점포당 월평균 매출이 2025년 2분기보다 "
                              "2026년 1분기에 늘어난 비율", 27.3, "PERCENT")
        assert "분기별 흐름 비교입니다" in prompt
        assert "'늘어난 비율'·'줄어든 비율'을 따르고, 값에 +/- 부호를 붙이지 마십시오" in prompt
        assert "두 변화율의 차이·배수를 계산하지 마십시오" in prompt
        assert "'가장' 같은 최상급을 쓰지 마십시오" in prompt
        assert ": 27.3% [AREA_TREND_AREA_CHANGE]" in prompt

    def test_expansion_guide_says_it_compares_only_sales_and_competition(self):
        prompt = self._prompt("AREA_EXPANSION_1_PER_STORE", "2호점 비교 1위 성동구 성수1가1동 한식음식점 점포당 월평균 매출",
                              50_000_000, "KRW")
        assert "2호점 후보 비교입니다" in prompt
        assert "매출과 경쟁 점포 수 두 가지만 비교한 순위라는 것을 한 문장으로 반드시 밝히십시오" in prompt
        assert "추천이 아니라 비교입니다" in prompt
        assert "'가장'은 1위 후보에만 쓰십시오" in prompt
        assert "50,000,000원 [AREA_EXPANSION_1_PER_STORE]" in prompt

    def test_plain_area_average_gets_no_insight_guide(self):
        # 기존 상권 조회 지표(AREA_AVG_MONTHLY_SALES·AREA_STORE_COUNT)는 인사이트 접두어가 아니다.
        prompt = narrative_user_message({
            "purpose": "CHAT_ANSWER",
            "question": "우리 동네 평균은?",
            "metrics": [
                {"code": "AREA_AVG_MONTHLY_SALES", "label": "역삼1동 한식음식점 점포당 월평균 매출",
                 "value": 31_000_000, "unit": "KRW"},
                {"code": "AREA_STORE_COUNT", "label": "역삼1동 한식음식점 점포 수", "value": 120, "unit": "COUNT"},
            ],
        })
        assert "몇 등인지입니다" not in prompt
        assert "분기별 흐름 비교입니다" not in prompt
        assert "2호점 후보 비교입니다" not in prompt

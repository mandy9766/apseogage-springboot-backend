"""`AI-I01`~`AI-I06` 요청·응답 모델 (`docs/api-spec/internal/ai.md`).

**`SafeContext` 밖의 것을 받을 필드를 두지 않는다** (`NFR-034`, `FR-AI-019`).
원문 거래·계좌번호·거래 상대방 실명을 담을 자리가 없으면 실수로 받을 수도 없다.
"""

from __future__ import annotations

from decimal import Decimal
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator

MetricUnit = Literal["KRW", "PERCENT", "COUNT", "DAYS"]

Purpose = Literal[
    "DIAGNOSTICS_SUMMARY",
    # 요약 리포트 탭의 최근 1년 요약 (OQ-065). 검증은 DIAGNOSTICS_SUMMARY 와 같다.
    "DIAGNOSTICS_YEAR_SUMMARY",
    "CHAT_ANSWER",
    # 근거 데이터 없이 답하는 두 용도 (S15P21A308-453). 숫자를 쓰지 않는 것이
    # 이 종류의 정의다 — 소비자가 숫자·날짜가 있으면 폐기한다.
    "CHAT_SMALL_TALK",
    "CHAT_CAPABILITY",
    "RESULT_EXPLANATION",
    "ANOMALY_EXPLANATION",
    "SETTLEMENT_ASSUMPTION_REVIEW",
    "CARD_IMPACT_SUMMARY",
    "PLAN_TRADEOFF",
]


class Strict(BaseModel):
    """모르는 필드를 거절한다.

    소비자가 규약 밖의 값을 보내면 조용히 무시되는 대신 `400` 이 난다 —
    특히 원문 거래 같은 것을 실수로 실어 보내는 것을 막는다.
    """

    model_config = ConfigDict(extra="forbid")


class Period(Strict):
    from_: str = Field(alias="from")
    to: str

    model_config = ConfigDict(extra="forbid", populate_by_name=True)


class Metric(Strict):
    """인용 가능한 확정 수치. **이 밖의 숫자를 쓰면 소비자가 폐기한다.**"""

    code: str
    label: str

    #: `float` 이 아니다. 소유 서비스가 `BigDecimal` 로 보낸 값을 자르지 않는다.
    #:
    #: 애노테이션만으로는 부족하다 — 라우터(`DecimalJsonRoute`)가 JSON 파서 단계에서
    #: `Decimal` 로 읽어야 한다. 잘린 값을 프롬프트에 보여주면 모델이 그대로 인용해도
    #: 소유 서비스의 교차검증에서 어긋나 요약이 폐기된다 (`FR-AI-010`).
    value: Decimal
    unit: MetricUnit = "KRW"
    period: Period | None = None


class Coverage(Strict):
    unclassifiedTransactionCount: int = 0
    unmatchedSettlementCount: int = 0


# ─────────────────────────────────────────────────────────────
# AI-I02 문장 생성
# ─────────────────────────────────────────────────────────────


class SettlementReview(Strict):
    """BE-008: 계산된 추정과 사용자 승인 상태는 서로 다르다. 원본 거래는 받지 않는다."""

    estimateStatus: Literal["ESTIMATED"]
    decisionStatus: Literal["NONE", "CONFIRMED", "MODIFIED", "DEFERRED"]
    dayBasis: Literal["CALENDAR_DAYS"]
    isMock: bool


class CardEffect(Strict):
    """AI-002: 사용자가 저장 전에 입력한 효과 하나.

    **금액·비율 자체를 담지 않는다.** 숫자는 `metrics` 로만 온다 — 같은 값이 두 곳에
    있으면 모델이 어느 쪽을 인용해도 되는 것이 되고, 소비자가 대조하는 것은 `metrics`
    하나뿐이라 다른 쪽을 베낀 문장이 폐기된다. 여기에는 **뜻**만 담는다.

    `metricCode` 가 두 곳을 잇는다. 효과의 뜻과 그 효과의 숫자를 모델이 짝지을 수 있어야
    "운영비가 10% 오른다" 를 쓸 수 있다.
    """

    metricCode: str
    role: Literal["DIRECT", "BUTTERFLY"]

    #: 프리셋 Schema 의 효과 유형.
    #:
    #: **열린 집합이라 값을 열거하지 않지만 형식은 닫는다.** 이 값은 사용자 입력에서
    #: 오고 프롬프트 라벨 조회 실패 시 로그에 남는다 — 자유 텍스트면 한국어 지시문을
    #: 심을 수 있다. Simulation 이 같은 정규식을 걸지만 그건 **다른 서비스의 제약**이고,
    #: 이 모듈의 원칙은 "담을 자리를 두지 않으면 잊을 수가 없다" 다 (`NFR-034`).
    effectType: str = Field(pattern=r"^[A-Z][A-Z0-9_]{0,49}$")

    direction: Literal["INCREASE", "DECREASE"]

    #: 값의 단위. **값 자체가 아니라 뜻이다.**
    #:
    #: `RATE`(비율)와 `RATE_POINT`(퍼센트포인트)는 소비자 쪽에서 같은 `PERCENT` 지표가
    #: 된다. 이 필드가 없으면 "원가율 2%p 인상"을 "2% 인상"으로 쓰게 되고, 공유 추출기가
    #: `%` 와 `%p` 를 같은 패턴으로 잡아 교차검증도 그 차이를 못 본다 (`FR-AI-010`).
    valueUnit: Literal["KRW", "RATE", "RATE_POINT", "DAY"]

    valueOperation: Literal["DELTA", "REPLACE"]

    #: 비율의 분모. 효과 공통 계약이 열거한 정의역 그대로다.
    #:
    #: 열거로 닫으면 프롬프트의 분모 라벨 조회가 실패할 수 없다 — 그게 제약이 여기
    #: 있어야 한다는 신호다.
    rateBasis: (
        Literal["BASELINE_REVENUE", "BASELINE_OPERATING_EXPENSE", "BASELINE_COST_ITEM"] | None
    ) = None

    recurrence: Literal["NONE", "WEEKLY", "MONTHLY"]


class CardImpact(Strict):
    """AI-002: 아직 저장하지 않은 카드의 입력 문맥 (`CARD-09`, `FR-SCN-022`).

    카드 제목은 사용자가 쓴 자유 텍스트라 프롬프트에서 마스킹을 거친다.
    계좌·거래·상대방 실명을 담을 필드는 두지 않는다 (`NFR-034`).
    """

    title: str
    effects: list[CardEffect] = Field(min_length=1)
    scheduleMode: Literal["USER_SELECTED", "AUTO_PLACED"]
    executionMonths: list[str] = Field(default_factory=list)
    allowedMonths: list[str] = Field(default_factory=list)



class Timepoint(Strict):
    """확정 시점 하나.

    `date` 가 `None` 인 것은 결함이 아니라 "해당 없음" 이다 — 자금 부족이
    발생하지 않는 계획이 그렇다. 그 사실도 답변에 쓸 수 있으므로 함께 받는다.
    """

    code: str
    label: str
    date: str | None = None


class NarrativeRequest(Strict):
    purpose: Purpose
    question: str | None = None
    #: 대화 용도(CHAT_SMALL_TALK·CHAT_CAPABILITY)는 인용할 수치가 없다.
    #: 나머지 용도는 여전히 최소 하나를 요구한다 — 아래 검증자가 강제한다.
    metrics: list[Metric] = Field(default_factory=list)
    coverage: Coverage | None = None
    sources: list[Literal["PLAN", "STORE", "EXTERNAL"]] = Field(default_factory=list)
    settlementReview: SettlementReview | None = None
    cardImpact: CardImpact | None = None
    #: 직전 사용자 질문들 (S15P21A308-454).
    #:
    #: **도우미의 답변은 담지 않는다.** 이전 턴의 숫자가 재인용되면 그 숫자는 이번
    #: 요청의 metrics 에 없어 답변 전체가 폐기된다 — 그래서 history 전체를 넘기지
    #: 않는다. 사용자 질문만으로도 "그게 몇월인데" 의 '그게' 가 무엇인지 알 수 있고,
    #: 질문에는 인용할 숫자가 없다.
    priorQuestions: list[str] = Field(default_factory=list)
    #: 인용 가능한 확정 시점 (S15P21A308-454). 이것을 받지 않으면 모델이 날짜를
    #: 말할 방법이 없는데, 소비 서비스는 문장의 날짜를 이 목록과 대조해 폐기한다.
    timepoints: list[Timepoint] = Field(default_factory=list)
    #: 대화 용도 전용 — 잡담 종류. 종류마다 답해야 하는 것이 다르다.
    intent: str | None = None
    #: 대화 용도 전용 — 지금 답할 수 있는 것과 없는 것, 추천 질문.
    #: 서버가 capabilities[] 로 만든 사실이다. 모델이 지어내면 안 된다.
    answerable: list[str] = Field(default_factory=list)
    unavailable: list[str] = Field(default_factory=list)
    suggestedQuestions: list[str] = Field(default_factory=list)

    @model_validator(mode="after")
    def _metrics_required_unless_conversational(self) -> "NarrativeRequest":
        """수치 없는 요약이 조용히 통과하지 않게 한다.

        예전에는 `min_length=1` 이 이 일을 했는데, 대화 용도가 생기면서 필드
        수준에서는 강제할 수 없게 됐다. 용도별로 나눠 같은 보호를 유지한다.
        """
        conversational = self.purpose in ("CHAT_SMALL_TALK", "CHAT_CAPABILITY")
        if not conversational and not self.metrics:
            raise ValueError("이 용도는 인용할 수치가 최소 하나 있어야 한다")
        if conversational and self.metrics:
            # 대화 답변에 수치를 실으면 모델이 그것을 문장에 쓴다. 숫자를 쓰지
            # 않는다는 이 종류의 정의가 무너진다.
            raise ValueError("대화 용도에는 수치를 싣지 않는다")
        return self

    @model_validator(mode="after")
    def _settlement_context_matches_purpose(self) -> "NarrativeRequest":
        if (self.purpose == "SETTLEMENT_ASSUMPTION_REVIEW") != (self.settlementReview is not None):
            raise ValueError("정산 설명 용도와 정산 상태 문맥은 함께 지정해야 한다")
        return self

    @model_validator(mode="after")
    def _card_context_matches_purpose(self) -> "NarrativeRequest":
        """용도와 문맥을 함께 요구한다.

        문맥 없이 `CARD_IMPACT_SUMMARY` 를 받으면 모델이 설명할 대상을 `metrics` 의
        지표 이름에서 추측하게 된다. 그 추측은 숫자가 아니라 **뜻**이라 교차검증이
        잡지 못한다 — 틀린 설명이 조용히 통과한다.
        """
        if (self.purpose == "CARD_IMPACT_SUMMARY") != (self.cardImpact is not None):
            raise ValueError("카드 영향 요약 용도와 카드 문맥은 함께 지정해야 한다")
        return self


class NarrativeResponse(Strict):
    """문장 생성 결과.

    `headline` + `body` 는 **순서만 있는** 문단이다. 소비자가 통째로 표시하는
    진단 요약·챗봇에는 그것으로 충분하다.

    `sections` 는 **이름 붙은** 문단이다. `AI-06`(시뮬레이션 결과 설명)처럼 소비자가
    문단을 각각 다른 자리에 넣어야 하는 계약에서 쓴다. 순서로 맞추면 모델이 문단
    개수를 바꿨을 때 **엉뚱한 자리에 들어가는데도 교차검증은 통과한다** — 숫자는
    맞으니까. 조용히 틀리는 종류라 이름을 붙인다.

    `headline` 에 기본값을 준 이유: `RESULT_EXPLANATION` 스키마는 `sections` 만
    요구하므로 이 필드가 오지 않는다.
    """

    headline: str = ""
    body: list[str] = Field(default_factory=list)
    limitations: list[str] = Field(default_factory=list)
    followUpQuestions: list[str] = Field(default_factory=list)
    sections: dict[str, str] = Field(default_factory=dict)
    #: `PLAN_TRADEOFF`(`AI-005`) 전용 — 사용자가 실제로 해야 할 일.
    #:
    #: `sections` 안이 아니라 최상위에 둔다. `sections` 는 `dict[str, str]` 이고
    #: 문단 하나가 문자열 하나라는 것이 그 타입의 뜻이다 — 거기에 배열을 넣으려면
    #: 값 타입을 느슨하게 풀어야 하고, 그러면 `AI-06` 의 세 문단도 같이 풀린다.
    #:
    #: `body` 에 담지 않는 이유: `body` 는 "상황 설명 문단"이고 이쪽은 "할 일"이다.
    #: 같은 칸에 담으면 소비자가 설명과 행동을 구분할 수 없다.
    actions: list[str] = Field(default_factory=list)

    @model_validator(mode="after")
    def _requires_headline_or_sections(self) -> "NarrativeResponse":
        """둘 중 하나는 **와야** 한다.

        `headline` 에 기본값을 준 탓에 "필수 키가 통째로 빠진 응답"이 조용히
        통과할 뻔했다 — `{"body": ["x"]}` 가 그렇다. 기본값은 `sections` 만
        요구하는 `RESULT_EXPLANATION` 을 위한 것이지, 키를 빼도 된다는 뜻이 아니다.

        `model_fields_set` 으로 **주어졌는지**를 본다. 빈 문자열로 온 것과
        아예 안 온 것은 다르다 — 전자는 모델이 비운 것이고 `is_blank()` 가 잡는다.
        """
        if "headline" not in self.model_fields_set and not self.sections:
            raise ValueError("headline 또는 sections 중 하나는 있어야 한다")
        return self

    def is_blank(self) -> bool:
        """스키마는 지켰지만 내용이 없는가.

        안전 필터가 응답을 비우거나 구조화 출력이 빈 문자열로 채워지는 경우가 있다.
        통과시키면 빈 문장이 소비자에게 `VERIFIED` 로 나간다.
        """
        return not (
            self.headline.strip()
            or any(b.strip() for b in self.body)
            or any(v.strip() for v in self.sections.values())
        )


# ─────────────────────────────────────────────────────────────
# AI-I01 Tool 선택 제안
# ─────────────────────────────────────────────────────────────


class ToolParameterSpec(Strict):
    name: str
    type: str = "string"
    required: bool = False


class AvailableTool(Strict):
    code: str
    description: str = ""
    parameters: list[ToolParameterSpec] = Field(default_factory=list)


class HistoryTurn(Strict):
    role: Literal["USER", "ASSISTANT"]
    content: str


class ToolPlanRequest(Strict):
    question: str

    # 요청 기준일 (`YYYY-MM-DD`, KST). **모델은 오늘이 언제인지 모른다.**
    # 없으면 학습 시점의 연도를 찍어 엉뚱한 기간을 조회한다.
    asOf: str

    # 화면 세션의 이전 대화. **서버에 저장하지 않는다** (`FR-AI-021`, `OQ-011`).
    history: list[HistoryTurn] = Field(default_factory=list, max_length=10)

    # 요청마다 소비자가 넣는다. AI Service 는 Tool 목록을 갖지 않는다 —
    # 갖고 있으면 Allowlist 가 두 곳에 생기고 어긋난다.
    availableTools: list[AvailableTool] = Field(min_length=1)


class NameValue(Strict):
    name: str
    value: str


class ToolCallSuggestion(Strict):
    code: str
    parameters: list[NameValue] = Field(default_factory=list)
    reason: str = ""


class ToolPlanResponse(Strict):
    toolCalls: list[ToolCallSuggestion] = Field(default_factory=list)
    answerableWithoutTools: bool = False
    outOfScope: bool = False
    #: 답변의 종류 (S15P21A308-453). 모르는 값이 오면 DATA 로 떨어뜨린다 —
    #: 애매할 때 데이터 답변으로 기울이는 것이 안전하다.
    #: 값이 늘어날 수 있으므로 Literal 로 고정하지 않는다. 고정했다가 프롬프트만
    #: 넓혔을 때 tool-plan 전체가 422 가 됐고, 질문 종류와 상관없이 답변이 사라졌다
    #: (S15P21A308-454). 모르는 값은 소비 서비스가 DATA 로 떨어뜨린다.
    intent: str = "DATA"


# ─────────────────────────────────────────────────────────────
# AI-I03 구조화 변환
# ─────────────────────────────────────────────────────────────


class StructureRequest(Strict):
    target: Literal["SEARCH_POLICY", "CONSTRAINT", "NEXT_MOVE"]
    text: str | None = None
    currentState: list[NameValue] = Field(default_factory=list)

    # 허용 범위는 Backend 가 정한다 (제1원칙, `NFR-013`).
    bounds: list[NameValue] = Field(min_length=1)


class StructureResponse(Strict):
    structured: list[NameValue] = Field(default_factory=list)
    exhausted: bool = False
    confidence: float = 0.0


class ErrorResponse(Strict):
    """공개 API 와 같은 형태 (`common.md` §8·§13.4)."""

    code: str
    message: str


# ─────────────────────────────────────────────────────────────
# AI-I06 거래 분류 제안
# ─────────────────────────────────────────────────────────────

RecurringCategory = Literal[
    "RENT", "PAYROLL", "LOAN", "LEASE", "UTILITY", "SUBSCRIPTION", "SUPPLY",
    "OTHER", "UNCLASSIFIED",
]


CLASSIFICATION_SAFE_KEYWORDS = frozenset({
    "임대", "월세", "관리비", "급여", "임금", "월급", "인건비", "대출", "원리금", "상환",
    "리스", "렌탈", "전기요금", "수도", "가스", "통신", "인터넷", "구독", "정기결제",
    "멤버십", "월 이용료", "이용료", "식자재", "발주", "원재료", "도매",
})


class TransactionClassificationRequest(Strict):
    """Financial의 범위 검증을 거친 거래처·적요 분류 근거."""

    direction: Literal["IN", "OUT"]
    frequency: Literal["WEEKLY", "MONTHLY", "BUSINESS_DAY", "IRREGULAR"]
    occurrenceCountBand: Literal["TWO", "THREE_OR_MORE", "MANY"]
    amountPattern: Literal["STABLE", "VARIABLE", "MIXED", "UNKNOWN"]
    merchantDescriptor: str = Field(default="", max_length=500)
    memoKeywords: list[str] = Field(default_factory=list, max_length=8)
    alternativeCategories: list[RecurringCategory] = Field(default_factory=list, max_length=8)
    allowedCategories: list[RecurringCategory] = Field(min_length=1, max_length=8)

    @model_validator(mode="after")
    def _allowed_categories_are_supported(self) -> "TransactionClassificationRequest":
        forbidden = {"OTHER", "UNCLASSIFIED"}
        if forbidden.intersection(self.allowedCategories):
            raise ValueError("allowedCategories에는 자동 분류 가능한 값만 허용한다")
        if len(set(self.allowedCategories)) != len(self.allowedCategories):
            raise ValueError("allowedCategories는 중복될 수 없다")
        if forbidden.intersection(self.alternativeCategories) or \
                len(set(self.alternativeCategories)) != len(self.alternativeCategories):
            raise ValueError("alternativeCategories에는 중복 없는 분류 후보만 허용한다")
        if any(len(keyword) > 500 for keyword in self.memoKeywords):
            raise ValueError("memoKeywords 항목은 500자를 넘을 수 없다")
        if not self.merchantDescriptor.strip() and not any(v.strip() for v in self.memoKeywords) \
                and not self.alternativeCategories:
            raise ValueError("분류할 의미 특징이 하나 이상 필요하다")
        return self


class TransactionClassificationResponse(Strict):
    category: RecurringCategory
    confidence: float = Field(strict=True, ge=0.0, le=1.0)
    reason: str = Field(min_length=1, max_length=500)

    @field_validator("reason")
    @classmethod
    def _reason_is_not_blank(cls, value: str) -> str:
        value = value.strip()
        if not value:
            raise ValueError("reason은 공백일 수 없다")
        return value


# ─────────────────────────────────────────────────────────────
# AI-I04 탐색공간 축소 (Spec 2026-09-14-ai003-track-b-search-reduction)
# ─────────────────────────────────────────────────────────────


class SearchReductionMonth(Strict):
    """(카드, 허용월) 하나. `score`는 소비자가 계산한 0~100 정규화 값이다 —

    원 단위 금액이 아니다 (`NFR-034`).
    """

    month: str = Field(
        description="이 카드를 둘 수 있는 후보 월. YYYY-MM 형식이다.",
        examples=["2026-11"],
    )
    score: int = Field(
        ge=0,
        le=100,
        description=(
            "이 월이 얼마나 유망한지. Simulation 이 계산해 0~100 으로 정규화한 값이다. "
            "원 단위 금액을 그대로 보내지 않는다 — 외부 LLM 에 금융 원본을 넘기지 않기 위해서다 (NFR-034)."
        ),
        examples=[72],
    )


class SearchReductionCard(Strict):
    cardId: str = Field(
        description="카드 공개 식별자. 응답의 reducedCards 가 같은 값을 돌려준다.",
        examples=["card_01JG2M7XKPZ9WY2RTBCDEF"],
    )
    locked: bool = Field(
        default=False,
        description="잠긴 카드인지. true 면 이 카드의 월은 줄이지 않는다 — 사용자가 직접 확정한 일정이기 때문이다.",
    )
    months: list[SearchReductionMonth] = Field(
        min_length=1,
        description="이 카드의 후보 월과 점수. 최소 1개가 있어야 한다.",
    )


class SearchReductionRequest(Strict):
    currentN: int = Field(
        gt=0,
        description=(
            "현재 탐색공간 크기. **참고값이다** — 서버는 이 값을 쓰지 않고 cards 로 직접 곱해 다시 센다. "
            "받은 숫자와 실제 데이터가 어긋나면 실제 데이터가 정본이다 (FR-AI-010)."
        ),
        examples=[4096],
    )
    targetN: int = Field(
        gt=0,
        description=(
            "여기까지 줄여달라는 목표 크기. **소비자(Simulation)가 정한다** — AI 가 정하지 않는다 "
            "(제1원칙, NFR-013)."
        ),
        examples=[256],
    )
    floorN: int = Field(
        gt=0,
        description=(
            "다양성 하한. 이 밑으로는 줄이지 않는다 — 너무 좁히면 남은 후보가 서로 비슷해져 "
            "고를 것이 없어진다."
        ),
        examples=[64],
    )
    operatingPolicy: Literal["KEEP_RESERVE", "MAX_REVENUE"] = Field(
        description="무엇을 우선할지. KEEP_RESERVE 는 여유 자금을 지키는 쪽, MAX_REVENUE 는 매출을 키우는 쪽.",
        examples=["KEEP_RESERVE"],
    )
    cards: list[SearchReductionCard] = Field(
        min_length=1,
        description="줄일 대상 카드와 그 후보 월. 탐색공간 크기는 카드별 월 개수의 곱이다.",
    )
    maxRounds: int = Field(
        default=3,
        ge=1,
        le=3,
        description=(
            "축소 라운드 상한. 기본값 3 이고 하드 상한도 3 이다 — 더 큰 값을 보내도 서버가 3 으로 자른다."
        ),
        examples=[3],
    )


class ReducedCard(Strict):
    """축소 후 남은 카드별 허용월. `months`는 원본의 부분집합이어야 한다."""

    cardId: str = Field(
        description="요청에 담겨 온 것과 같은 카드 식별자.",
        examples=["card_01JG2M7XKPZ9WY2RTBCDEF"],
    )
    months: list[str] = Field(
        min_length=1,
        description=(
            "줄이고 남은 월. 요청에 준 months 의 부분집합이어야 하며, 서버가 그것을 검증한다 — "
            "모델이 없던 월을 지어내면 그 라운드를 버린다."
        ),
        examples=[["2026-10", "2026-11"]],
    )


#: `PROVIDER_ERROR`는 제공자 장애(429·503·스키마 오류)로 루프가 끊겼고 **그때까지 줄인
#: 결과는 유효할 때** 쓴다. `BUDGET_EXHAUSTED`(20초 예산 소진)와 나누는 이유는 원인이
#: 다르기 때문이다 — 전자는 AI 제공자, 후자는 예산 설정이다.
StopReason = Literal[
    "TARGET_REACHED", "FLOOR_REACHED", "LOW_YIELD", "MAX_ROUNDS",
    "BUDGET_EXHAUSTED", "PROVIDER_ERROR",
]


class SearchReductionResponse(Strict):
    """`resultN`·`rounds`·`stopReason`·`targetReached`는 전부 `app.reduction`의

    결정론적 함수가 채운다 — LLM이 이 값들을 직접 채우지 않는다 (`FR-AI-010`).
    """

    reducedCards: list[ReducedCard] = Field(
        default_factory=list,
        description="줄이고 남은 카드별 허용월. 이걸 그대로 Track B 탐색에 넣는다.",
    )
    resultN: int = Field(
        description="줄인 뒤의 탐색공간 크기. reducedCards 로 서버가 직접 세어 채운다.",
        examples=[192],
    )
    rounds: int = Field(
        description="실제로 돈 축소 라운드 수.",
        examples=[2],
    )
    stopReason: StopReason = Field(
        description=(
            "왜 멈췄는지. "
            "TARGET_REACHED(목표 도달) · FLOOR_REACHED(하한 도달) · LOW_YIELD(더 줄여도 소득이 없음) · "
            "MAX_ROUNDS(라운드 소진) · BUDGET_EXHAUSTED(20초 예산 소진) · "
            "PROVIDER_ERROR(AI 제공자 장애로 끊겼으나 그때까지 결과는 유효). "
            "마지막 둘을 나누는 이유는 원인이 다르기 때문이다 — 하나는 제공자, 하나는 예산 설정이다."
        ),
        examples=["TARGET_REACHED"],
    )
    targetReached: bool = Field(
        description=(
            "targetN 이하까지 줄였는지. false 여도 실패가 아니다 — 남은 공간으로 탐색하면 "
            "resultState 가 BEST_IN_REDUCED 가 된다."
        ),
        examples=[True],
    )


# ─────────────────────────────────────────────────────────────
# AI-I05 정성 추천 생성 (CARD-10)
# ─────────────────────────────────────────────────────────────

#: 이 구현이 추천할 수 있는 효과 유형.
#:
#: **계약의 확장 가능성과 현재 구현의 지원 범위는 다르다.** 효과 공통 계약
#: (`docs/api-spec/card-effect.md`)은 "…등 프리셋 Schema의 유형"으로 열려 있지만,
#: `CARD-10`의 추천은 사용자가 고르면 **효과 입력 폼으로 이어진다.** 폼을 열 수 없는
#: 유형을 추천하면 고른 순간 막힌다.
#:
#: 그래서 프론트 `entities/scenario-card/model.ts` 의 `EffectType` 과 같은 집합으로
#: 닫는다. 목록이 늘면 스키마·프론트·소비자 검증기를 함께 고치는 것이 지원 범위 확장이다.
SupportedEffectType = Literal[
    "ONE_TIME_EXPENSE",
    "RECURRING_EXPENSE",
    "ONE_TIME_INCOME",
    "RECURRING_INCOME",
    "REVENUE_RATE_CHANGE",
    "EXPENSE_RATE_CHANGE",
    "SETTLEMENT_DELAY",
]

RateBasis = Literal["BASELINE_REVENUE", "BASELINE_OPERATING_EXPENSE", "BASELINE_COST_ITEM"]


class RecommendationEffect(Strict):
    """확인된 직접 효과 하나. **뜻만 담는다.**

    값·기간을 담을 필드가 없다 — `CARD-10` 의 추천은 숫자를 만들면 안 되고,
    모델에게 인용할 수치를 주는 것 자체가 그 실패를 부른다.
    """

    effectType: SupportedEffectType
    direction: Literal["INCREASE", "DECREASE"]
    rateBasis: RateBasis | None = None


class RecommendationCard(Strict):
    """추천 대상 카드 문맥."""

    #: 프리셋의 한국어 라벨. 소비자가 조회해 채운다.
    presetLabel: str | None = None

    #: 사용자 정의 카드명. 자유 텍스트라 프롬프트에서 마스킹을 거친다 (`NFR-034`).
    customTitle: str | None = None

    directEffects: list[RecommendationEffect] = Field(default_factory=list)


class RecommendationRequest(Strict):
    """`AI-I05` 요청.

    **숫자를 담을 필드가 없다.** 금액·비율·기간·건수·날짜 어느 것도 받지 않는다 —
    모델에게 인용할 수치를 주지 않는 것이 이 계약의 전제다 (`FR-AI-010`).
    """

    card: RecommendationCard

    #: Twin 에서 뽑은 **숫자 없는 관찰 라벨.** 미연동이면 빈 배열이다.
    twinFacts: list[str] = Field(default_factory=list)

    #: AI 가 **고를 수 있는** 출처 키. 만들 수는 없다.
    allowedSourceKeys: list[str] = Field(min_length=1)

    @model_validator(mode="after")
    def _card_needs_a_name(self) -> "RecommendationRequest":
        """프리셋 라벨과 사용자 정의 카드명 중 하나는 있어야 한다.

        둘 다 없으면 모델이 무엇에 대한 추천인지 알 수 없어 일반론을 지어낸다.
        """
        if not self.card.presetLabel and not self.card.customTitle:
            raise ValueError("presetLabel 또는 customTitle 중 하나는 있어야 한다")
        return self


class Suggestion(Strict):
    """정성 추천 하나.

    **숫자 필드가 없다.** 담을 자리가 없으면 모델이 거기 숫자를 넣을 수 없다 —
    마스킹으로 거르는 대신 타입으로 막는다. 자유 텍스트에 섞여 들어오는 숫자는
    소비자가 폐기한다.

    `suggestionId`·`referenceId`·`label`·`asOf` 도 없다. 식별자와 출처 메타데이터를
    모델이 만들면 없는 자료를 지어낸다 — 소비자가 채운다 (`BR-042`).
    """

    title: str
    reason: str
    effectType: SupportedEffectType
    direction: Literal["INCREASE", "DECREASE"]
    rateBasis: RateBasis | None = None

    #: `allowedSourceKeys` 중 **고른** 값. 소비자가 목록 밖이면 전체를 폐기한다.
    sourceKey: str

    limitations: list[str] = Field(default_factory=list)


class RecommendationResponse(Strict):
    """`AI-I05` 응답. **검증되지 않은 초안이다.**

    숫자 부재·지원 유형·출처 키·안전정책은 소비자가 판정한다. AI 가 자기 응답을
    스스로 통과시킬 수 없어야 한다.
    """

    suggestions: list[Suggestion] = Field(default_factory=list)

    def is_blank(self) -> bool:
        """스키마는 지켰지만 내용이 없는가.

        빈 추천을 `200` 으로 돌려주면 소비자가 정상으로 오인한다.
        """
        return not self.suggestions


GeneralCategory = Literal[
    "SALES", "MATERIAL_COST", "PAYROLL", "FIXED_OPEX", "VARIABLE_OPEX", "FACILITY",
    "FINANCE_COST", "DEBT_PRINCIPAL", "FINANCE_INCOME",
    "TAX_ETC", "INTERNAL_TRANSFER", "OWNER_INJECTION", "OWNER_WITHDRAWAL", "UNKNOWN",
]
GENERAL_CLASSIFICATION_KEYWORDS = CLASSIFICATION_SAFE_KEYWORDS | frozenset({
    "매출", "카드매출", "광고비", "수수료", "이자", "세금", "부가세", "장비", "기계",
    "내부이체", "사업주입금", "사업주출금",
    # 2026-09-21 실측 추가. 운영 적요에 쓰이는데 목록에 없어 AI 호출조차 못 하던 말들이다
    # (카드정산 입금 51건 · 배달정산 입금 23건 · 공과금 12 · 고정비 12 · 대출원금 12).
    # 전부 일반 회계 용어이고 거래처 실명이 아니라 Safe Context 원칙을 깨지 않는다.
    "정산", "카드정산", "배달정산", "공과금", "고정비", "원금", "설비", "인테리어",
})


class GeneralClassificationRequest(Strict):
    direction: Literal["IN", "OUT"]
    memoKeywords: list[str] = Field(min_length=1, max_length=8)

    @model_validator(mode="after")
    def bounded_evidence(self) -> "GeneralClassificationRequest":
        if any(not k.strip() or len(k) > 500 for k in self.memoKeywords):
            raise ValueError("거래 근거는 비어 있지 않은 500자 이내 문자열이어야 합니다")
        return self


class GeneralClassificationResponse(Strict):
    category: GeneralCategory
    confidence: float = Field(strict=True, ge=0.0, le=1.0)
    reason: str = Field(min_length=1, max_length=500)

    @field_validator("reason")
    @classmethod
    def nonblank_reason(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("분류 근거가 필요합니다")
        return value.strip()

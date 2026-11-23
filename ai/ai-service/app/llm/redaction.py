"""외부 LLM 으로 나가기 전 자유 텍스트에서 민감정보를 지운다.

`NFR-034` · `NFR-006` · `FR-AI-019`. `S15P21A308-341` 2차.

**여기서 막는 이유.** 모든 외부 호출이 이 모듈을 지난다 — 단일 관문이다.
소비자(Java)는 클라이언트가 3개(`AiServiceAnswerPlanner`·`AiServiceAnswerNarrator`·
`AiServiceSummaryGenerator`)이고 두 서비스에 복제돼 있어 동기화 지점이 늘어난다.
그리고 실제 위험 경계는 외부 제공자다 — AI Service 는 private 네트워크 안이고
공개 포트가 없다.

**타입만으로는 막히지 않는다.** `schemas.py` 의 `extra="forbid"` 는 *모르는 필드*를
막지만, `question` 과 `history[].content` 는 **선언된 자유 문자열**이다. 계약에
계좌번호 필드가 없다는 사실이 사용자가 질문에 계좌번호를 쓰지 않는다는 뜻은 아니다.

.. warning::
   **이것은 부분 방어다.** 정규식이 모든 개인정보를 검출한다고 주장하지 않는다.
   형태가 정해진 것(이메일·전화·주민번호·토큰)과 문맥이 분명한 것(계좌)만 잡는다.
   이름·주소처럼 형태가 없는 것은 잡지 못한다. 근본 방어는 Safe Context 설계 —
   구조화된 수치만 보내는 것 — 이고 이 모듈은 자유 텍스트 경로의 보조 장치다.
"""

from __future__ import annotations

import re

#: 전부 가릴 때. `MaskingRules.secret()` (financial) 과 같은 표기.
MASK = "****"

#: 처리 상한. 이보다 긴 입력은 정규식을 돌리지 않고 잘라 낸다 —
#: `ChatQuestion.truncate` 가 이미 자르지만 여기서도 방어한다.
MAX_LENGTH = 4_000


# ─────────────────────────────────────────────────────────────
# 보존해야 하는 것 — 지우면 답변이 깨진다
#
# 금액·기간·비율·metric code 는 **교차검증(FR-AI-010)의 기준값**이다.
# 이것을 훼손하면 모델이 맞게 말한 문장이 폐기된다.
#
#   1,240,000원   -800000   2026-09-10   2026-09   25.5%   SALES_2026_08   3건
#
# 아래 규칙들은 이 형태를 건드리지 않도록 좁게 썼다.
# ─────────────────────────────────────────────────────────────


def _rule(pattern: str, flags: int = 0) -> re.Pattern[str]:
    return re.compile(pattern, flags)


#: 이메일. 로컬파트 한 글자와 서브도메인까지 잡는다.
_EMAIL = _rule(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b")

#: 주민등록번호 `YYMMDD-NNNNNNN`. 뒤 7자리를 요구해 날짜와 구분한다.
#: `2026-09-10`(4-2-2)이나 `123-45-67890`(사업자)과 형태가 다르다.
_RRN = _rule(r"\b\d{6}\s*-\s*[1-4]\d{6}\b")

#: 휴대전화. 두 형태를 나눠 쓴다.
#:
#:   국내  010-1234-5678 · 01012345678
#:   국제  +82 10-1234-5678   (국가번호를 붙이면 앞의 0 이 빠진다)
#:
#: 앞자리 `0` 을 무조건 선택으로 두지 않는다. 그러면 `1012345678` 같은 평범한
#: 숫자열까지 전화로 보고 금액을 지운다. **국가번호가 있을 때만** 0 을 뺀 형태를
#: 허용한다.
_PHONE = _rule(
    r"\+?82[\s-]?1[016789][\s-]?\d{3,4}[\s-]?\d{4}"
    r"|\b01[016789][\s-]?\d{3,4}[\s-]?\d{4}\b"
)

#: JWT. `eyJ` 로 시작하는 base64url 3토막.
_JWT = _rule(r"\beyJ[A-Za-z0-9_-]{5,}\.[A-Za-z0-9_-]{5,}\.[A-Za-z0-9_-]*")

#: `Bearer <token>` · `Authorization: <token>`.
_BEARER = _rule(r"\b(?:Bearer|Authorization)\s*[:=]?\s*[A-Za-z0-9._~+/=-]{8,}", re.IGNORECASE)

#: 제공자 API key 관용 접두어.
_API_KEY = _rule(r"\b(?:sk|pk|rk|api[_-]?key|secret)[-_][A-Za-z0-9_-]{8,}", re.IGNORECASE)

#: 비밀번호를 문장에 적은 경우. `비밀번호는 xxxx` · `password=xxxx`.
_PASSWORD = _rule(
    r"(비밀번호|패스워드|password|passwd|pwd)\s*(?:은|는|이|가)?\s*[:=]?\s*\S{4,}",
    re.IGNORECASE,
)

#: 계좌번호. **문맥어가 가까이 있을 때만** 잡는다.
#:
#: 숫자열만으로는 금액과 구분되지 않는다 — `1102345678` 이 계좌인지 11억인지
#: 형태로는 알 수 없다. 그래서 계좌·입금·이체 같은 말이 앞에 있을 때만 마스킹한다.
#: **오탐을 줄이는 대신 미탐을 받아들인 선택이다.** 문맥 없이 계좌번호만 적으면
#: 잡히지 않는다.
_ACCOUNT = _rule(
    r"(계좌|계좌번호|입금|출금|이체|송금|account)\s*(?:번호)?\s*(?:은|는|이|가|로|으로)?"
    r"\s*[:=]?\s*(\d[\d-]{8,19}\d)"
)

#: (이름, 규칙, 대체) — 순서가 중요하다. JWT 를 Bearer 보다 먼저 지워야
#: `Bearer eyJ...` 에서 토막이 남지 않는다.
_RULES: list[tuple[str, re.Pattern[str], str]] = [
    ("jwt", _JWT, MASK),
    ("bearer", _BEARER, MASK),
    ("api_key", _API_KEY, MASK),
    ("password", _PASSWORD, MASK),
    ("email", _EMAIL, MASK),
    ("rrn", _RRN, MASK),
    ("phone", _PHONE, MASK),
]


def redact(text: str | None) -> str | None:
    """자유 텍스트에서 민감정보를 지운다.

    `None` 과 빈 문자열은 그대로 돌려준다 — 호출자가 "값이 없다"와 "전부
    가려졌다"를 구분할 수 있어야 한다.

    :return: 마스킹된 텍스트. 입력이 `None` 이면 `None`
    """
    if not text:
        return text

    out = text[:MAX_LENGTH]

    for _name, pattern, replacement in _RULES:
        out = pattern.sub(replacement, out)

    # 계좌는 문맥어를 남기고 번호만 가린다 — "계좌 ****" 로 남아야
    # 모델이 "계좌 이야기구나" 를 알고 답할 수 있다.
    out = _ACCOUNT.sub(lambda m: m.group(0).replace(m.group(2), MASK), out)

    return out


def redact_turns(turns: list[dict] | None) -> list[dict]:
    """대화 history 의 `content` 를 지운다.

    `role` 은 건드리지 않는다 — `USER`/`ASSISTANT` 는 열거값이다.
    """
    if not turns:
        return []
    return [{**t, "content": redact(t.get("content"))} for t in turns]


def has_redaction(original: str | None, redacted: str | None) -> bool:
    """무언가 가려졌는지. **무엇이 가려졌는지는 돌려주지 않는다.**

    로그에 개수만 남기기 위한 것이다. 어떤 값이 걸렸는지 남기면 이 모듈을
    만든 이유가 사라진다.
    """
    return original != redacted

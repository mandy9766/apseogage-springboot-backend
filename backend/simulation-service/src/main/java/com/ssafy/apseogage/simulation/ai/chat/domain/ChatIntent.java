package com.ssafy.apseogage.simulation.ai.chat.domain;

/**
 * 답변의 종류 ({@code S15P21A308-453} · 세분화 {@code S15P21A308-454}).
 *
 * <p><b>왜 필요한가.</b> 챗봇이 답변을 한 종류만 만들 줄 알았다 — 조회한 수치로
 * 문장을 만들고 교차검증하는 것. 그래서 조회할 것이 없는 입력("안녕")이 수치 0개로
 * 끝나 "지금은 답변을 만들 수 없습니다" 만 남았다.
 *
 * <p><b>대화 종류는 숫자를 담지 않는다.</b> 그것이 이 종류들의 정의이자 안전장치다 —
 * 금액을 말할 수 없으므로 금융 판단을 할 수 없다 (CLAUDE.md §7). 데이터 답변이
 * "숫자가 확정 수치와 다르면 폐기" 라면, 이쪽은 "숫자가 하나라도 있으면 폐기" 다.
 *
 * <h2>왜 이렇게 잘게 나누는가</h2>
 *
 * <p><b>분류 오류의 비용이 종류마다 다르다.</b> 위험한 경계는 {@link #DATA} 와 대화
 * 사이 하나뿐이다 — 그쪽으로 잘못 가면 근거 없이 "안전합니다" 를 말하게 된다.
 * 대화 안에서의 오분류는 말투가 어긋날 뿐이다. 그래서 대화 쪽을 잘게 나눠도 위험이
 * 늘지 않고, 대신 <b>"ㅂㅇ" 에 "안녕하세요" 로 답하는</b> 종류의 실패가 사라진다.
 *
 * <p><b>애매하면 {@link #DATA} 다.</b> 모르는 값도 {@link #DATA} 로 떨어뜨린다.
 */
public enum ChatIntent {

	/** 가게·계획·상권 수치가 필요한 질문. 기본값이다. */
	DATA(false),

	/** 만날 때 하는 인사. "안녕", "ㅎㅇ". */
	GREETING(true),

	/** 헤어질 때 하는 말. "ㅂㅇ", "수고". <b>"안녕" 으로 답하면 안 된다.</b> */
	FAREWELL(true),

	/** "고마워". 짧게 받고 끝낸다. */
	THANKS(true),

	/** 앞 답변에 대한 맞장구. "오호라", "아하". 질문이 아니라 반응이다. */
	BACKCHANNEL(true),

	/** 불만·빈정거림. "장난하니". 응원하지 않는다 — 사과하고 길을 안내한다. */
	COMPLAINT(true),

	/** 정체를 묻는 말. "넌 뭐하는 애야". 자기소개와 함께 할 수 있는 일을 말한다. */
	IDENTITY(true),

	/** 무엇을 물어볼 수 있는지 묻는 말. 답은 {@code capabilities[]} 가 갖고 있다. */
	CAPABILITY(true),

	/** 그 밖의 잡담. 짧게 받고 본업으로 돌아온다. */
	CHITCHAT(true),

	/** 이 서비스가 다룰 수 없는 것 (세무 상담·법률·타 업체). {@code 422} 로 끝난다. */
	OUT_OF_SCOPE(false);

	private final boolean conversational;

	ChatIntent(boolean conversational) {
		this.conversational = conversational;
	}

	/** 근거 데이터 없이 답하는 종류인가. */
	public boolean conversational() {
		return conversational;
	}

	/**
	 * 답한 뒤 추천 질문을 붙일 종류인가.
	 *
	 * <p>작별과 감사에는 붙이지 않는다. 대화를 닫으려는 사람에게 질문 목록을
	 * 들이미는 것은 듣지 않는 것이다.
	 */
	public boolean offersFollowUps() {
		return conversational && this != FAREWELL && this != THANKS;
	}

	/**
	 * 할 수 있는 일을 <b>자세히</b> 말할 종류인가.
	 *
	 * <p>{@link #CAPABILITY}·{@link #IDENTITY} 는 그것을 물었으니 전부 말한다.
	 * 나머지는 한 줄로 줄인다 — 인사에 기능 목록을 쏟으면 인사가 아니다.
	 */
	public boolean wantsFullCapabilityList() {
		return this == CAPABILITY || this == IDENTITY;
	}

	/** {@code AI-I02} 의 {@code purpose}. */
	public String purpose() {
		return wantsFullCapabilityList() ? "CHAT_CAPABILITY" : "CHAT_SMALL_TALK";
	}

	/**
	 * 모르는 값을 {@link #DATA} 로 떨어뜨린다.
	 *
	 * <p>AI Service 가 새 값을 보내거나 오타를 내도 답변이 실패하지 않는다.
	 * 가장 안전한 쪽으로 기운다.
	 */
	public static ChatIntent parse(String raw) {
		if (raw == null || raw.isBlank()) {
			return DATA;
		}
		for (ChatIntent intent : values()) {
			if (intent.name().equalsIgnoreCase(raw.trim())) {
				return intent;
			}
		}
		return DATA;
	}
}

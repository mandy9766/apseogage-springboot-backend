package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.chat.domain.ChatIntent;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import java.time.YearMonth;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 챗봇이 사용자에게 보여 주는 <b>모든 정적 문구</b> ({@code S15P21A308-455}).
 *
 * <p><b>왜 한 파일인가.</b> 세 군데에 흩어져 있어 "이 문장을 어디서 고치나" 에 답할
 * 수 없었다 — capability 설명은 한 곳, 추천 질문은 다른 곳, LLM 실패 시 폴백 문장은
 * 또 다른 곳이었다. 제품 문구는 함께 읽고 함께 고쳐야 말투가 일관된다.
 *
 * <p><b>왜 설정이 아니라 코드인가.</b> 바뀌는 빈도가 낮고, 코드에 있어야 테스트로
 * 고정할 수 있다. {@code CapabilityCode} 전수 검사가 그 예다 — 설정 파일로 빼면
 * 새 기능을 더했을 때 문구가 빠진 것을 컴파일도 테스트도 잡지 못한다.
 *
 * <p><b>LLM 은 이 문구를 다시 쓰지 않는다.</b> 여기 있는 것은 <b>무엇을 말할지</b>이고
 * LLM 은 <b>어떻게 말할지</b>만 정한다. 이 목록 밖의 기능을 말하면 사장님이 없는
 * 기능을 기대하고 헛걸음한다 ({@link CapabilityPhrases} 참고).
 */
public final class ChatPhrases {

	// ── 무엇을 도와줄 수 있는지 ──────────────────────────────────

	/**
	 * 기능별 설명.
	 *
	 * <p><b>{@link CapabilityCode} 의 값이 늘면 여기도 늘어야 한다.</b> 빠지면 챗봇이
	 * 그 기능을 없는 것처럼 구는데, 예전에는 조용히 건너뛰어 아무도 몰랐다.
	 * {@code ChatPhrasesTest} 가 전수 검사한다.
	 */
	public static final Map<CapabilityCode, String> CAPABILITY =
			new EnumMap<>(CapabilityCode.class);

	/** 쓸 수 없을 때의 사유. 사장님이 할 수 있는 행동이 이유마다 다르다. */
	public static final Map<CapabilityReason, String> BLOCKED =
			new EnumMap<>(CapabilityReason.class);

	static {
		CAPABILITY.put(CapabilityCode.STORE_FINANCIAL_READ,
				"내 가게의 매출·재료비·인건비·임대료·순현금흐름과 현재 현금 잔액");
		CAPABILITY.put(CapabilityCode.ALERT_READ,
				"최근 알림(매출 감소·큰 지출 등)이 언제 왜 떴는지와 평소 대비 변화");
		CAPABILITY.put(CapabilityCode.PLAN_RESULT_READ,
				"저장한 계획대로 갔을 때의 최저 잔액·안전마진·기말 잔액과 달별 흐름");
		CAPABILITY.put(CapabilityCode.COMMERCIAL_AREA_READ,
				"우리 동네 같은 업종의 점포당 평균 매출과 내 가게의 비교");
		CAPABILITY.put(CapabilityCode.WHAT_IF_SIMULATION,
				"'알바를 더 뽑으면?' 처럼 계획 하나를 지금 흐름에 더해 본 앞으로의 월말 잔액 (저장하지 않음)");

		BLOCKED.put(CapabilityReason.NO_DATA_AVAILABLE, "아직 쌓인 자료가 없습니다");
		BLOCKED.put(CapabilityReason.CAPABILITY_NOT_INTEGRATED, "아직 연동되지 않았습니다");
		BLOCKED.put(CapabilityReason.DATA_SOURCE_DISCONNECTED,
				"연결이 끊어져 있습니다. 연결 센터에서 다시 이어 주세요");
		BLOCKED.put(CapabilityReason.EXTERNAL_SOURCE_CONSENT_REQUIRED,
				"지금은 외부 자료를 쓸 수 없습니다");
		BLOCKED.put(CapabilityReason.EXTERNAL_PROVIDER_UNAVAILABLE,
				"제공 기관이 응답하지 않습니다");
		BLOCKED.put(CapabilityReason.DATA_STALE, "자료가 오래됐습니다");
	}

	// ── 추천 질문 ───────────────────────────────────────────────

	/**
	 * 내 가게 질문. <b>실적이 닫힌 달을 명시한다</b> ({@code S15P21A308-455}).
	 *
	 * <p>예전에는 "지난달 대비 재료비가 얼마나 늘었어?" 였다. 두 가지가 나빴다 —
	 * 그 달에 자료가 있는지 모르는 채로 권했고, "지난달" 이 어느 달인지 모호해
	 * 모델이 엉뚱한 달로 조회했다. 실제로 "저번달 매출" 이 그렇게 깨졌다.
	 */
	public static List<String> storeQuestions(YearMonth closed) {
		return List.of(
				closed + " 매출은 얼마야?",
				closed + " 재료비 비중은 어때?");
	}

	/**
	 * 계획 질문. 고른 계획 이름을 쓴다.
	 *
	 * <p>{@code AI-14} 가 기준 계획을 자동으로 고르므로, 이름을 넣어야 사장님이
	 * 어느 계획을 묻는 것인지 안다 ({@code S15P21A308-451}).
	 */
	public static List<String> planQuestions(String scenarioName) {
		if (scenarioName == null || scenarioName.isBlank()) {
			return List.of(
					"이 계획에서 가장 위험한 달은 언제야?",
					"이 계획대로 하면 잔액이 언제 가장 낮아?");
		}
		return List.of(
				"「" + scenarioName + "」에서 가장 위험한 달은 언제야?",
				"「" + scenarioName + "」대로 하면 잔액이 언제 가장 낮아?");
	}

	/**
	 * 상권 질문. 비교 대상이 지역·업종이라 달을 붙이지 않는다 — 분기 자료다.
	 * 첫 칸은 상권 인사이트(순위) 질문이다 (Spec 2026-09-27-chat-agent-and-area-insights).
	 */
	public static final List<String> AREA_QUESTIONS =
			List.of("우리 동네는 같은 구에서 몇 등이야?", "우리 동네 같은 업종 평균이랑 비교하면 어때?");

	// ── LLM 이 실패했을 때 쓰는 문장 ─────────────────────────────

	/**
	 * 종류별 첫 문장.
	 *
	 * <p>{@link ChatIntent#CAPABILITY} 는 비어 있다 — 묻지 않은 인사를 붙이지 않는다.
	 */
	public static String opening(ChatIntent intent) {
		return switch (intent) {
			case GREETING -> "안녕하세요, 사장님. ";
			case FAREWELL -> "네, 사장님. 필요하실 때 다시 찾아 주세요.";
			case THANKS -> "도움이 되었다니 다행입니다.";
			case BACKCHANNEL -> "더 궁금한 점이 있으시면 말씀해 주세요.";
			case COMPLAINT -> "불편을 드려 죄송합니다. ";
			case IDENTITY -> "가게의 재무 자료를 찾아 알려 드리는 도우미입니다. ";
			case CHITCHAT -> "제가 도와드릴 수 있는 건 가게 재무 쪽입니다. ";
			default -> "";
		};
	}

	/** 쓸 수 있는 근거가 하나도 없을 때. */
	public static final String NOTHING_ANSWERABLE =
			"아직 답변에 쓸 수 있는 자료가 없어요. 데이터 연결이 끝나면 알려 드릴게요.";

	/** 인사에 붙이는 한 줄. 기능 목록을 쏟으면 인사가 아니다. */
	public static final String SHORT_GUIDE =
			"가게 매출·비용이나 저장한 계획에 대해 물어봐 주세요.";

	/** 능력 안내의 머리말. */
	public static final String CAN_ASK = "이런 것을 물어보실 수 있어요 — ";

	/** 쓸 수 없는 것의 머리말. */
	public static final String CANNOT_USE = " 지금 쓸 수 없는 것도 있어요: ";

	private ChatPhrases() {
	}
}

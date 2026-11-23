package com.ssafy.apseogage.simulation.ai.toolgateway.domain;

import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <b>Allowlist 그 자체다.</b> 여기 없는 Tool 은 존재하지 않는다 (AI 경계 가이드 §5).
 *
 * <p>이 목록을 설정 파일이나 프롬프트에서 읽지 않는다. 그러면 배포 없이 Tool 이 늘어날 수 있고,
 * 그 순간 "무엇을 실행할 수 있는가"가 코드 밖으로 나간다. enum 이라 컴파일 시점에 고정된다.
 *
 * <p><b>쓰기 Tool 은 아예 없다.</b> "등록하되 조건으로 거른다"가 아니다 (FR-AI-020).
 * 조건은 언젠가 뒤집히지만 없는 값은 뒤집히지 않는다. 송금·계정 변경·시나리오 활성화를
 * 넣고 싶으면 이 enum 을 고쳐야 하고, 그건 리뷰를 거친다.
 *
 * <p><b>{@code businessId}·{@code storeId}·{@code scenarioId} 를 파라미터로 선언하지 않는다.</b>
 * LLM 이 그 값을 고를 수 있으면 프롬프트 인젝션으로 남의 가게를 조회할 수 있다.
 * 범위는 {@link AiRequestContext} 에서만 온다 (FR-AI-016, NFR-007).
 */
public enum ToolCode {

	/** 요청에 지정된 저장 계획과 그 버전을 읽는다. */
	SCENARIO_READ(CapabilityCode.PLAN_RESULT_READ, List.of(),
			"사용자가 저장한 계획의 이름·상태·운영 유형"),

	/** 요청에 지정된 계획의 계산 결과와 월별 흐름을 읽는다. */
	SIMULATION_RESULT_READ(CapabilityCode.PLAN_RESULT_READ, List.of(),
			"계획의 계산 결과: 위험 판정·최저 잔액·최대 부족액·안전마진·기말 잔액과 "
					+ "자금 부족·회복 시점, 월별 월말 잔액과 가장 빠듯한 달"),

	/**
	 * 현재 사업장의 집계된 매출·비용·순현금흐름·정산을 읽는다.
	 *
	 * <p>기간은 LLM 이 고를 수 있다 — "9월 매출"과 "지난 3개월"은 사용자 질문에서 나온다.
	 * 범위(누구의 데이터인가)와 달리 기간(어느 구간인가)은 권한 경계가 아니다.
	 */
	STORE_FINANCIAL_READ(CapabilityCode.STORE_FINANCIAL_READ, List.of(
			new Param("from", ParamRule.ISO_LOCAL_DATE, true),
			new Param("to", ParamRule.ISO_LOCAL_DATE, true)),
			"내 가게의 확정 실적: 월별 매출(POS 기준·입금 기준)·재료비·인건비·임대료·"
					+ "현금 유입/유출·순현금흐름·재료비 비중과 현재 현금 잔액. 기간은 최대 12개월"),

	/**
	 * 현재 사업장의 최근 알림을 읽는다 — Notification 의 {@code NOTI-I01} (Spec C2).
	 *
	 * <p>파라미터가 없다. 범위(누구의 알림인가)는 요청 문맥이고, 몇 건을 볼지는 서버가
	 * 정한다 — "왜 줄었어?" 에 답하려면 최근 것이면 충분하다.
	 */
	ALERT_READ(CapabilityCode.ALERT_READ, List.of(),
			"내 가게의 최근 알림: 매출 감소·큰 지출·재료비 비중 상승·정산 지연·계획 위험 변화 등의 "
					+ "종류·날짜와 평소(비교 기준) 대비 변화. '왜 줄었어?', '최근 알림' 질문에 쓴다"),

	/** 허용된 외부 상권 지표를 읽는다. */
	COMMERCIAL_AREA_READ(CapabilityCode.COMMERCIAL_AREA_READ, List.of(
			new Param("metric", ParamRule.NON_BLANK, true)),
			"같은 업종·지역의 외부 상권 지표"),

	/**
	 * 같은 구·같은 업종 동들의 점포당 월평균 매출 순위 (Spec 2026-09-27-chat-agent-and-area-insights).
	 * 기준 동·업종은 사업장 상권 프로필에서 온다 — 파라미터가 없다.
	 */
	COMMERCIAL_AREA_RANKING(CapabilityCode.COMMERCIAL_AREA_READ, List.of(),
			"우리 동네가 같은 구·같은 업종 동네 중 점포당 월평균 매출 몇 등인지(순위·전체 동 수·1위 동네·구 평균). "
					+ "'동네 순위', '몇 등이야?' 질문에 쓴다"),

	/** 우리 동네 업종의 분기별 점포당 월평균 매출과 우리 가게 같은 분기 월평균 매출의 추세 (같은 Spec). */
	COMMERCIAL_AREA_TREND(CapabilityCode.COMMERCIAL_AREA_READ, List.of(),
			"최근 분기(최대 6개)의 우리 동네 같은 업종 점포당 월평균 매출과 우리 가게 월평균 매출의 흐름·변화율. "
					+ "'동네 시장 추세', '우리 가게랑 동네 흐름 비교' 질문에 쓴다"),

	/** 서울 같은 업종에서 경쟁이 덜하고 점포당 매출이 높은 동네 Top 5 (같은 Spec). 추천이 아니라 비교다. */
	COMMERCIAL_AREA_EXPANSION(CapabilityCode.COMMERCIAL_AREA_READ, List.of(),
			"서울 같은 업종에서 점포 수가 중앙값 이하(경쟁이 덜한)이면서 점포당 월평균 매출이 높은 동네 5곳과 우리 동네 비교. "
					+ "'2호점 어디에 내면 좋아?', '확장·새 매장' 질문에 쓴다"),

	/**
	 * 카드 초안 한 장을 지금 Twin 에 얹어 12개월을 계산한다 (Spec 2026-09-26 §E).
	 *
	 * <p><b>쓰기 Tool 이 아니다.</b> 결과를 저장하지 않고 응답에만 싣는다 (FR-AI-020). 파라미터는
	 * AI 가 사장님 말을 옮긴 초안이며, 금액·시작 월은 실행 전에 {@code WhatIfDraftGuard} 가 질문
	 * 원문과 대조한다. 전부 선택이다 — 빠지면 계산 대신 되묻는다.
	 */
	WHAT_IF_SIMULATE(CapabilityCode.WHAT_IF_SIMULATION,
			java.util.stream.Stream.concat(
					com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfToolSpec.PARAMETERS.stream()
							.map(name -> new Param(name, ParamRule.NON_BLANK, false)),
					// 함께 계산할 계획 목록 (Spec 2026-09-27-chat-plan-basket). 원소 값은 가드가 원소마다 거른다.
					java.util.stream.Stream.of(new Param(
							com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfToolSpec.ITEMS,
							ParamRule.JSON_ARRAY, false))).toList(),
			com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfToolSpec.DESCRIPTION),

	/**
	 * 같은 카드 초안을 계산 기간 12개월의 각 시작 달로 계산해 비교한다 (Spec 2026-09-26-chat-explore-tools §A).
	 * 저장하지 않는다. 파라미터·가드는 {@link #WHAT_IF_SIMULATE} 와 같고 시작 달은 쓰지 않는다 — 서버가 찾는 값이다.
	 */
	WHAT_IF_BEST_START(CapabilityCode.WHAT_IF_SIMULATION,
			com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfToolSpec.PARAMETERS.stream()
					.map(name -> new Param(name, ParamRule.NON_BLANK, false)).toList(),
			com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfToolSpec.BEST_START_DESCRIPTION),

	/**
	 * 월 지출 금액을 1만원 단위로 찾아 최소 유지 잔액을 지키는 최대값을 구한다 (Spec 2026-09-26-chat-explore-tools §B).
	 * 저장하지 않는다. 파라미터·가드는 {@link #WHAT_IF_SIMULATE} 와 같고 금액은 쓰지 않는다 — 서버가 찾는 값이다.
	 */
	WHAT_IF_LIMIT(CapabilityCode.WHAT_IF_SIMULATION,
			com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfToolSpec.PARAMETERS.stream()
					.map(name -> new Param(name, ParamRule.NON_BLANK, false)).toList(),
			com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfToolSpec.LIMIT_DESCRIPTION);

	private final CapabilityCode capability;
	private final List<Param> parameters;
	private final String description;

	ToolCode(CapabilityCode capability, List<Param> parameters, String description) {
		this.capability = capability;
		this.parameters = List.copyOf(parameters);
		this.description = description;
	}

	public CapabilityCode capability() {
		return capability;
	}

	public List<Param> parameters() {
		return parameters;
	}

	/**
	 * 이 Tool 이 무엇을 조회하는지 ({@code AI-I01} 의 {@code availableTools[].description}).
	 *
	 * <p><b>여기 두는 이유.</b> AI 가 Tool 을 고르는 근거이므로 Allowlist 와 같은 곳에
	 * 있어야 한다. 클라이언트나 설정에 두면 Tool 을 늘릴 때 설명을 빠뜨릴 수 있고,
	 * 그러면 AI 가 그 Tool 을 영원히 고르지 않는다.
	 *
	 * <p>사용자에게 보이는 문구가 아니다 — 화면 문구는 {@link CapabilityCode} 쪽이다.
	 */
	public String description() {
		return description;
	}

	public Optional<Param> parameter(String name) {
		return parameters.stream().filter(p -> p.name().equals(name)).findFirst();
	}

	/**
	 * LLM 이 제안한 문자열 이름을 Tool 로 바꾼다. <b>Allowlist 를 강제하는 유일한 경계다.</b>
	 *
	 * <p>모르는 이름은 여기서 끝난다. 쓰기 Tool 이름을 제안해도 같다 — 이 enum 에 없으므로
	 * 존재하지 않는 Tool 요청과 구분되지 않는다.
	 *
	 * <p>어떤 이름이 있는지 오류 메시지에 나열하지 않는다. 내부 Tool 이름은 공개 대상이 아니다
	 * (AI-10 — "내부 Tool 이름을 노출하지 않음").
	 */
	public static ToolCode resolve(String wireName) {
		if (wireName == null || wireName.isBlank()) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "요청한 조회 기능을 사용할 수 없습니다.");
		}
		for (ToolCode code : values()) {
			if (code.name().equals(wireName)) {
				return code;
			}
		}
		throw new BusinessException(ErrorCode.VALIDATION_ERROR, "요청한 조회 기능을 사용할 수 없습니다.");
	}

	/** 선언된 파라미터 하나. */
	public record Param(String name, ParamRule rule, boolean required) {
	}

	/**
	 * 파라미터 값의 허용 형태.
	 *
	 * <p>형식 검증까지만 한다. "from 이 to 보다 앞인가" 같은 파라미터 사이의 의미 규칙은
	 * 각 Tool 이 판단한다 — 그건 도메인 지식이고 Tool 마다 다르다.
	 */
	public enum ParamRule {

		NON_BLANK {
			@Override
			public boolean accepts(String value) {
				return value != null && !value.isBlank() && value.length() <= MAX_LENGTH;
			}
		},

		POSITIVE_LONG {
			@Override
			public boolean accepts(String value) {
				if (value == null) {
					return false;
				}
				try {
					return Long.parseLong(value) > 0;
				} catch (NumberFormatException e) {
					return false;
				}
			}
		},

		ISO_LOCAL_DATE {
			@Override
			public boolean accepts(String value) {
				if (value == null) {
					return false;
				}
				try {
					LocalDate.parse(value);
					return true;
				} catch (DateTimeParseException e) {
					return false;
				}
			}
		},

		/**
		 * JSON 배열 문자열 (Spec 2026-09-27-chat-plan-basket). 형태만 본다 — 원소의 뜻은 Tool 이 판단한다.
		 * 원소 여러 개를 담으므로 {@link #NON_BLANK} 보다 길이를 넉넉히 둔다.
		 */
		JSON_ARRAY {
			@Override
			public boolean accepts(String value) {
				if (value == null || value.length() > MAX_JSON_LENGTH) {
					return false;
				}
				String trimmed = value.trim();
				return trimmed.startsWith("[") && trimmed.endsWith("]");
			}
		};

		/** 값이 길면 프롬프트·로그를 오염시킬 수 있다. */
		private static final int MAX_LENGTH = 200;

		/** 계획 5개 초안이 들어갈 만큼. */
		private static final int MAX_JSON_LENGTH = 2_000;

		public abstract boolean accepts(String value);
	}

	/**
	 * 어떤 Tool 도 파라미터로 받지 않는 예약 이름.
	 *
	 * <p>LLM 이 이 키를 실어 보내면 <b>버린다.</b> 거절이 아니라 폐기인 이유는,
	 * 모델이 습관적으로 범위를 실어 보내는 것은 흔한 일이고 그걸 오류로 만들면
	 * 정상 질문이 실패한다. 값을 신뢰하지 않으면 그것으로 충분하다.
	 */
	public static final Set<String> RESERVED_PARAMETERS =
			Set.of("businessId", "storeId", "userId", "scenarioId",
					"twinVersion", "scenarioVersion");

	/** 선언된 파라미터 이름만 남긴 사본. 검증기가 쓴다. */
	public Map<String, Param> parameterIndex() {
		return parameters.stream()
				.collect(Collectors.toUnmodifiableMap(Param::name, p -> p));
	}
}

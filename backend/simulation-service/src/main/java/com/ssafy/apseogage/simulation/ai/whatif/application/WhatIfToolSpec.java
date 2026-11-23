package com.ssafy.apseogage.simulation.ai.whatif.application;

import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview.PresetShape;
import java.util.List;
import java.util.stream.Collectors;

/**
 * {@code WHAT_IF_SIMULATE} 의 파라미터 이름과 플래너에게 보여 줄 설명 (AI-I01 {@code availableTools[]}).
 *
 * <p>파라미터는 <b>카드 초안</b>이다 — AI 가 사장님 말을 옮긴 것일 뿐 계산 입력으로 바로 쓰지 않는다.
 * 금액·시작 월은 {@link WhatIfDraftGuard} 가 질문 원문과 대조해 통과한 것만 남는다 (FR-SIM-014).
 *
 * <p>프리셋 목록은 카드 카탈로그에서 만든다. 여기 따로 적으면 카탈로그가 바뀔 때 어긋난다.
 */
public final class WhatIfToolSpec {

	public static final String PRESET_ID = "presetId";
	public static final String TITLE = "title";
	public static final String FLOW = "flow";
	public static final String AMOUNT = "amount";
	public static final String START_MONTH = "startMonth";
	public static final String DURATION_MONTHS = "durationMonths";

	public static final List<String> PARAMETERS =
			List.of(PRESET_ID, TITLE, FLOW, AMOUNT, START_MONTH, DURATION_MONTHS);

	/**
	 * 함께 계산할 계획 목록 — {@code WHAT_IF_SIMULATE} 에만 있다 (Spec 2026-09-27-chat-plan-basket).
	 * JSON 배열 문자열이고 원소는 위 {@link #PARAMETERS} 와 같은 이름의 객체다.
	 */
	public static final String ITEMS = "items";

	/** 한 번에 함께 계산하는 계획 수 상한. */
	public static final int MAX_ITEMS = 5;

	/** 직접 적는 계획의 돈 흐름. 프리셋이면 프리셋이 정한다. */
	public static final List<String> FLOWS =
			List.of("MONTHLY_EXPENSE", "ONE_TIME_EXPENSE", "MONTHLY_INCOME", "ONE_TIME_INCOME");

	public static final String DESCRIPTION = "가정 계산(저장하지 않음): 사장님이 말한 계획 하나를 지금 가게 흐름에 더해 "
			+ "12개월 월말 잔액을 '지금 그대로'와 비교해 계산한다. '~하면?', '~해도 괜찮을까?' 같은 가정 질문에 쓴다. "
			+ "파라미터는 사장님 말을 옮긴 카드 초안이다 — "
			+ PRESET_ID + ": 아래 프리셋 중 맞는 것(없으면 비우고 " + TITLE + "·" + FLOW + "를 채운다), "
			+ TITLE + ": 계획 이름(짧게), "
			+ FLOW + ": 프리셋이 없을 때만 " + String.join("/", FLOWS)
			+ " (매달 나가는 돈/한 번 나가는 돈/매달 들어오는 돈/한 번 들어오는 돈), "
			+ AMOUNT + ": 사장님이 말한 금액을 원 단위 정수로(매달이면 한 달 금액). 말하지 않았으면 넣지 않는다, "
			+ START_MONTH + ": 시작 달 YYYY-MM. 말하지 않았으면 넣지 않는다, "
			+ DURATION_MONTHS + ": 사장님이 말한 기간(개월)일 때만. "
			+ "계획을 여러 개 함께 계산하려면(앞 계획에 '~도 같이/추가로') 위 단일 파라미터 대신 " + ITEMS
			+ "에 JSON 배열 문자열로 넣는다 — 원소는 {" + String.join(",", PARAMETERS) + "} 객체(뜻은 위와 같다), 최대 "
			+ MAX_ITEMS + "개. 원소마다 사장님이 말한 값만 넣는다. "
			+ "프리셋: " + presets();

	/** {@code WHAT_IF_BEST_START} — 시작 달을 서버가 12가지로 바꿔 가며 계산한다 (Spec 2026-09-26-chat-explore-tools §A). */
	public static final String BEST_START_DESCRIPTION = "시작 달 비교(저장하지 않음): 사장님이 말한 계획 하나를 "
			+ "계산 기간 12개월의 각 달에 시작한다고 보고 서버가 각각 계산해, 어느 달에 시작할 때 월말 잔액이 가장 "
			+ "여유 있고 가장 빠듯한지 비교한다. '언제 하는 게 제일 좋아/안전해?', '몇 월에(부터) 하는 게 나아?' 같은 "
			+ "질문에 쓴다. 파라미터는 " + PRESET_ID + "·" + TITLE + "·" + FLOW + "·" + AMOUNT + "·" + DURATION_MONTHS
			+ " 만 채운다(뜻은 WHAT_IF_SIMULATE 와 같다). " + START_MONTH + "는 서버가 찾는 값이라 넣지 않는다. "
			+ AMOUNT + "는 사장님이 말했을 때만 넣는다.";

	/** {@code WHAT_IF_LIMIT} — 월 금액을 서버가 1만원 단위로 찾는다 (Spec 2026-09-26-chat-explore-tools §B). */
	public static final String LIMIT_DESCRIPTION = "한도 찾기(저장하지 않음): 매달 나가는 돈을 얼마까지 늘려도 "
			+ "최소 유지 잔액(모르면 0원) 밑으로 내려가지 않는지 서버가 1만원 단위로 여러 번 계산해 찾는다. "
			+ "'월 인건비 얼마까지 늘려도 괜찮아?', '매달 최대 얼마까지 더 써도 돼?' 같은 질문에 쓴다. "
			+ "파라미터는 " + PRESET_ID + "·" + TITLE + "·" + FLOW + "·" + START_MONTH + "·" + DURATION_MONTHS
			+ " 만 채운다(뜻은 WHAT_IF_SIMULATE 와 같다). " + AMOUNT + "는 서버가 찾는 값이라 넣지 않는다. "
			+ "무엇에 쓰는 돈인지 특정되지 않으면 " + TITLE + "='매달 더 쓰는 돈', " + FLOW + "=MONTHLY_EXPENSE 로 둔다.";

	private WhatIfToolSpec() {
	}

	private static String presets() {
		return EphemeralPlanPreview.amountPresets().stream()
				.map(p -> p.presetId() + "(" + p.title() + "·" + flowLabel(p) + ")")
				.collect(Collectors.joining(", "));
	}

	private static String flowLabel(PresetShape preset) {
		var shape = preset.shape();
		if (shape.income()) {
			return shape.recurring() ? "매달 들어오는 돈" : "한 번 들어오는 돈";
		}
		if (shape.decrease()) {
			return "매달 줄어드는 비용";
		}
		return shape.recurring() ? "매달 나가는 돈" : "한 번 나가는 돈";
	}
}

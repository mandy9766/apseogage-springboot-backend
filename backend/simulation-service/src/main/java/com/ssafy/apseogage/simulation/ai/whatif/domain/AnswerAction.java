package com.ssafy.apseogage.simulation.ai.whatif.domain;

import java.util.List;
import java.util.Objects;

/**
 * 답변 아래 버튼 하나 (Spec 2026-09-26-ai-chat-demo-upgrade §E).
 *
 * <p><b>화면 이동만 한다.</b> 버튼을 눌러도 서버는 아무것도 저장하지 않는다 — 시뮬레이션 화면으로
 * 가서 사장님이 직접 카드를 넣고 저장한다 (FR-AI-020). 그래서 {@code type} 은
 * {@code OPEN_SIMULATION} 하나뿐이다.
 *
 * @param payload 사장님이 말한 카드 초안. 화면이 채워 보여 줄 값이다
 */
public record AnswerAction(String type, String label, Draft payload) {

	public static final String OPEN_SIMULATION = "OPEN_SIMULATION";

	public AnswerAction {
		Objects.requireNonNull(type, "type");
		Objects.requireNonNull(label, "label");
		Objects.requireNonNull(payload, "payload");
	}

	public static AnswerAction openSimulation(Draft draft) {
		return new AnswerAction(OPEN_SIMULATION, "이 계획으로 시뮬레이션 열기", draft);
	}

	/**
	 * 모르는 값은 {@code null} 이다. 추정해서 채우지 않는다.
	 *
	 * <p>최상위 필드는 첫 카드다. 함께 계산한 카드 전부는 {@code items} 에 있다 (Spec 2026-09-27-chat-plan-basket).
	 *
	 * @param amount 원 단위. 반복 카드면 한 달 금액
	 * @param items  화면이 채울 카드 전부. 늘 1개 이상이다
	 */
	public record Draft(String presetId, String title, Long amount, String startMonth, Integer durationMonths,
			List<Item> items) {

		public Draft {
			items = items == null || items.isEmpty()
					? List.of(new Item(presetId, title, amount, startMonth, durationMonths))
					: List.copyOf(items);
		}

		/** 카드 한 장 — {@code items} 는 최상위 필드와 같은 원소 하나다. */
		public Draft(String presetId, String title, Long amount, String startMonth, Integer durationMonths) {
			this(presetId, title, amount, startMonth, durationMonths, null);
		}
	}

	/** 카드 초안 한 장. 뜻은 {@link Draft} 최상위 필드와 같다. */
	public record Item(String presetId, String title, Long amount, String startMonth, Integer durationMonths) {
	}
}

package com.ssafy.apseogage.simulation.ai.whatif.domain;

import java.util.List;
import java.util.Objects;

/**
 * 대화로 모은 계획 조건 — 화면의 "모은 조건" 카드 (Spec 2026-09-27-chat-agent-and-area-insights, AI-11 {@code collect}).
 *
 * <p><b>값은 가드를 통과한(사장님이 말한) 값만이다.</b> 서버가 찾거나 짐작한 값(한도 금액·최적 시작 달·가정한 시작 달·
 * 가정한 기간)은 {@code null} 이다 (FR-SIM-014, FR-AI-002).
 *
 * <p>최상위 필드는 <b>초점 계획</b> 하나다 — 여러 계획을 함께 계산하면(Spec 2026-09-27-chat-plan-basket) 빠진 게 있는
 * 첫 계획, 없으면 마지막 계획. 계획 전부는 {@code items} 에 있다.
 *
 * @param tool    {@code WHAT_IF_SIMULATE} / {@code WHAT_IF_BEST_START} / {@code WHAT_IF_LIMIT}
 * @param missing 그 도구가 요구하는 것 중 빠진 것({@code WHAT} / {@code AMOUNT} / {@code START_MONTH}). 계산했으면 빈 목록
 * @param items   함께 모은 계획 전부. 늘 1개 이상이다
 */
public record CollectedPlan(String tool, String title, String presetId, Long amount, String startMonth,
		Integer durationMonths, List<String> missing, List<Item> items) {

	public CollectedPlan {
		Objects.requireNonNull(tool, "tool");
		missing = List.copyOf(Objects.requireNonNullElse(missing, List.of()));
		items = items == null || items.isEmpty()
				? List.of(new Item(title, presetId, amount, startMonth, durationMonths, missing))
				: List.copyOf(items);
	}

	/** 계획 하나만 모은 경우 — {@code items} 는 최상위 필드와 같은 원소 하나다. */
	public CollectedPlan(String tool, String title, String presetId, Long amount, String startMonth,
			Integer durationMonths, List<String> missing) {
		this(tool, title, presetId, amount, startMonth, durationMonths, missing, null);
	}

	/** 계획 하나의 모은 조건. 뜻은 {@link CollectedPlan} 최상위 필드와 같다. */
	public record Item(String title, String presetId, Long amount, String startMonth, Integer durationMonths,
			List<String> missing) {

		public Item {
			missing = List.copyOf(Objects.requireNonNullElse(missing, List.of()));
		}
	}
}

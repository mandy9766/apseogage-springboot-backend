package com.ssafy.apseogage.simulation.ai.whatif.domain;

import java.util.List;
import java.util.Objects;

/**
 * 답변에 붙는 월말 잔액 그래프 (Spec 2026-09-26-ai-chat-demo-upgrade §E).
 *
 * <p><b>모든 값이 Engine 결과다.</b> AI 가 만든 숫자는 여기 들어올 수 없다 — 이 타입은 Tool
 * payload(Engine 계산)에서만 만든다. 문장이 검증에 실패해 폐기돼도 그래프는 남는다 (FR-AI-013).
 *
 * @param kind    {@code MONTHLY_BALANCE} / {@code START_MONTH_COMPARISON} / {@code AMOUNT_LIMIT}
 *                (Spec 2026-09-26-chat-explore-tools)
 * @param months  {@code YYYY-MM}. {@code START_MONTH_COMPARISON} 이면 계산한 시작 달(12개 이하)
 * @param series  선 목록. 각 {@code values} 는 {@code months} 와 같은 길이의 원 단위 정수
 * @param reserve 최소 유지 잔액 선. 모르면 {@code null}
 * @param highlight {@code months} 에서 강조할 칸(우리 동네). 없으면 {@code null}
 *                  (Spec 2026-09-27-chat-agent-and-area-insights). 상권 차트({@code AREA_*})에서는 {@code months} 가
 *                  x축 라벨(동 이름·분기·후보)이고 {@code reserve} 는 {@code null} 이다
 */
public record BalanceChart(String kind, List<String> months, List<Series> series, Long reserve, Integer highlight) {

	public static final String MONTHLY_BALANCE = "MONTHLY_BALANCE";

	/** 같은 구 동네 점포당 월평균 매출 순위 막대. */
	public static final String AREA_RANKING = "AREA_RANKING";

	/** 분기별 동네 점포당 월평균 vs 우리 가게 월평균 두 선. */
	public static final String AREA_TREND = "AREA_TREND";

	/** 2호점 후보 5곳 + 우리 동네의 점포당 월평균 매출·경쟁 점포 수. */
	public static final String AREA_EXPANSION = "AREA_EXPANSION";

	/** 강조 칸이 없는 그래프 — 가정 계산 그래프가 쓴다. */
	public BalanceChart(String kind, List<String> months, List<Series> series, Long reserve) {
		this(kind, months, series, reserve, null);
	}

	/** 시작 달별 (계산 기간 12개월 전체의) 가장 낮은 월말 잔액 막대. */
	public static final String START_MONTH_COMPARISON = "START_MONTH_COMPARISON";

	/** 찾은 한도 금액을 적용했을 때와 지금 그대로의 월말 잔액 두 선. */
	public static final String AMOUNT_LIMIT = "AMOUNT_LIMIT";

	public BalanceChart {
		Objects.requireNonNull(kind, "kind");
		months = List.copyOf(months);
		series = List.copyOf(series);
		for (Series s : series) {
			if (s.values().size() != months.size()) {
				throw new IllegalArgumentException("선의 길이가 달 수와 다르다");
			}
		}
		if (highlight != null && (highlight < 0 || highlight >= months.size())) {
			throw new IllegalArgumentException("강조 칸이 범위를 벗어났다");
		}
	}

	/**
	 * @param key {@code BASELINE} / {@code PLAN}(계획 여럿이면 합친 잔액 — Spec 2026-09-27-chat-plan-basket) / {@code PLAN_MIN_BY_START} / {@code PLAN_AT_LIMIT} /
	 *            {@code AREA_PER_STORE_SALES}(원) / {@code STORE_MONTHLY_SALES}(원) / {@code AREA_STORE_COUNT}(개, 원 아님)
	 */
	public record Series(String key, String label, List<Long> values) {
		public Series {
			values = List.copyOf(values);
		}
	}
}

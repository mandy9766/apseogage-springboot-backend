package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.SeoulGu;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.YearQuarter;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.simulation.ai.whatif.domain.BalanceChart;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 상권 인사이트 3종(순위·추세·2호점)의 지표·그래프·이어서 물어보기 (Spec 2026-09-27-chat-agent-and-area-insights).
 *
 * <p><b>계산하지 않는다.</b> 순위·평균·중앙값·변화율·Top 5 는 Tool 이 payload 에 확정해 두었고, 여기서는 지표 코드와
 * 라벨을 붙여 옮길 뿐이다. 변화율은 크기만 값에 두고 방향(늘어난/줄어든)을 라벨에 둔다 — 알림 변화율과 같은 규칙이다.
 */
public final class AreaInsightAnswers {

	/** 2호점 비교의 한계 (Spec — FR-AI-009, 추천이 아니라 비교). */
	static final String EXPANSION_BASIS = "매출과 경쟁 점포 수만 본 순위예요. 임대료·유동인구는 반영하지 않았어요.";

	/** 추세에서 분기마다 가게 매출 기준이 다를 때. */
	static final String MIXED_STORE_BASIS =
			"분기마다 우리 가게 매출 기준(POS·입금)이 달라요. 변화율에 기준 차이가 섞여 있을 수 있어요.";

	static final String PER_STORE_LABEL = "점포당 월평균 매출";
	static final String STORE_MONTHLY_LABEL = "우리 가게 월평균 매출";
	static final String STORE_COUNT_LABEL = "경쟁 점포 수";

	private AreaInsightAnswers() {
	}

	public static boolean isInsight(ToolCode tool) {
		return tool == ToolCode.COMMERCIAL_AREA_RANKING || tool == ToolCode.COMMERCIAL_AREA_TREND
				|| tool == ToolCode.COMMERCIAL_AREA_EXPANSION;
	}

	// ── 지표 ─────────────────────────────────────────────────

	/** payload → 확정 수치. 모양이 어긋나면 빈 목록. */
	public static List<SummaryMetric> metrics(ToolCode tool, Map<String, Object> p) {
		LocalDate from = date(p.get("periodFrom"));
		LocalDate to = date(p.get("periodTo"));
		if (from == null || to == null) {
			return List.of();
		}
		return switch (tool) {
			case COMMERCIAL_AREA_RANKING -> ranking(p, from, to);
			case COMMERCIAL_AREA_TREND -> trend(p, from, to);
			case COMMERCIAL_AREA_EXPANSION -> expansion(p, from, to);
			default -> List.of();
		};
	}

	/** Backend 가 판정한 한계. */
	public static List<String> limitations(ToolCode tool, Map<String, Object> p) {
		if (tool == ToolCode.COMMERCIAL_AREA_EXPANSION) {
			return List.of(EXPANSION_BASIS);
		}
		if (tool == ToolCode.COMMERCIAL_AREA_TREND
				&& rows(p.get("quarters")).stream().map(q -> q.get("storeBasis")).distinct().count() > 1) {
			return List.of(MIXED_STORE_BASIS);
		}
		return List.of();
	}

	private static List<SummaryMetric> ranking(Map<String, Object> p, LocalDate from, LocalDate to) {
		String gu = text(p.get("adminDongName"), "같은 구");
		String industry = text(p.get("serviceIndustryName"), "동종업종");
		String ours = text(p.get("ourDongName"), "우리 동네");
		Long total = number(p.get("total"));
		List<SummaryMetric> out = new ArrayList<>();
		count(out, "AREA_RANK_POSITION", gu + " " + industry + " " + total + "개 동 중 우리 동네(" + ours
				+ ") 점포당 월평균 매출 순위(등)", p.get("position"), from, to);
		count(out, "AREA_RANK_TOTAL", gu + " " + industry + " 순위를 비교한 동 수", total, from, to);
		money(out, "AREA_RANK_OUR_PER_STORE", "우리 동네(" + ours + ") " + industry + " 점포당 월평균 매출",
				p.get("ourPerStore"), from, to);
		money(out, "AREA_RANK_TOP_PER_STORE", gu + " 1위 동(" + text(p.get("topDongName"), "1위") + ") "
				+ industry + " 점포당 월평균 매출", p.get("topPerStore"), from, to);
		money(out, "AREA_RANK_GU_AVERAGE", gu + " " + industry + " 동별 점포당 월평균 매출의 평균",
				p.get("guAverage"), from, to);
		return out;
	}

	private static List<SummaryMetric> trend(Map<String, Object> p, LocalDate from, LocalDate to) {
		List<Map<String, Object>> quarters = rows(p.get("quarters"));
		if (quarters.size() < 2) {
			return List.of();
		}
		Map<String, Object> first = quarters.get(0);
		Map<String, Object> last = quarters.get(quarters.size() - 1);
		String firstLabel = text(first.get("label"), "첫 분기");
		String lastLabel = text(last.get("label"), "마지막 분기");
		YearQuarter lastQuarter = YearQuarter.parse(String.valueOf(last.get("baseYearQuarter")));
		LocalDate lastFrom = lastQuarter == null ? from : lastQuarter.periodFrom();
		LocalDate lastTo = lastQuarter == null ? to : lastQuarter.periodTo();
		String area = text(p.get("ourDongName"), "우리 동네") + " " + text(p.get("serviceIndustryName"), "동종업종")
				+ " 점포당 월평균 매출";
		String store = "우리 가게 월평균 매출(" + ("POS".equals(last.get("storeBasis")) ? "POS 기준" : "입금 기준") + ")";

		List<SummaryMetric> out = new ArrayList<>();
		change(out, "AREA_TREND_AREA_CHANGE", area, firstLabel, lastLabel, p.get("areaChangeRate"), from, to);
		change(out, "AREA_TREND_STORE_CHANGE", "우리 가게 월평균 매출", firstLabel, lastLabel,
				p.get("storeChangeRate"), from, to);
		money(out, "AREA_TREND_AREA_LAST", lastLabel + " " + area, p.get("areaLast"), lastFrom, lastTo);
		money(out, "AREA_TREND_STORE_LAST", lastLabel + " " + store, p.get("storeLast"), lastFrom, lastTo);
		count(out, "AREA_TREND_QUARTERS", "비교한 분기 수(" + firstLabel + "~" + lastLabel + ")",
				p.get("quarterCount"), from, to);
		return out;
	}

	private static List<SummaryMetric> expansion(Map<String, Object> p, LocalDate from, LocalDate to) {
		String industry = text(p.get("serviceIndustryName"), "동종업종");
		List<SummaryMetric> out = new ArrayList<>();
		int rank = 0;
		for (Map<String, Object> c : rows(p.get("candidates"))) {
			rank++;
			String label = "2호점 비교 " + rank + "위 " + text(c.get("label"), "후보");
			money(out, "AREA_EXPANSION_" + rank + "_PER_STORE", label + " " + industry + " 점포당 월평균 매출",
					c.get("perStoreMonthlySales"), from, to);
			count(out, "AREA_EXPANSION_" + rank + "_STORE_COUNT", label + " 같은 업종 점포 수",
					c.get("storeCount"), from, to);
		}
		money(out, "AREA_EXPANSION_OUR_PER_STORE", "우리 동네(" + text(p.get("ourDongName"), "우리 동네") + ") "
				+ industry + " 점포당 월평균 매출", p.get("ourPerStore"), from, to);
		count(out, "AREA_EXPANSION_MEDIAN_STORE_COUNT", "서울 " + industry + " 동별 점포 수 중앙값",
				p.get("medianStoreCount"), from, to);
		return out;
	}

	/** 변화율 — 크기만 값에 두고 방향은 라벨에 둔다. 사람은 "5% 줄었다" 라고 말하고 추출기는 그것을 +5 로 읽는다. */
	private static void change(List<SummaryMetric> out, String code, String what, String firstLabel,
			String lastLabel, Object value, LocalDate from, LocalDate to) {
		BigDecimal rate = value instanceof BigDecimal d ? d : value instanceof Number n ? new BigDecimal(n.toString()) : null;
		if (rate == null) {
			return;
		}
		String direction = rate.signum() > 0 ? "늘어난 비율" : rate.signum() < 0 ? "줄어든 비율" : "변화 없음(비율)";
		out.add(SummaryMetric.percent(code, what + "이 " + firstLabel + "보다 " + lastLabel + "에 " + direction,
				rate.abs().doubleValue(), from, to));
	}

	// ── 그래프 ────────────────────────────────────────────────

	/** 이 답변에 상권 인사이트 결과가 있으면 그 그래프를 붙인다. 이미 그래프가 있으면 그대로 둔다. */
	public static ChatAnswer attach(ChatAnswer answer, List<ToolResult> results) {
		if (answer.chart() != null) {
			return answer;
		}
		for (ToolResult result : results) {
			if (isInsight(result.toolCode()) && result.usable() && !result.payload().isEmpty()) {
				BalanceChart chart = chart(result.toolCode(), result.payload());
				if (chart != null) {
					return answer.withChart(chart);
				}
			}
		}
		return answer;
	}

	/** payload → 그래프. 값은 전부 Tool 이 확정한 값이다. 모양이 어긋나면 {@code null}. */
	static BalanceChart chart(ToolCode tool, Map<String, Object> p) {
		List<String> labels = new ArrayList<>();
		List<Long> perStore = new ArrayList<>();
		switch (tool) {
			case COMMERCIAL_AREA_RANKING -> {
				for (Map<String, Object> row : rows(p.get("rows"))) {
					labels.add(text(row.get("adminDongName"), ""));
					perStore.add(number(row.get("perStoreMonthlySales")));
				}
				Long position = number(p.get("position"));
				if (labels.isEmpty() || position == null) {
					return null;
				}
				return new BalanceChart(BalanceChart.AREA_RANKING, labels,
						List.of(new BalanceChart.Series("AREA_PER_STORE_SALES", PER_STORE_LABEL, perStore)),
						null, position.intValue() - 1);
			}
			case COMMERCIAL_AREA_TREND -> {
				List<Long> store = new ArrayList<>();
				for (Map<String, Object> q : rows(p.get("quarters"))) {
					labels.add(text(q.get("label"), ""));
					perStore.add(number(q.get("areaPerStore")));
					store.add(number(q.get("storeMonthly")));
				}
				if (labels.isEmpty()) {
					return null;
				}
				return new BalanceChart(BalanceChart.AREA_TREND, labels,
						List.of(new BalanceChart.Series("AREA_PER_STORE_SALES", PER_STORE_LABEL, perStore),
								new BalanceChart.Series("STORE_MONTHLY_SALES", STORE_MONTHLY_LABEL, store)),
						null, null);
			}
			case COMMERCIAL_AREA_EXPANSION -> {
				List<Long> counts = new ArrayList<>();
				for (Map<String, Object> c : rows(p.get("candidates"))) {
					labels.add(text(c.get("label"), ""));
					perStore.add(number(c.get("perStoreMonthlySales")));
					counts.add(number(c.get("storeCount")));
				}
				if (labels.isEmpty()) {
					return null;
				}
				labels.add("우리 동네 " + text(p.get("ourDongName"), ""));
				perStore.add(number(p.get("ourPerStore")));
				counts.add(number(p.get("ourStoreCount")));
				return new BalanceChart(BalanceChart.AREA_EXPANSION, labels,
						List.of(new BalanceChart.Series("AREA_PER_STORE_SALES", PER_STORE_LABEL, perStore),
								new BalanceChart.Series("AREA_STORE_COUNT", STORE_COUNT_LABEL, counts)),
						null, labels.size() - 1);
			}
			default -> {
				return null;
			}
		}
	}

	// ── 이어서 물어보기 ──────────────────────────────────────────

	/**
	 * 상권 답변 뒤 — 순위·추세·2호점 질문 중 방금 답하지 않은 것 (Spec). 추세는 내 가게 금융이 있어야 답할 수 있다.
	 *
	 * @param tool    방금 답한 상권 조회({@code COMMERCIAL_AREA_READ} 포함)
	 * @param payload 그 조회 결과 — 구·업종 이름만 쓴다
	 */
	static List<String> followUps(ToolCode tool, Map<String, Object> payload, boolean store) {
		String dong = payload.get("ourDongCode") != null ? String.valueOf(payload.get("ourDongCode"))
				: String.valueOf(payload.get("adminDongCode"));
		String gu = SeoulGu.name(dong);
		List<String> out = new ArrayList<>();
		if (tool != ToolCode.COMMERCIAL_AREA_RANKING) {
			out.add((gu == null ? "같은 구" : gu) + "에서 우리 동네는 몇 등이야?");
		}
		if (tool != ToolCode.COMMERCIAL_AREA_TREND && store) {
			out.add("동네 " + shortIndustry(payload.get("serviceIndustryName")) + " 시장이랑 우리 가게 추세 비교해줘");
		}
		if (tool != ToolCode.COMMERCIAL_AREA_EXPANSION) {
			out.add("2호점 내면 어디가 좋아?");
		}
		return List.copyOf(out);
	}

	/** {@code 한식음식점} → {@code 한식}. 이름이 없으면 {@code 같은 업종}. */
	private static String shortIndustry(Object name) {
		if (name == null || String.valueOf(name).isBlank()) {
			return "같은 업종";
		}
		String n = String.valueOf(name);
		return n.endsWith("음식점") && n.length() > 3 ? n.substring(0, n.length() - 3) : n;
	}

	// ── 공통 ─────────────────────────────────────────────────

	private static void money(List<SummaryMetric> out, String code, String label, Object value,
			LocalDate from, LocalDate to) {
		Long v = number(value);
		if (v != null) {
			out.add(SummaryMetric.money(code, label, v, from, to));
		}
	}

	private static void count(List<SummaryMetric> out, String code, String label, Object value,
			LocalDate from, LocalDate to) {
		Long v = number(value);
		if (v != null) {
			out.add(SummaryMetric.count(code, label, v, from, to));
		}
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> rows(Object value) {
		List<Map<String, Object>> out = new ArrayList<>();
		if (value instanceof List<?> list) {
			for (Object item : list) {
				if (item instanceof Map<?, ?> map) {
					out.add((Map<String, Object>) map);
				}
			}
		}
		return out;
	}

	private static Long number(Object value) {
		return value instanceof Number n ? n.longValue() : null;
	}

	private static String text(Object value, String fallback) {
		return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value);
	}

	private static LocalDate date(Object value) {
		if (value instanceof LocalDate d) {
			return d;
		}
		try {
			return value == null ? null : LocalDate.parse(String.valueOf(value));
		} catch (java.time.format.DateTimeParseException e) {
			return null;
		}
	}
}

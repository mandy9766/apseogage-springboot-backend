package com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure;

import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaStat;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.YearQuarter;
import com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure.JdbcCommercialAreaRepository;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 우리 동네 업종 vs 우리 가게 — 최근 분기(최대 {@value #MAX_QUARTERS}) 추세
 * (Spec 2026-09-27-chat-agent-and-area-insights — 상권 Tool 2).
 *
 * <p>가게 쪽은 {@link StoreFinancialReadTool}({@code FIN-I02})을 그대로 부른다 — {@code financial} 스키마를
 * 읽지 않는다 (CLAUDE.md §6). 한 번에 12개월까지라 구간을 나눠 부르고 합친다.
 *
 * <p>분기 월평균: 세 달 모두 POS 매출이 있으면 POS 기준, 아니면 세 달 모두 입금 매출이 있으면 입금 기준. 값은 0보다
 * 커야 하고(0원 달은 자료가 없는 달이다), 달이 Twin 기준 시점의 달보다 앞서야(끝난 달) 한다. <b>동네·가게 값이 모두
 * 있는 완결 분기</b>만 쓰고, 2개 미만이면 빈 결과다. 변화율은 첫 분기 → 마지막 분기, 소수 첫째 자리 반올림.
 */
@Component
public class CommercialAreaTrendTool extends CommercialAreaInsightTool {

	static final int MAX_QUARTERS = 6;
	private static final int MAX_MONTHS_PER_CALL = 12;

	/** 가게 월별 실적 조회. 금융 주소가 없으면 {@code null} — 그러면 추세를 만들 수 없다. */
	private final ReadOnlyTool financial;

	@Autowired
	public CommercialAreaTrendTool(JdbcCommercialAreaRepository repository, java.time.Clock clock,
			@Value("${apseogage.commercial-area.stale-after-quarters:3}") int staleAfterQuarters,
			ObjectProvider<StoreFinancialReadTool> financial) {
		this(repository, clock, staleAfterQuarters, financial.getIfAvailable());
	}

	/** 테스트가 가짜 금융 조회를 넣는다. */
	public CommercialAreaTrendTool(JdbcCommercialAreaRepository repository, java.time.Clock clock,
			int staleAfterQuarters, ReadOnlyTool financial) {
		super(repository, clock, staleAfterQuarters);
		this.financial = financial;
	}

	@Override
	public ToolCode code() {
		return ToolCode.COMMERCIAL_AREA_TREND;
	}

	@Override
	protected Map<String, Object> insight(AiRequestContext context, CommercialAreaStat ours) {
		if (financial == null) {
			return Map.of();
		}
		List<CommercialAreaStat> history = repository
				.findHistory(ours.adminDongCode(), ours.serviceIndustryCode(), MAX_QUARTERS).stream()
				.filter(s -> s.roundedMonthlySalesPerStore() != null)
				.toList();
		if (history.size() < 2) {
			return Map.of();
		}

		Store store = storeMonths(context, history.get(0).baseYearQuarter().periodFrom(),
				history.get(history.size() - 1).baseYearQuarter().periodTo());

		List<Map<String, Object>> quarters = new ArrayList<>();
		for (CommercialAreaStat area : history) {
			Map<String, Object> storeSide = store.quarterAverage(area.baseYearQuarter());
			if (storeSide == null) {
				continue;
			}
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("baseYearQuarter", area.baseYearQuarter().code());
			row.put("label", area.baseYearQuarter().koreanLabel());
			row.put("areaPerStore", area.roundedMonthlySalesPerStore());
			row.putAll(storeSide);
			quarters.add(row);
		}
		if (quarters.size() < 2) {
			return Map.of();
		}

		Map<String, Object> first = quarters.get(0);
		Map<String, Object> last = quarters.get(quarters.size() - 1);
		Map<String, Object> payload = evidence(ours, ours.adminDongCode(), ours.adminDongName(),
				YearQuarter.parse((String) first.get("baseYearQuarter")),
				YearQuarter.parse((String) last.get("baseYearQuarter")));
		payload.put("twinVersion", store.twinVersion);
		payload.put("quarters", List.copyOf(quarters));
		payload.put("areaChangeRate", rate((Long) first.get("areaPerStore"), (Long) last.get("areaPerStore")));
		payload.put("storeChangeRate", rate((Long) first.get("storeMonthly"), (Long) last.get("storeMonthly")));
		payload.put("areaLast", last.get("areaPerStore"));
		payload.put("storeLast", last.get("storeMonthly"));
		payload.put("quarterCount", quarters.size());
		return payload;
	}

	/** 첫 → 마지막 변화율(%). 부호를 남긴다 — 방향은 조립기가 라벨로 옮긴다. 첫 값이 0 이하면 {@code null}. */
	static BigDecimal rate(long first, long last) {
		if (first <= 0) {
			return null;
		}
		return BigDecimal.valueOf(last - first).multiply(BigDecimal.valueOf(100))
				.divide(BigDecimal.valueOf(first), 1, RoundingMode.HALF_UP);
	}

	/** 구간을 12개월 이하로 나눠 {@code FIN-I02} 를 부르고 달별로 합친다. 오늘 이후 달은 부르지 않는다. */
	private Store storeMonths(AiRequestContext context, LocalDate from, LocalDate to) {
		LocalDate end = to.isAfter(today()) ? today() : to;
		Store store = new Store();
		for (LocalDate start = from; !start.isAfter(end); start = start.plusMonths(MAX_MONTHS_PER_CALL)) {
			LocalDate chunkEnd = start.plusMonths(MAX_MONTHS_PER_CALL).minusDays(1);
			if (chunkEnd.isAfter(end)) {
				chunkEnd = end;
			}
			store.add(financial.read(context, Map.of("from", start.toString(), "to", chunkEnd.toString())));
		}
		return store;
	}

	/** 합친 가게 월별 실적. */
	private static final class Store {

		private final Map<YearMonth, Map<?, ?>> months = new HashMap<>();
		private YearMonth asOfMonth;
		private Object twinVersion;

		void add(Map<String, Object> payload) {
			if (payload == null || payload.isEmpty()) {
				return;
			}
			YearMonth asOf = month(payload.get("asOf"));
			if (asOf != null && (asOfMonth == null || asOf.isBefore(asOfMonth))) {
				asOfMonth = asOf;
			}
			twinVersion = payload.get("twinVersion");
			if (payload.get("monthly") instanceof List<?> rows) {
				for (Object row : rows) {
					if (row instanceof Map<?, ?> map && month(map.get("month")) != null) {
						months.put(month(map.get("month")), map);
					}
				}
			}
		}

		/** 분기의 가게 월평균과 기준. 완결이 아니면 {@code null}. */
		Map<String, Object> quarterAverage(YearQuarter quarter) {
			if (asOfMonth == null) {
				return null;
			}
			List<Map<?, ?>> rows = new ArrayList<>();
			for (int i = 0; i < YearQuarter.MONTHS_PER_QUARTER; i++) {
				YearMonth m = YearMonth.from(quarter.periodFrom()).plusMonths(i);
				Map<?, ?> row = months.get(m);
				if (row == null || !m.isBefore(asOfMonth)) {
					return null;
				}
				rows.add(row);
			}
			for (String key : List.of("posSales", "sales")) {
				List<Long> values = new ArrayList<>();
				for (Map<?, ?> row : rows) {
					if (row.get(key) instanceof Number n && n.longValue() > 0) {
						values.add(n.longValue());
					}
				}
				if (values.size() == YearQuarter.MONTHS_PER_QUARTER) {
					Map<String, Object> out = new LinkedHashMap<>();
					out.put("storeMonthly", average(values));
					out.put("storeBasis", "posSales".equals(key) ? "POS" : "DEPOSIT");
					return out;
				}
			}
			return null;
		}

		private static YearMonth month(Object value) {
			if (value == null) {
				return null;
			}
			String raw = String.valueOf(value).trim();
			try {
				return raw.length() >= 10 ? YearMonth.from(LocalDate.parse(raw.substring(0, 10)))
						: YearMonth.parse(raw);
			} catch (DateTimeParseException e) {
				return null;
			}
		}
	}
}

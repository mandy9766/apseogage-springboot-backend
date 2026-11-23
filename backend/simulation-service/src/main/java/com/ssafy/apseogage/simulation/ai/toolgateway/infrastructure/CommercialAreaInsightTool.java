package com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure;

import com.ssafy.apseogage.simulation.ai.commercialarea.domain.BusinessCommercialProfile;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaStat;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.SeoulGu;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.YearQuarter;
import com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure.JdbcCommercialAreaRepository;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 상권 인사이트 3종(순위·추세·2호점)의 공통 뼈대 (Spec 2026-09-27-chat-agent-and-area-insights).
 *
 * <p>{@link CommercialAreaReadTool} 과 같은 규칙을 따른다 — 기준 동·업종은 사업장 상권 프로필에서만 오고
 * (파라미터 없음, {@code BR-045}), 프로필·자료가 없으면 빈 {@code Map}(게이트가 {@code NO_DATA_AVAILABLE}),
 * 출처 증적은 같은 키로 싣는다. <b>순위·평균·중앙값·변화율·Top 5 는 여기서 확정한다</b> — AI 는 고르지 않는다.
 */
abstract class CommercialAreaInsightTool implements ReadOnlyTool {

	protected final JdbcCommercialAreaRepository repository;
	private final Clock clock;
	private final int staleAfterQuarters;

	protected CommercialAreaInsightTool(JdbcCommercialAreaRepository repository, Clock clock, int staleAfterQuarters) {
		this.repository = repository;
		this.clock = clock;
		this.staleAfterQuarters = staleAfterQuarters;
	}

	@Override
	public final Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
		Optional<BusinessCommercialProfile> profile = repository.findProfile(context.businessId());
		if (profile.isEmpty()) {
			return Map.of();
		}
		Optional<CommercialAreaStat> latest =
				repository.findLatest(profile.get().adminDongCode(), profile.get().serviceIndustryCode());
		if (latest.isEmpty() || latest.get().roundedMonthlySalesPerStore() == null) {
			return Map.of();
		}
		return insight(context, latest.get());
	}

	/** 우리 동·업종의 최신 분기({@code ours}, 점포당 값 있음)로 인사이트를 만든다. 못 만들면 빈 {@code Map}. */
	protected abstract Map<String, Object> insight(AiRequestContext context, CommercialAreaStat ours);

	@Override
	public Optional<CapabilityReason> warningFor(Map<String, Object> payload) {
		return "STALE".equals(payload.get("freshness"))
				? Optional.of(CapabilityReason.DATA_STALE)
				: Optional.empty();
	}

	protected LocalDate today() {
		return LocalDate.now(clock);
	}

	/**
	 * 출처 증적 — {@code ChatMetricAssembler} 가 {@link CommercialAreaReadTool} 과 같은 키로 읽는다.
	 *
	 * <p>{@code adminDongCode}·{@code adminDongName} 은 <b>이 근거가 다루는 지역</b>이다(순위 = 구, 2호점 = 서울,
	 * 추세 = 우리 동). 우리 동은 {@code ourDong*} 로 따로 싣는다.
	 */
	protected Map<String, Object> evidence(CommercialAreaStat ours, String regionCode, String regionName,
			YearQuarter from, YearQuarter to) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("adminDongCode", regionCode);
		payload.put("adminDongName", regionName);
		payload.put("ourDongCode", ours.adminDongCode());
		payload.put("ourDongName", ours.adminDongName());
		payload.put("guName", SeoulGu.name(ours.adminDongCode()));
		payload.put("serviceIndustryCode", ours.serviceIndustryCode());
		payload.put("serviceIndustryName", ours.serviceIndustryName());
		payload.put("baseYearQuarter", to.code());
		payload.put("periodFrom", from.periodFrom().toString());
		payload.put("periodTo", to.periodTo().toString());
		payload.put("provider", ours.dataset().provider());
		payload.put("dataset", ours.dataset().name());
		payload.put("datasetUrl", ours.dataset().url());
		payload.put("sourceUpdatedAt", ours.sourceUpdatedAt());
		payload.put("retrievedAt", OffsetDateTime.now(clock));
		payload.put("freshness",
				to.quartersUntil(YearQuarter.of(LocalDate.now(clock))) >= staleAfterQuarters ? "STALE" : "CURRENT");
		return payload;
	}

	/** 동 하나의 행 — 차트 라벨과 값. */
	protected static Map<String, Object> dongRow(CommercialAreaStat stat) {
		Map<String, Object> row = new LinkedHashMap<>();
		row.put("adminDongCode", stat.adminDongCode());
		row.put("adminDongName", stat.adminDongName());
		row.put("perStoreMonthlySales", stat.roundedMonthlySalesPerStore());
		row.put("storeCount", stat.storeCount());
		return row;
	}

	/** 원 단위 반올림 평균. */
	protected static long average(List<Long> values) {
		long sum = 0L;
		for (long v : values) {
			sum = Math.addExact(sum, v);
		}
		return BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(values.size()), 0, RoundingMode.HALF_UP)
				.longValueExact();
	}
}

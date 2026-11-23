package com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure;

import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaStat;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.SeoulGu;
import com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure.JdbcCommercialAreaRepository;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.time.Clock;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 2호점 후보 비교 — 서울 전체·같은 업종·최신 분기에서 경쟁이 덜하고 점포당 매출이 높은 동 Top 5
 * (Spec 2026-09-27-chat-agent-and-area-insights — 상권 Tool 3).
 *
 * <p>후보: 우리 동 제외, 점포 수 {@value #MIN_STORES} 이상, 점포 수가 그 업종 서울 동들의 중앙값 이하. 점포당 월평균
 * 매출 내림차순(같으면 행정동 코드 순) 상위 {@value #TOP}. 중앙값은 점포당 값이 있는 동(우리 동 포함)의 점포 수를
 * 정렬한 <b>아래쪽 중앙값</b>이다 — 지표가 건수(정수)라 평균을 내지 않는다.
 *
 * <p>추천이 아니라 비교다 (FR-AI-009). 매출과 경쟁 점포 수 두 기준만 본다는 것은 조립기가 한계로 밝힌다.
 */
@Component
public class CommercialAreaExpansionTool extends CommercialAreaInsightTool {

	static final int MIN_STORES = 3;
	static final int TOP = 5;

	/** 서울 행정동 코드 접두어. 순위의 구 코드처럼 조회 범위다. */
	private static final String SEOUL = "11";

	public CommercialAreaExpansionTool(JdbcCommercialAreaRepository repository, Clock clock,
			@Value("${apseogage.commercial-area.stale-after-quarters:3}") int staleAfterQuarters) {
		super(repository, clock, staleAfterQuarters);
	}

	@Override
	public ToolCode code() {
		return ToolCode.COMMERCIAL_AREA_EXPANSION;
	}

	@Override
	protected Map<String, Object> insight(AiRequestContext context, CommercialAreaStat ours) {
		List<CommercialAreaStat> valid = repository
				.findByIndustryAndQuarter(ours.serviceIndustryCode(), ours.baseYearQuarter(), SEOUL).stream()
				.filter(s -> s.roundedMonthlySalesPerStore() != null)
				.toList();
		if (valid.isEmpty()) {
			return Map.of();
		}
		List<Integer> counts = valid.stream().map(CommercialAreaStat::storeCount).sorted().toList();
		int median = counts.get((counts.size() - 1) / 2);

		List<CommercialAreaStat> top = valid.stream()
				.filter(s -> !s.adminDongCode().equals(ours.adminDongCode()))
				.filter(s -> s.storeCount() >= MIN_STORES && s.storeCount() <= median)
				.sorted(Comparator.comparing(CommercialAreaStat::roundedMonthlySalesPerStore).reversed()
						.thenComparing(CommercialAreaStat::adminDongCode))
				.limit(TOP)
				.toList();
		if (top.isEmpty()) {
			return Map.of();
		}

		Map<String, Object> payload = evidence(ours, SEOUL, "서울특별시", ours.baseYearQuarter(), ours.baseYearQuarter());
		payload.put("candidates", top.stream().map(CommercialAreaExpansionTool::candidate).toList());
		payload.put("ourPerStore", ours.roundedMonthlySalesPerStore());
		payload.put("ourStoreCount", ours.storeCount());
		payload.put("medianStoreCount", median);
		return payload;
	}

	/** 후보 한 곳. 라벨은 "마포구 서교동" — 구를 모르면 동 이름만. */
	private static Map<String, Object> candidate(CommercialAreaStat stat) {
		Map<String, Object> row = new LinkedHashMap<>(dongRow(stat));
		String gu = SeoulGu.name(stat.adminDongCode());
		row.put("guName", gu);
		row.put("label", gu == null ? stat.adminDongName() : gu + " " + stat.adminDongName());
		return row;
	}
}

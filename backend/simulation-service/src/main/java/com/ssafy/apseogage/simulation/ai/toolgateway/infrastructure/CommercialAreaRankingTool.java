package com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure;

import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaStat;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.SeoulGu;
import com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure.JdbcCommercialAreaRepository;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 같은 구·같은 업종·최신 분기의 동을 점포당 월평균 매출 내림차순으로 세운다
 * (Spec 2026-09-27-chat-agent-and-area-insights — 상권 Tool 1).
 *
 * <p>순위·전체 동 수·1위·구 평균(동별 점포당 값의 단순 평균)을 여기서 확정한다. 점포 수가 0·없는 동은
 * 점포당 값이 없어 순위에서 빠진다. 같은 값이면 행정동 코드 순이다.
 */
@Component
public class CommercialAreaRankingTool extends CommercialAreaInsightTool {

	public CommercialAreaRankingTool(JdbcCommercialAreaRepository repository, Clock clock,
			@Value("${apseogage.commercial-area.stale-after-quarters:3}") int staleAfterQuarters) {
		super(repository, clock, staleAfterQuarters);
	}

	@Override
	public ToolCode code() {
		return ToolCode.COMMERCIAL_AREA_RANKING;
	}

	@Override
	protected Map<String, Object> insight(AiRequestContext context, CommercialAreaStat ours) {
		String guCode = SeoulGu.code(ours.adminDongCode());
		String guName = SeoulGu.name(ours.adminDongCode());
		if (guName == null) {
			return Map.of();
		}
		List<CommercialAreaStat> ranked = repository
				.findByIndustryAndQuarter(ours.serviceIndustryCode(), ours.baseYearQuarter(), guCode).stream()
				.filter(s -> s.roundedMonthlySalesPerStore() != null)
				.sorted(Comparator.comparing(CommercialAreaStat::roundedMonthlySalesPerStore).reversed()
						.thenComparing(CommercialAreaStat::adminDongCode))
				.toList();

		int position = 0;
		for (int i = 0; i < ranked.size(); i++) {
			if (ranked.get(i).adminDongCode().equals(ours.adminDongCode())) {
				position = i + 1;
				break;
			}
		}
		if (position == 0) {
			return Map.of();
		}

		Map<String, Object> payload = evidence(ours, guCode, guName, ours.baseYearQuarter(), ours.baseYearQuarter());
		payload.put("rows", ranked.stream().map(CommercialAreaInsightTool::dongRow).toList());
		payload.put("position", position);
		payload.put("total", ranked.size());
		payload.put("ourPerStore", ours.roundedMonthlySalesPerStore());
		payload.put("topPerStore", ranked.get(0).roundedMonthlySalesPerStore());
		payload.put("topDongName", ranked.get(0).adminDongName());
		payload.put("guAverage", average(ranked.stream().map(CommercialAreaStat::roundedMonthlySalesPerStore).toList()));
		return payload;
	}
}

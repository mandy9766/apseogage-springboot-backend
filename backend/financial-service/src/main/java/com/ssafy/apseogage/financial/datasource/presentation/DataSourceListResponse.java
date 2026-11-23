package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.datasource.application.DataSourceListView;
import com.ssafy.apseogage.financial.datasource.domain.AnalysisReadiness;
import java.util.List;

/**
 * DS-01 응답 전체.
 *
 * <p>소스가 0건이면 {@code sources} 가 빈 배열이다. <b>404 가 아니다</b> —
 * 정상 신규 사업장이고, "사업장이 없다" 는 Gateway 가 판정한다 (OI-025).
 */
public record DataSourceListResponse(
		List<DataSourceResponse> sources,
		ReadinessResponse analysisReadiness) {

	public static DataSourceListResponse of(DataSourceListView view) {
		return new DataSourceListResponse(
				view.sources().stream().map(DataSourceResponse::listItem).toList(),
				ReadinessResponse.of(view.analysisReadiness()));
	}

	/**
	 * 분석 준비도.
	 *
	 * @param missing 누락 데이터 안내. 계약이 필수 O 라 없으면 빈 배열이다.
	 *        계약 밖 소스를 제외했으면 "표시할 수 없는 소스 N건" 이 여기 들어온다 (OI-032)
	 */
	public record ReadinessResponse(
			boolean ready,
			List<String> missing,
			String confidenceLevel,
			String reason) {

		static ReadinessResponse of(AnalysisReadiness readiness) {
			return new ReadinessResponse(readiness.ready(), readiness.missing(),
					readiness.confidenceLevel().name(), readiness.reason());
		}
	}
}

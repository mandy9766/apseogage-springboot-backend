package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.datasource.domain.AnalysisReadiness;
import java.util.List;

/**
 * DS-01 응답 전체.
 *
 * <p>소스가 0건이면 {@code sources} 가 빈 배열이고 {@code analysisReadiness.ready} 가
 * {@code false} 다. <b>404 가 아니다</b> — 정상 신규 사업장이다.
 */
public record DataSourceListView(List<DataSourceView> sources, AnalysisReadiness analysisReadiness) {

	public DataSourceListView {
		sources = sources == null ? List.of() : List.copyOf(sources);
	}
}

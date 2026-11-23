package com.ssafy.apseogage.simulation.engine.domain;

import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/**
 * 월별 위험 지표의 평가 구간·해상도 (SIM-02·TWIN-05 {@code monthlyRisk.riskBasis}).
 *
 * <p>{@code resolution}이 실제로 {@code MONTHLY}임을 결과 자체가 증명하게 한다 — 이 필드가
 * 없으면 "일별 지표와 합치거나 덮어쓰지 않는다"(BR-008)는 타입 분리로만 보장되고, 응답을
 * 받는 쪽은 이 결과가 어떤 해상도인지 **스스로 확인할 방법이 없다.**
 *
 * @param from 평가 구간 시작 (기준월)
 * @param to 평가 구간 끝 ({@code from + 11})
 * @param resolution 해상도. 이 타입은 항상 {@code "MONTHLY"}
 * @param limitations 월중 위험 판정 한계를 포함한 한계 목록
 */
public record MonthlyRiskBasis(YearMonth from, YearMonth to, String resolution, List<String> limitations) {

	public MonthlyRiskBasis {
		Objects.requireNonNull(from, "from");
		Objects.requireNonNull(to, "to");
		Objects.requireNonNull(resolution, "resolution");
		Objects.requireNonNull(limitations, "limitations");
		limitations = List.copyOf(limitations);
	}
}

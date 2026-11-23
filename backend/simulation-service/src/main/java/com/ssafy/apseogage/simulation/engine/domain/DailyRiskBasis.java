package com.ssafy.apseogage.simulation.engine.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 일별 위험 지표의 평가 구간·해상도 (SIM-02·SIM-03·TWIN-05 {@code dailyRisk.riskBasis}).
 *
 * <p>{@link MonthlyRiskBasis}와 같은 이유로 존재한다 — {@code resolution}이 실제로 {@code DAILY}임을
 * 결과 자체가 증명하게 해, "일별 지표와 월별 지표를 합치거나 덮어쓰지 않는다"(BR-008)는 타입 분리를
 * 응답을 받는 쪽에서도 스스로 확인할 수 있게 한다.
 *
 * @param from 평가 구간 시작 (기준일)
 * @param to 평가 구간 끝 ({@code from + 29일})
 * @param resolution 해상도. 이 타입은 항상 {@code "DAILY"}
 * @param limitations 일중 위험 판정 한계를 포함한 한계 목록
 */
public record DailyRiskBasis(LocalDate from, LocalDate to, String resolution, List<String> limitations) {

	public DailyRiskBasis {
		Objects.requireNonNull(from, "from");
		Objects.requireNonNull(to, "to");
		Objects.requireNonNull(resolution, "resolution");
		Objects.requireNonNull(limitations, "limitations");
		limitations = List.copyOf(limitations);
	}
}

package com.ssafy.apseogage.simulation.ai.plannarration.application;

import com.ssafy.apseogage.simulation.ai.plannarration.domain.PlanFacts;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 추천안을 <b>인용 가능한 확정 수치·시점</b>으로 바꾼다 ({@code S15P21A308-296}).
 *
 * <p>이 목록이 두 곳에 쓰인다 — LLM 에게 보내는 Safe Context("이 숫자만 써라")와 돌아온
 * 문장의 교차검증("이 숫자가 아니면 버린다"). <b>같은 목록이어야 한다.</b>
 *
 * <h2>일부러 빼는 세 값</h2>
 *
 * <p>{@code OPT-02} {@code plans[].metrics} 에는 여섯 개가 있지만 여기 싣는 것은 둘뿐이다.
 *
 * <pre>
 * minimumBalance          싣는다 — 후보 Engine 결과다
 * safetyMargin            싣는다 — 후보 Engine 결과다
 * additionalFinanceCost   빼다 — 항상 0. 계산 근거가 없을 때의 기본값이다
 * scheduleDelayDays       빼다 — 같음
 * newDebt                 빼다 — 같음
 * </pre>
 *
 * <p><b>교차검증으로는 막을 수 없다.</b> 0 을 주고 모델이 "추가 비용 없이"라고 쓰면,
 * 대조 대상에 0 이 있으므로 검증은 통과시킨다. 참이 아니라 미측정인데 참으로 나간다.
 * 검증이 막지 못하는 거짓은 <b>입력에서 빼는 수밖에 없다</b> (Spec 설계 2).
 */
@Component
public class PlanNarrationFacts {

	/**
	 * 금액 지표.
	 *
	 * <p><b>0원도 넣는다.</b> 안전마진이 0 인 것은 값이고 모델이 인용해야 한다. 빼면
	 * 모델이 그 숫자를 쓸 때 근거가 없어 폐기된다.
	 */
	public List<SummaryMetric> metrics(PlanFacts plan, LocalDate baseMonth) {
		return List.of(
				SummaryMetric.money("PLAN_MINIMUM_BALANCE", "추천안 적용 시 최저 잔액",
						plan.minimumBalance(), baseMonth, baseMonth),
				SummaryMetric.money("PLAN_SAFETY_MARGIN", "추천안 적용 시 안전마진",
						plan.safetyMargin(), baseMonth, baseMonth));
	}

	/**
	 * 시점.
	 *
	 * <p><b>{@code null} 인 시점도 목록에 넣는다.</b> {@code date} 가 {@code null} 이면
	 * "그런 시점이 없다"는 뜻이고, 검증기는 그것을 근거로 "모델이 없는 날짜를 지어냈다"를
	 * 판정한다. 목록에서 빼면 그 판정을 못 한다.
	 */
	public List<SummaryTimepoint> timepoints(PlanFacts plan) {
		return List.of(new SummaryTimepoint(
				"PLAN_FIRST_CASH_GAP_AT", "추천안 적용 시 자금 부족 시작", plan.firstCashGapAt()));
	}
}

package com.ssafy.apseogage.simulation.ai.explanation.application;

import com.ssafy.apseogage.simulation.ai.explanation.domain.CauseContribution;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ResultFacts;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 결과 행을 <b>인용 가능한 확정 수치·시점</b>으로 바꾼다.
 *
 * <p>이 목록이 두 곳에 쓰인다.
 *
 * <ol>
 *   <li>LLM 에게 보내는 Safe Context — "이 숫자만 써라"
 *   <li>돌아온 문장의 교차검증 — "이 숫자가 아니면 버린다"
 * </ol>
 *
 * <p><b>같은 목록이어야 한다.</b> 둘을 따로 만들면 LLM 에게 준 값과 대조하는 값이
 * 달라져, 모델이 지시대로 썼는데도 폐기되는 오탐이 생긴다.
 *
 * <p><b>기간을 결과의 기준월로 통일한다.</b> 시뮬레이션 결과의 금액은 특정 달의 값이
 * 아니라 계획 전체 기간의 집계다. 지표마다 다른 기간을 붙이면 검증에는 영향이 없지만
 * 화면이 "8월 최대 부족액" 처럼 잘못 읽는다.
 */
@Component
public class ExplanationFacts {

	/**
	 * 금액 지표.
	 *
	 * <p><b>0원도 넣는다.</b> 부족액이 0 인 것은 "부족이 없다"는 뜻이고 모델이 인용해야
	 * 할 값이다. 빼버리면 모델이 "부족액은 0원입니다" 라고 쓸 때 근거가 없어 폐기된다.
	 */
	public List<SummaryMetric> metrics(ResultFacts facts) {
		LocalDate from = facts.baseMonth();
		LocalDate to = facts.baseMonth();

		List<SummaryMetric> out = new ArrayList<>(4);
		out.add(SummaryMetric.money("MINIMUM_BALANCE", "최저 잔액",
				facts.minimumBalance(), from, to));
		out.add(SummaryMetric.money("MAXIMUM_SHORTFALL", "최대 부족액",
				facts.maximumShortfall(), from, to));
		out.add(SummaryMetric.money("SAFETY_MARGIN", "안전마진",
				facts.safetyMargin(), from, to));
		out.add(SummaryMetric.money("ENDING_BALANCE", "기말 잔액",
				facts.endingBalance(), from, to));

		// 원인 금액도 인용 대상이다. 여기 없으면 모델이 원인을 말할 때마다 폐기된다.
		//
		// 번호는 <b>원인의 순번</b>이다. 한동안 out.size()(= 목록에서의 위치)를 썼는데,
		// 그러면 앞에 기본 지표를 하나 추가하는 순간 같은 원인의 코드가 통째로 밀린다.
		// SummaryMetric 의 code 는 "프런트가 분기하는 안정적인 식별자" 로 정의돼 있고
		// (AI-06 계약의 metrics[].code 도 "안정적인 지표 코드"다), 재생성 요청에 실리는
		// mismatchedCodes 도 이 값이다 — 위치에 묶어 두면 둘 다 흔들린다.
		List<CauseContribution> causes = facts.causes();
		for (int i = 0; i < causes.size(); i++) {
			CauseContribution cause = causes.get(i);
			out.add(SummaryMetric.money(
					"CAUSE_IMPACT_" + i, cause.label(), cause.impactAmount(), from, to));
		}

		// 개선안 숫자도 확정 수치다 (S15P21A308-420, Spec 설계 4).
		//
		// 여기 싣지 않고 프롬프트로만 주면 모델이 개선 효과를 지어내도 교차검증이 잡지
		// 못한다 — 대조 목록에 없는 숫자는 "근거 없는 값" 으로 폐기되거나, 반대로 아예
		// 검사되지 않는다. 둘 다 틀렸다.
		//
		// 기준 쪽도 **월별** 최저 잔액을 함께 싣는다. 후보의 minimumBalance 는 월별 축인데
		// 위의 MINIMUM_BALANCE 는 일별 30일 축이라, 두 값을 한 문장에서 비교하면 해상도가
		// 다른 값을 견주게 된다 (OQ-035 재발 · Spec 설계 3).
		if (facts.suggestion() != null) {
			out.add(SummaryMetric.money("IMPROVED_MINIMUM_BALANCE", "개선안 적용 시 최저 잔액",
					facts.suggestion().improvedMinimumBalance(), from, to));
			if (facts.minimumMonthEndBalance() != null) {
				out.add(SummaryMetric.money("MINIMUM_MONTH_END_BALANCE", "월별 최저 잔액",
						facts.minimumMonthEndBalance(), from, to));
			}
		}

		return List.copyOf(out);
	}

	/**
	 * 시점.
	 *
	 * <p><b>{@code null} 인 시점도 목록에 넣는다.</b> {@link SummaryTimepoint} 의
	 * {@code date} 가 {@code null} 이면 "그런 시점이 없다"는 뜻이고, 검증기는 그것을
	 * 근거로 "모델이 없는 날짜를 지어냈다"를 판정한다. 목록에서 빼면 그 판정을 못 한다.
	 */
	public List<SummaryTimepoint> timepoints(ResultFacts facts) {
		// 라벨은 모델이 문장에 옮겨 쓰는 말이다. 화면이 쓰는 "최소 유지 잔액" 으로 맞춘다
		// ("예비비 소진" 은 화면에 없는 말이다 — Spec 2026-09-26-ai-answer-polish 3).
		return List.of(
				new SummaryTimepoint("FIRST_CASH_GAP_AT", "잔액이 모자라기 시작하는 날",
						facts.firstCashGapAt()),
				new SummaryTimepoint("CASH_GAP_RECOVERY_AT", "모자란 잔액이 다시 채워지는 날",
						facts.cashGapRecoveryAt()),
				new SummaryTimepoint("FIRST_RESERVE_BREACH_AT", "최소 유지 잔액 아래로 내려가는 날",
						facts.firstReserveBreachAt()),
				new SummaryTimepoint("RESERVE_RECOVERY_AT", "최소 유지 잔액을 되찾는 날",
						facts.reserveRecoveryAt()),
				new SummaryTimepoint("MINIMUM_BALANCE_AT", "가장 빠듯한 날(최저 잔액)",
						facts.minimumBalanceAt()));
	}
}

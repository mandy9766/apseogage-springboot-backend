package com.ssafy.apseogage.simulation.engine.domain;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * 운영 유형 정책 Snapshot (BE-024, Spec 2026-09-11-dashboard-goal-metrics, FR-SCN-027, BR-040;
 * BE-047, Spec 2026-09-21-keep-reserve-net-cashflow-goal — V7 순현금 유보 목표).
 *
 * <p><b>V6</b>({@code policyVersion=V6_20260908}): {@code KEEP_RESERVE}는 기본 예상 월매출 ×
 * 확인한 비율을 <b>월말 현금 보유 목표</b>로 쓴다({@code basis=BASELINE_REVENUE},
 * {@code targetMetric=MONTH_END_CASH_BALANCE}).
 *
 * <p><b>V7</b>({@code policyVersion=V7_20260921}): {@code KEEP_RESERVE}는 기준 월 순현금흐름 ×
 * 비율을 <b>그 달 순현금 유보 목표</b>로 쓴다({@code basis=BASELINE_NET_CASHFLOW},
 * {@code targetMetric=MONTH_NET_CASHFLOW}). 보유 현금이 넉넉하면 목표가 자동 달성돼 순위가
 * 무의미해지는 문제(2026-09-21 실측)를 고친다 — {@link MonthlyGoals} §계산식 참조.
 *
 * <p><b>V8</b>({@code policyVersion=V8_20260924}): 목표 식은 V7과 같고, <b>{@code MAX_REVENUE}도
 * 비율을 받는다</b>(FR-SCN-027, BR-046, Spec 2026-09-24-search-v2-reduction-and-top10-ranking §1).
 * 최고 매출형으로 실행해도 지키기형 순위와 탐색공간 축소가 같은 목표선을 쓰기 위해서다.
 *
 * <p>V6·V7의 {@code MAX_REVENUE}는 비율 항이 없다. 이 값 자체는
 * {@link SimulationEngine#runMonthly}의 {@code entries}에 어떤 영향도 주지 않는다(FR-SCN-028) —
 * {@link MonthlyGoals}가 이 정책으로 목표 12칸을 만들어 평가선으로만 쓴다.
 *
 * <p><b>두 버전의 리터럴을 섞을 수 없다</b> — {@code V7} + {@code BASELINE_REVENUE} 같은 조합은
 * 거부한다. 이미 저장된 {@code V6} 시나리오의 점수가 새 규칙으로 말없이 바뀌면 안 되므로, 버전별
 * 세 리터럴({@code basis}·{@code targetMetric}·{@code policyVersion})은 항상 함께 다닌다.
 *
 * <p>V2 {@code scenario_version_operating_policy_ck} 제약과 같은 규칙을 타입으로도 강제한다 —
 * DB CHECK가 이미 거부하는 값이 계산 경로에 들어오지 않게 한다.
 *
 * @param profileType KEEP_RESERVE / MAX_REVENUE
 * @param reserveRatio V8은 두 유형 모두 0.10~0.70 필수. V6·V7은 KEEP_RESERVE면 0.10~0.70 필수,
 *     MAX_REVENUE면 null 필수
 * @param basis 목표 산정 기준. V6: {@code BASELINE_REVENUE}. V7·V8: {@code BASELINE_NET_CASHFLOW}
 * @param targetMetric 목표 지표. V6: {@code MONTH_END_CASH_BALANCE}. V7·V8: {@code MONTH_NET_CASHFLOW}
 * @param policyVersion 결과·구형 입력 이행 식별 버전. {@code V6_20260908}·{@code V7_20260921}·{@code V8_20260924}
 */
public record OperatingPolicy(
		ProfileType profileType,
		BigDecimal reserveRatio,
		String basis,
		String targetMetric,
		String policyVersion) {

	public static final BigDecimal MIN_RESERVE_RATIO = new BigDecimal("0.10");
	public static final BigDecimal MAX_RESERVE_RATIO = new BigDecimal("0.70");

	/** V2 {@code scenario_version_operating_policy_ck}가 요구하는 고정 리터럴 (BE-032 REVIEW HIGH-1). */
	public static final String BASIS_BASELINE_REVENUE = "BASELINE_REVENUE";
	public static final String TARGET_METRIC_MONTH_END_CASH_BALANCE = "MONTH_END_CASH_BALANCE";
	public static final String POLICY_VERSION_V6_20260908 = "V6_20260908";

	/** V29 {@code scenario_version_operating_policy_ck} 확장이 허용하는 V7 리터럴 (BE-047). */
	public static final String BASIS_BASELINE_NET_CASHFLOW = "BASELINE_NET_CASHFLOW";
	public static final String TARGET_METRIC_MONTH_NET_CASHFLOW = "MONTH_NET_CASHFLOW";
	public static final String POLICY_VERSION_V7_20260921 = "V7_20260921";

	/** V30 {@code scenario_version_operating_policy_ck} 확장이 허용하는 V8 리터럴 — basis·targetMetric 은 V7과 같다. */
	public static final String POLICY_VERSION_V8_20260924 = "V8_20260924";

	public OperatingPolicy {
		Objects.requireNonNull(profileType, "profileType");
		Objects.requireNonNull(basis, "basis");
		Objects.requireNonNull(targetMetric, "targetMetric");
		Objects.requireNonNull(policyVersion, "policyVersion");

		// BE-032 REVIEW HIGH-1 — basis/targetMetric/policyVersion 는 계약상 상수다. requireNonNull 만으로는
		// 임의 문자열이 통과해 toJson() 의 손조립 JSON에 그대로 이스케이프 없이 들어간다. 값 자체를 고정
		// 리터럴로 강제하면 따옴표·중복 키를 심을 자유도가 애초에 없어진다 — DB CHECK 이전에 여기서 막는다.
		//
		// BE-047 — 이제 리터럴 조합이 둘이다(V6/V7). 셋 다 같은 버전 것이어야 한다 — 섞이면
		// 이미 저장된 V6 시나리오가 새 규칙으로 재해석될 길이 열린다.
		boolean isV6 = BASIS_BASELINE_REVENUE.equals(basis)
				&& TARGET_METRIC_MONTH_END_CASH_BALANCE.equals(targetMetric)
				&& POLICY_VERSION_V6_20260908.equals(policyVersion);
		boolean netCashflowLiterals = BASIS_BASELINE_NET_CASHFLOW.equals(basis)
				&& TARGET_METRIC_MONTH_NET_CASHFLOW.equals(targetMetric);
		boolean isV7 = netCashflowLiterals && POLICY_VERSION_V7_20260921.equals(policyVersion);
		boolean isV8 = netCashflowLiterals && POLICY_VERSION_V8_20260924.equals(policyVersion);
		if (!isV6 && !isV7 && !isV8) {
			throw new IllegalArgumentException(
					"basis/targetMetric/policyVersion 조합이 V6(" + BASIS_BASELINE_REVENUE + "/"
							+ TARGET_METRIC_MONTH_END_CASH_BALANCE + "/" + POLICY_VERSION_V6_20260908
							+ ") 또는 V7·V8(" + BASIS_BASELINE_NET_CASHFLOW + "/" + TARGET_METRIC_MONTH_NET_CASHFLOW
							+ "/" + POLICY_VERSION_V7_20260921 + "|" + POLICY_VERSION_V8_20260924
							+ ") 중 하나로 맞아떨어져야 한다: basis=" + basis
							+ ", targetMetric=" + targetMetric + ", policyVersion=" + policyVersion);
		}

		// V8 — 두 유형 모두 비율이 필수다. V6·V7 저장분은 옛 규칙 그대로 읽는다(MAX_REVENUE null).
		if (profileType == ProfileType.KEEP_RESERVE || isV8) {
			if (reserveRatio == null) {
				throw new IllegalArgumentException(profileType + "(" + policyVersion + ") 는 reserveRatio 가 필수다");
			}
			if (reserveRatio.compareTo(MIN_RESERVE_RATIO) < 0 || reserveRatio.compareTo(MAX_RESERVE_RATIO) > 0) {
				throw new IllegalArgumentException(
						"reserveRatio 는 0.10~0.70 이어야 한다: " + reserveRatio);
			}
		} else if (reserveRatio != null) {
			throw new IllegalArgumentException("MAX_REVENUE 는 reserveRatio 가 null 이어야 한다: " + reserveRatio);
		}
	}

	/** BR-040 — 기본 예측과 사용자 효과 가정은 바꾸지 않는 두 운영 유형. */
	public enum ProfileType {
		KEEP_RESERVE,
		MAX_REVENUE
	}

	/**
	 * {@code true}면 목표 분모·비교 대상이 순현금흐름이다(V7·V8). {@code false}면 월말 누적 잔액
	 * 기준(V6)이다. {@link MonthlyGoals}·{@link GoalEvaluation}이 이 값으로 계산식을 가른다.
	 */
	public boolean isNetCashflowGoal() {
		return POLICY_VERSION_V7_20260921.equals(policyVersion) || POLICY_VERSION_V8_20260924.equals(policyVersion);
	}

	/**
	 * {@code scenario_version.operating_policy} 저장용 JSON (BE-032,
	 * Spec 2026-09-14-be032-operating-policy-and-card-schedule-storage).
	 *
	 * <p>V2 {@code scenario_version_operating_policy_ck}가 요구하는 5개 키
	 * ({@code profileType}·{@code reserveRatio}·{@code basis}·{@code targetMetric}·
	 * {@code policyVersion})만 채운다. {@code basis}·{@code targetMetric}·{@code policyVersion}은
	 * canonical 생성자가 고정 리터럴로만 강제하므로(REVIEW HIGH-1) 이 문자열 연결에 따옴표·중복 키가
	 * 섞일 수 없다 — 객체가 존재한다는 사실 자체가 이미 안전한 값임을 보장한다. {@code toJson()}이
	 * Jackson 대신 손으로 조립하는 이유는 {@code application.yml}의
	 * {@code spring.jackson.default-property-inclusion: non_null} 때문이다 — ObjectMapper로 바꾸면
	 * {@code MAX_REVENUE}의 {@code reserveRatio":null} 키 자체가 생략되어 V2 CHECK의
	 * {@code ?& ARRAY[...'reserveRatio'...]} 조건에 걸려 저장이 항상 실패한다.
	 */
	public String toJson() {
		String ratio = reserveRatio == null ? "null" : reserveRatio.toPlainString();
		return "{\"profileType\":\"" + profileType + "\",\"reserveRatio\":" + ratio
				+ ",\"basis\":\"" + basis + "\",\"targetMetric\":\"" + targetMetric
				+ "\",\"policyVersion\":\"" + policyVersion + "\"}";
	}
}

package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link OperatingPolicy} — BE-024, Spec 2026-09-11-dashboard-goal-metrics, FR-SCN-027, BR-040.
 */
class OperatingPolicyTest {

	@Test
	@DisplayName("KEEP_RESERVE 는 reserveRatio 0.10~0.70 이면 생성된다")
	void keepReserveWithinRangeIsValid() {
		OperatingPolicy policy = new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				new BigDecimal("0.30"), "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
		assertThat(policy.reserveRatio()).isEqualByComparingTo("0.30");
	}

	@Test
	@DisplayName("MAX_REVENUE 는 reserveRatio 가 null 이어야 한다")
	void maxRevenueRequiresNullRatio() {
		OperatingPolicy policy = new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE,
				null, "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
		assertThat(policy.reserveRatio()).isNull();
	}

	@Test
	@DisplayName("reserveRatio 가 0.09 면 거부한다")
	void ratioBelowMinimumRejected() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				new BigDecimal("0.09"), "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("reserveRatio 가 0.71 이면 거부한다")
	void ratioAboveMaximumRejected() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				new BigDecimal("0.71"), "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("KEEP_RESERVE 인데 reserveRatio 가 null 이면 거부한다")
	void keepReserveNullRatioRejected() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				null, "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("MAX_REVENUE 인데 reserveRatio 가 null 이 아니면 거부한다")
	void maxRevenueNonNullRatioRejected() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE,
				new BigDecimal("0.30"), "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	// --- REVIEW HIGH-1 — basis/targetMetric/policyVersion 는 고정 리터럴만 허용한다.
	// toJson() 이 이 값들을 이스케이프 없이 문자열 연결하므로, 임의 값을 record 생성 시점에
	// 막아야 저장 단계에서 따옴표·중복 키를 심는 JSON 인젝션이 원천 불가능해진다. ---

	@Test
	@DisplayName("basis 가 BASELINE_REVENUE 가 아니면 거부한다")
	void wrongBasisRejected() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE,
				null, "OTHER_BASIS", "MONTH_END_CASH_BALANCE", "V6_20260908"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("basis 에 따옴표·중복 키를 심어도 거부한다 (JSON 인젝션 시도)")
	void basisWithInjectedJsonRejected() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE,
				null, "BASELINE_REVENUE\",\"profileType\":\"KEEP_RESERVE", "MONTH_END_CASH_BALANCE", "V6_20260908"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("targetMetric 이 MONTH_END_CASH_BALANCE 가 아니면 거부한다")
	void wrongTargetMetricRejected() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE,
				null, "BASELINE_REVENUE", "OTHER_METRIC", "V6_20260908"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("policyVersion 이 V6_20260908 이 아니면 거부한다")
	void wrongPolicyVersionRejected() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE,
				null, "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V5_OLD"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	// --- BE-047, Spec 2026-09-21-keep-reserve-net-cashflow-goal — V7 순현금 유보 리터럴 ---

	@Test
	@DisplayName("V7 리터럴 조합(BASELINE_NET_CASHFLOW/MONTH_NET_CASHFLOW/V7_20260921)은 생성된다")
	void v7LiteralComboIsValid() {
		OperatingPolicy policy = new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				new BigDecimal("0.30"), "BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V7_20260921");
		assertThat(policy.isNetCashflowGoal()).isTrue();
	}

	@Test
	@DisplayName("V6 리터럴 조합은 isNetCashflowGoal=false 다")
	void v6ComboIsNotNetCashflowGoal() {
		OperatingPolicy policy = new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				new BigDecimal("0.30"), "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
		assertThat(policy.isNetCashflowGoal()).isFalse();
	}

	/**
	 * <b>두 버전의 리터럴을 섞을 수 없다.</b> 섞이면 이미 저장된 V6 시나리오가 새 규칙으로
	 * 재해석될 길이 열린다 — basis·targetMetric·policyVersion 은 항상 같은 버전 것이어야 한다.
	 */
	@Test
	@DisplayName("V7 policyVersion 인데 V6 basis/targetMetric 이면 거부한다 (버전 혼용 금지)")
	void mixedV7VersionWithV6BasisRejected() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				new BigDecimal("0.30"), "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V7_20260921"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("V6 policyVersion 인데 V7 basis/targetMetric 이면 거부한다 (버전 혼용 금지)")
	void mixedV6VersionWithV7BasisRejected() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				new BigDecimal("0.30"), "BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V6_20260908"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("basis 만 V7 이고 targetMetric·policyVersion 은 V6 이면 거부한다 (반쪽 혼용)")
	void partiallyMixedComboRejected() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				new BigDecimal("0.30"), "BASELINE_NET_CASHFLOW", "MONTH_END_CASH_BALANCE", "V6_20260908"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("V7 도 reserveRatio 0.10~0.70 범위를 그대로 지킨다")
	void v7StillEnforcesRatioRange() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				new BigDecimal("0.09"), "BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V7_20260921"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("toJson() 은 V7 리터럴도 그대로 담는다")
	void toJsonContainsV7Literals() {
		OperatingPolicy policy = new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				new BigDecimal("0.30"), "BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V7_20260921");
		assertThat(policy.toJson()).isEqualTo(
				"{\"profileType\":\"KEEP_RESERVE\",\"reserveRatio\":0.30,\"basis\":\"BASELINE_NET_CASHFLOW\","
						+ "\"targetMetric\":\"MONTH_NET_CASHFLOW\",\"policyVersion\":\"V7_20260921\"}");
	}

	// --- toJson() 왕복 확인 ---

	@Test
	@DisplayName("toJson() 은 KEEP_RESERVE 의 5개 키를 정확히 담는다")
	void toJsonContainsAllFiveKeysForKeepReserve() {
		OperatingPolicy policy = new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				new BigDecimal("0.30"), "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
		assertThat(policy.toJson()).isEqualTo(
				"{\"profileType\":\"KEEP_RESERVE\",\"reserveRatio\":0.30,\"basis\":\"BASELINE_REVENUE\","
						+ "\"targetMetric\":\"MONTH_END_CASH_BALANCE\",\"policyVersion\":\"V6_20260908\"}");
	}

	@Test
	@DisplayName("toJson() 은 MAX_REVENUE 의 reserveRatio 를 null 로 명시한다")
	void toJsonKeepsExplicitNullReserveRatioForMaxRevenue() {
		OperatingPolicy policy = new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE,
				null, "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
		assertThat(policy.toJson()).contains("\"reserveRatio\":null");
	}

	// ── V8 (2026-09-24, FR-SCN-027 · BR-046) — 두 유형 모두 비율 필수 ──

	@Test
	@DisplayName("V8 은 KEEP_RESERVE·MAX_REVENUE 모두 비율을 받고 순현금 목표로 판정한다")
	void v8AcceptsRatioForBothProfiles() {
		for (OperatingPolicy.ProfileType type : OperatingPolicy.ProfileType.values()) {
			OperatingPolicy policy = new OperatingPolicy(type, new BigDecimal("0.30"),
					"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V8_20260924");
			assertThat(policy.isNetCashflowGoal()).isTrue();
			assertThat(policy.toJson()).contains("\"reserveRatio\":0.30", "\"policyVersion\":\"V8_20260924\"");
		}
	}

	@Test
	@DisplayName("V8 MAX_REVENUE 의 비율 null 은 거부한다")
	void v8MaxRevenueNullRatioRejected() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE, null,
				"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V8_20260924"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("V8 도 비율 범위 0.10~0.70 을 지킨다")
	void v8EnforcesRatioRange() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE, new BigDecimal("0.71"),
				"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V8_20260924"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("V7 MAX_REVENUE 는 옛 규칙 그대로 비율이 있으면 거부한다 — 저장분 검증을 바꾸지 않는다")
	void v7MaxRevenueStillRequiresNullRatio() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE, new BigDecimal("0.30"),
				"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V7_20260921"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("V8 버전에 V6 리터럴을 섞으면 거부한다")
	void v8WithV6BasisRejected() {
		assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.30"),
				"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V8_20260924"))
				.isInstanceOf(IllegalArgumentException.class);
	}
}

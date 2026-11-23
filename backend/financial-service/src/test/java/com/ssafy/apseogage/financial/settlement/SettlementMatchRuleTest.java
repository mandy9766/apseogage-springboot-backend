package com.ssafy.apseogage.financial.settlement;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Decision;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Deposit;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Expectation;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 대사 판정 규칙 (BE-016 · FR-REC-003·005·007).
 *
 * <p>DB 가 필요 없다. 규칙 넷이 여기 있고 스윕은 그것을 부르기만 한다.
 *
 * <p>각 테스트가 고정하는 것은 "이 숫자가 맞다" 가 아니라 <b>"이 숫자가 어디서 왔는지"</b>
 * 다. 계약이 값을 주면 바뀔 자리라 근거를 이름에 적는다 (OI-067).
 */
class SettlementMatchRuleTest {

	private static final LocalDate SALES = LocalDate.of(2026, 3, 2);
	private static final LocalDate EXPECTED = LocalDate.of(2026, 3, 4);

	/** 매출 100,000 · 공제율 2.5% → 예정액 97,500. 허용 오차는 100,000 × 0.0025 = 250. */
	private static Expectation expectation() {
		return new Expectation(1L, 77L, 88L, 900L, SALES, EXPECTED, 100_000L, 97_500L);
	}

	private static Deposit deposit(long id, LocalDate on, long amount) {
		return new Deposit(id, "cfe_" + id, on, amount);
	}

	// ── 규칙 1. 금액 허용 오차 ───────────────────────────────────

	@Test
	@DisplayName("허용 오차는 매출액 × 0.0025 다 — BE-008 의 MAX_SPREAD 에서 유도했다")
	void toleranceComesFromEstimatorSpread() {
		// SettlementEstimator.MAX_SPREAD 는 private 이라 참조할 수 없다. 값을 여기 적어 두고
		// 그쪽이 바뀌면 이 테스트가 깨지게 한다 — 유도한 값이라는 사실이 코드에 남아야 한다.
		assertThat(SettlementMatchRule.TOLERANCE_RATE).isEqualByComparingTo("0.0025");
		assertThat(SettlementMatchRule.toleranceOf(100_000L)).isEqualTo(250L);
		assertThat(SettlementMatchRule.toleranceOf(1_000L)).as("HALF_UP 으로 원 단위까지").isEqualTo(3L);
	}

	@Test
	@DisplayName("금액이 정확히 같으면 MATCHED 다 — 예정액은 결정적 정수라 0원이 기본이다")
	void exactAmountIsMatched() {
		Decision decision = SettlementMatchRule.decide(expectation(),
				List.of(deposit(10L, EXPECTED, 97_500L)));

		assertThat(decision.hasMatch()).isTrue();
		assertThat(decision.matched().status()).isEqualTo("MATCHED");
		assertThat(decision.matched().amountDifference()).isZero();
		assertThat(decision.matched().autoConfirmed()).isTrue();
	}

	@Test
	@DisplayName("허용 오차 안이지만 0원이 아니면 AMOUNT_MISMATCH 이고 자동 확정하지 않는다")
	void amountWithinToleranceIsNotAutoConfirmed() {
		Decision decision = SettlementMatchRule.decide(expectation(),
				List.of(deposit(10L, EXPECTED, 97_400L)));

		assertThat(decision.hasMatch()).isTrue();
		assertThat(decision.matched().status()).isEqualTo("AMOUNT_MISMATCH");
		assertThat(decision.matched().amountDifference()).isEqualTo(100L);
		assertThat(decision.matched().autoConfirmed())
				.as("허용 오차 밖이 아니어도 자동 확정은 0원일 때만이다").isFalse();
	}

	@Test
	@DisplayName("허용 오차를 넘으면 후보가 아니다 — 미대사와 구분된다")
	void amountBeyondToleranceIsNotACandidate() {
		Decision decision = SettlementMatchRule.decide(expectation(),
				List.of(deposit(10L, EXPECTED, 97_000L)));

		assertThat(decision.hasMatch()).isFalse();
		assertThat(decision.unmatched()).isEqualTo(SettlementMatchRule.Unmatched.NO_CANDIDATE);
		assertThat(decision.candidates()).as("후보 목록에도 들어가지 않는다").isEmpty();
	}

	// ── 규칙 4. 자동 확정 임계값과 두 시차 ───────────────────────

	@Test
	@DisplayName("시차가 자동 확정 폭을 넘으면 DELAYED 다 — 금액이 맞아도 확정하지 않는다")
	void lagBeyondAutoWindowIsDelayed() {
		Decision decision = SettlementMatchRule.decide(expectation(),
				List.of(deposit(10L, EXPECTED.plusDays(3), 97_500L)));

		assertThat(decision.matched().status()).isEqualTo("DELAYED");
		assertThat(decision.matched().autoConfirmed()).isFalse();
	}

	@Test
	@DisplayName("후보 폭을 넘는 시차는 후보가 아니다 — LAG_WINDOW_DAYS 는 임의 기본값이다")
	void lagBeyondWindowIsNotACandidate() {
		assertThat(SettlementMatchRule.LAG_WINDOW_DAYS).isEqualTo(3);

		Decision decision = SettlementMatchRule.decide(expectation(),
				List.of(deposit(10L, EXPECTED.plusDays(4), 97_500L)));

		assertThat(decision.hasMatch()).isFalse();
		assertThat(decision.candidates()).isEmpty();
	}

	@Test
	@DisplayName("저장하는 시차는 매출일 기준이고 판정에 쓴 예정일 기준과 다르다 (V1 컬럼 주석)")
	void storedLagUsesSalesDateNotExpectedDate() {
		// 매출일 3/2, 예정일 3/4(승인 지연 2일), 실제 입금 3/5.
		Decision decision = SettlementMatchRule.decide(expectation(),
				List.of(deposit(10L, EXPECTED.plusDays(1), 97_500L)));

		assertThat(decision.matched().lagDelta())
				.as("판정 축 — 실제 입금일 − 예정일").isEqualTo(1L);
		assertThat(decision.matched().settlementLagDays())
				.as("저장 축 — 실제 입금일 − 매출일. 승인 지연일이 들어 있어 더 크다").isEqualTo(3L);
	}

	@Test
	@DisplayName("입금이 예정일보다 이를 수도 있다 — 시차는 절댓값으로 본다")
	void earlyDepositIsStillACandidate() {
		Decision decision = SettlementMatchRule.decide(expectation(),
				List.of(deposit(10L, EXPECTED.minusDays(1), 97_500L)));

		assertThat(decision.matched().status()).isEqualTo("MATCHED");
		assertThat(decision.matched().lagDelta()).isEqualTo(-1L);
	}

	// ── 규칙 3. 후보가 여럿일 때 ─────────────────────────────────

	@Test
	@DisplayName("최고 점수가 유일하면 그것으로 확정한다")
	void singleBestCandidateWins() {
		Decision decision = SettlementMatchRule.decide(expectation(), List.of(
				deposit(10L, EXPECTED, 97_500L),
				deposit(11L, EXPECTED.plusDays(2), 97_500L)));

		assertThat(decision.hasMatch()).isTrue();
		assertThat(decision.matched().deposit().cashFlowEventId())
				.as("시차가 작은 쪽의 점수가 높다").isEqualTo(10L);
		assertThat(decision.candidates()).hasSize(2);
	}

	@Test
	@DisplayName("최고 점수가 동점이면 아무것도 고르지 않는다 — 이 코드베이스가 세 층에서 쓰는 규칙이다")
	void tiedCandidatesAreAmbiguous() {
		Decision decision = SettlementMatchRule.decide(expectation(), List.of(
				deposit(10L, EXPECTED.minusDays(1), 97_500L),
				deposit(11L, EXPECTED.plusDays(1), 97_500L)));

		assertThat(decision.hasMatch()).isFalse();
		assertThat(decision.unmatched()).isEqualTo(SettlementMatchRule.Unmatched.AMBIGUOUS);
		assertThat(decision.candidates())
				.as("고르지는 않아도 후보는 남긴다 — SET-02 의 candidateMatches 다").hasSize(2);
	}

	@Test
	@DisplayName("후보가 하나도 없으면 NO_CANDIDATE 다 — 동점과 구분한다")
	void noCandidateIsDistinctFromAmbiguous() {
		Decision decision = SettlementMatchRule.decide(expectation(), List.of());

		assertThat(decision.unmatched()).isEqualTo(SettlementMatchRule.Unmatched.NO_CANDIDATE);
	}

	// ── 규칙 2. 점수 ────────────────────────────────────────────

	@Test
	@DisplayName("점수는 0.0~1.0 이고 완전 일치가 1.0 이다 (set.md SET-02 score)")
	void scoreRangeMatchesContract() {
		Decision perfect = SettlementMatchRule.decide(expectation(),
				List.of(deposit(10L, EXPECTED, 97_500L)));
		assertThat(perfect.matched().confidence()).isEqualByComparingTo("1.0000");

		Decision worst = SettlementMatchRule.decide(expectation(),
				List.of(deposit(11L, EXPECTED.plusDays(3), 97_250L)));
		assertThat(worst.matched().confidence())
				.as("금액도 시차도 허용 범위 끝이면 0 이다").isEqualByComparingTo("0.0000");
	}

	@Test
	@DisplayName("가중치는 0.5 / 0.5 이고 임의 기본값이다 — 어느 축이 중요한지 정한 문서가 없다")
	void weightsAreAnArbitraryDefault() {
		assertThat(SettlementMatchRule.AMOUNT_WEIGHT).isEqualByComparingTo("0.5");

		// 금액만 끝까지 어긋난 경우: 0.5 × 0 + 0.5 × 1 = 0.5
		Decision amountOnly = SettlementMatchRule.decide(expectation(),
				List.of(deposit(10L, EXPECTED, 97_250L)));
		assertThat(amountOnly.matched().confidence()).isEqualByComparingTo("0.5000");

		// 시차만 끝까지 어긋난 경우도 같다. 두 축의 비중이 같다는 뜻이다.
		Decision lagOnly = SettlementMatchRule.decide(expectation(),
				List.of(deposit(11L, EXPECTED.plusDays(3), 97_500L)));
		assertThat(lagOnly.matched().confidence()).isEqualByComparingTo("0.5000");
	}

	@Test
	@DisplayName("점수는 판정에 쓰지 않는다 — 점수가 같아도 상태는 금액과 시차가 가른다")
	void scoreDoesNotDecideStatus() {
		Decision amountOnly = SettlementMatchRule.decide(expectation(),
				List.of(deposit(10L, EXPECTED, 97_250L)));
		Decision lagOnly = SettlementMatchRule.decide(expectation(),
				List.of(deposit(11L, EXPECTED.plusDays(3), 97_500L)));

		assertThat(amountOnly.matched().confidence())
				.isEqualByComparingTo(lagOnly.matched().confidence());
		assertThat(amountOnly.matched().status()).isEqualTo("AMOUNT_MISMATCH");
		assertThat(lagOnly.matched().status()).isEqualTo("DELAYED");
	}
}

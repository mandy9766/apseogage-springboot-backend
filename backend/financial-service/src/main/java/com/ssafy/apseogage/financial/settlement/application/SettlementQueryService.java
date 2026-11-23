package com.ssafy.apseogage.financial.settlement.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule.Expectation;
import com.ssafy.apseogage.financial.settlement.infrastructure.PendingSettlementMatchReader;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementQueryReader;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementQueryReader.ReconciliationRow;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementQueryReader.SettlementRow;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 정산 현황과 대사 결과 조회 (BE-017 · {@code SET-01}·{@code SET-02}).
 *
 * <h2>네 지표 중 둘은 원본이 없다</h2>
 * 완료 기준이 "네 가지 대사 지표가 원본과 일치한다" 인데, 계약이 요구하는 필드 중 둘은
 * 채울 원본이 스키마에 없다.
 *
 * <table>
 *   <tr><th>필드</th><th>원본</th></tr>
 *   <tr><td>{@code grossSalesAmount} 매출액</td><td>{@code gross_amount}</td></tr>
 *   <tr><td>{@code expectedSettlementAmount} 정산액</td><td>{@code expected_net_amount}</td></tr>
 *   <tr><td>{@code settlementDiffAmount} 정산 차이</td><td>{@code amount_difference} — 부호를 뒤집는다</td></tr>
 *   <tr><td>{@code settlementLagDays} 정산 시차</td><td>{@code settlement_lag_days}</td></tr>
 *   <tr><td>{@code feeAmount} 수수료</td><td><b>없다.</b> 아래</td></tr>
 *   <tr><td>{@code platform} 플랫폼</td><td><b>없다.</b> 아래</td></tr>
 * </table>
 *
 * <p>{@code feeAmount} — {@code settlement_expectation} 에 공제 컬럼이 하나뿐이고
 * {@code SettlementEstimator.project} 가 승인 공제율 하나로 한 번 계산한다. 카드사 수수료와
 * 기타 공제를 나눌 근거가 제공자 응답에 없다. 전액을 {@code deductionAmount} 에 내고
 * {@code feeAmount} 는 {@code 0} 이다 — 합계는 어느 쪽이든 맞다.
 *
 * <p>{@code platform} — {@code payment_channel} 을 그대로 낸다. 지금 들어가는 값이
 * {@code CARD} 하나뿐이고(BE-015 가 카드 매출만 예정을 만든다) 배달은 정산 예정 행 자체가
 * 없다 (OI-055). 카드사를 추정해 내지 않는다.
 */
@Service
public class SettlementQueryService {

	private final SettlementQueryReader reader;
	private final PendingSettlementMatchReader deposits;

	public SettlementQueryService(SettlementQueryReader reader,
			PendingSettlementMatchReader deposits) {
		this.reader = reader;
		this.deposits = deposits;
	}

	/** {@code SET-01} 한 건. */
	public record Settlement(String settlementId, String platform, LocalDate salesDate,
			long grossSalesAmount, long feeAmount, long deductionAmount,
			long expectedSettlementAmount, LocalDate expectedSettlementDate,
			Long actualDepositAmount, LocalDate actualDepositDate,
			Long settlementDiffAmount, Integer settlementLagDays,
			String reconciliationStatus, String cashFlowStatus) {}

	/** {@code SET-01} 의 {@code summary}. */
	public record Summary(long expectedTotal, long depositedTotal, long unmatchedCount,
			BigDecimal averageLagDays) {}

	/** {@code SET-01} 응답이 될 값. */
	public record Settlements(List<Settlement> content, Summary summary) {}

	/**
	 * 정산 현황 ({@code SET-01}).
	 *
	 * @throws BusinessException {@code INVALID_DATE_RANGE} — {@code from} 이 {@code to} 보다
	 *                           뒤다. 빈 결과를 내면 사용자가 자료가 없다고 읽는다
	 */
	@Transactional(readOnly = true)
	public Settlements settlements(long businessId, Long storeId, LocalDate from, LocalDate to,
			String platform) {
		if (from != null && to != null && from.isAfter(to)) {
			throw new BusinessException(ErrorCode.INVALID_DATE_RANGE);
		}
		List<SettlementRow> rows = reader.findSettlements(businessId, storeId, from, to, platform);

		List<Settlement> content = rows.stream().map(SettlementQueryService::toSettlement).toList();
		return new Settlements(content, summarize(rows));
	}

	private static Settlement toSettlement(SettlementRow row) {
		return new Settlement(
				row.settlementPublicId(),
				row.platform(),
				row.salesDate(),
				row.grossAmount(),
				// 나눌 근거가 없다. 전액이 deductionAmount 로 간다 (클래스 javadoc).
				0L,
				row.deductionAmount(),
				row.expectedNetAmount(),
				row.expectedSettlementDate(),
				row.actualDepositAmount(),
				row.actualDepositDate(),
				// 계약은 "실제 − 예정", 저장은 "예정 − 실제" 다. 부호를 뒤집는다.
				row.amountDifference() == null ? null : -row.amountDifference(),
				row.settlementLagDays(),
				row.reconciliationStatus(),
				row.cashFlowStatus());
	}

	/**
	 * 기간 합계.
	 *
	 * <p>{@code averageLagDays} 는 시차를 아는 건만 나눈다. 미대사를 0 으로 세면 평균이
	 * 실제보다 작아지고, 그 값이 "정산이 빨리 들어온다" 로 읽힌다. 한 건도 없으면
	 * {@code null} 이다 — 0 은 "시차가 없다" 는 뜻이라 사실이 아니다.
	 */
	private static Summary summarize(List<SettlementRow> rows) {
		long expectedTotal = rows.stream().mapToLong(SettlementRow::expectedNetAmount).sum();
		long depositedTotal = rows.stream()
				.map(SettlementRow::actualDepositAmount)
				.filter(java.util.Objects::nonNull)
				.mapToLong(Long::longValue).sum();
		long unmatchedCount = rows.stream()
				.filter(r -> !"MATCHED".equals(r.reconciliationStatus())).count();

		List<Integer> lags = rows.stream()
				.map(SettlementRow::settlementLagDays)
				.filter(java.util.Objects::nonNull).toList();
		BigDecimal averageLagDays = lags.isEmpty() ? null
				: BigDecimal.valueOf(lags.stream().mapToInt(Integer::intValue).sum())
						.divide(BigDecimal.valueOf(lags.size()), 1, RoundingMode.HALF_UP);

		return new Summary(expectedTotal, depositedTotal, unmatchedCount, averageLagDays);
	}

	/** {@code SET-02} 의 후보 하나. */
	public record Candidate(String eventId, long amount, java.time.OffsetDateTime occurredAt,
			BigDecimal score, long lagDays) {}

	/** {@code SET-02} 한 건. */
	public record Reconciliation(String reconciliationId, String status, String side,
			String eventId, String platform, long amount, LocalDate expectedAt,
			List<Candidate> candidateMatches) {}

	/**
	 * 대사 결과 ({@code SET-02}).
	 *
	 * <h2>후보는 BE-016 의 규칙을 그대로 쓴다</h2>
	 * {@code candidateMatches} 는 {@code SettlementMatchRule.decide} 가 고르지 못한 것까지
	 * 포함한 후보 목록이다. 조회가 판정 규칙을 다시 만들면 화면의 점수와 스윕의 점수가
	 * 갈린다.
	 *
	 * <p>이미 연결된 건은 후보를 조회하지 않는다. 후보는 "무엇과 이을 수 있나" 이고 이미
	 * 이어진 건에는 답이 정해져 있다.
	 */
	@Transactional(readOnly = true)
	public List<Reconciliation> reconciliations(long businessId, Long storeId, String status) {
		List<ReconciliationRow> rows = reader.findReconciliations(businessId, storeId, status);
		List<Reconciliation> result = new ArrayList<>(rows.size());
		for (ReconciliationRow row : rows) {
			result.add(new Reconciliation(
					row.reconciliationPublicId(),
					"MATCHED".equals(row.status()) ? "MATCHED" : "UNMATCHED",
					row.side(),
					row.eventPublicId(),
					row.platform(),
					row.amount(),
					row.expectedAt(),
					row.reconciliationPublicId() != null ? List.of()
							: candidatesOf(businessId, storeId, row)));
		}
		return result;
	}

	private List<Candidate> candidatesOf(long businessId, Long storeId, ReconciliationRow row) {
		Expectation expectation = reader.findExpectation(
				businessId, storeId, row.eventPublicId()).orElse(null);
		if (expectation == null) {
			return List.of();
		}
		LocalDate from = expectation.expectedOn().minusDays(SettlementMatchRule.LAG_WINDOW_DAYS);
		LocalDate to = expectation.expectedOn().plusDays(SettlementMatchRule.LAG_WINDOW_DAYS);
		return SettlementMatchRule.decide(expectation, deposits.findDeposits(expectation, from, to))
				.candidates().stream()
				.map(v -> new Candidate(v.deposit().publicId(), v.deposit().amount(),
						v.deposit().occurredAt(),
						v.confidence(), v.settlementLagDays()))
				.toList();
	}
}

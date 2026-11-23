package com.ssafy.apseogage.financial.settlement.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.financial.settlement.application.SettlementQueryService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * {@code SET-01}·{@code SET-02} 응답 (BE-017).
 *
 * <h2>키를 항상 낸다 — 값이 {@code null} 이어도</h2>
 * 서비스 전역이 {@code spring.jackson.default-property-inclusion: non_null} 이라 그대로 두면
 * {@code null} 필드가 <b>키째 빠진다.</b> 그러면 문서는 {@code null}, JSON 은 키 없음,
 * 생성된 타입은 optional 이 되어 셋이 어긋난다.
 *
 * <p>{@code tx.md} §6 이 TX 응답에 대해 그 규칙을 정했고({@code S15P21A308-449})
 * {@code set.md} §7 이 그것을 인용해 SET 에도 같게 적용한다. 규칙의 정본은 {@code tx.md}
 * §6 하나다 — 두 문서에 따로 적으면 나중에 갈린다.
 *
 * <p>선례는 {@code DiagnosticsSummaryResponse} 와 {@code TransactionAuditResponse} 다.
 *
 * <h2>{@code null} 이 실제로 나오는 자리</h2>
 * {@code SET-01} 의 뒤 넷({@code actualDepositAmount} · {@code actualDepositDate} ·
 * {@code settlementDiffAmount} · {@code settlementLagDays})은 미대사면 전부 {@code null}
 * 이다. 0 으로 채우지 않는다 — "입금이 0원" 과 "아직 입금이 없다" 는 다르다.
 *
 * <p>{@code SET-02} 의 {@code reconciliationId} 도 미대사면 {@code null} 이다.
 * {@code settlement_match} 행이 없어 식별자 자체가 없다.
 */
public final class SettlementQueryResponses {

	private SettlementQueryResponses() {
	}

	/**
	 * {@code SET-01} 한 건.
	 *
	 * @param settlementId {@code sch_} 다. 계약 예시의 {@code stl_} 은 레지스트리에 없는
	 *                     접두어라 {@code set.md} 쪽을 고쳤다
	 * @param platform     {@code payment_channel} 을 그대로 낸다. 지금 값은 {@code CARD}
	 *                     하나뿐이다 (OI-055)
	 * @param feeAmount    항상 {@code 0} 이다. 공제 컬럼이 하나뿐이라 수수료와 기타 공제를
	 *                     나눌 근거가 없다. 전액이 {@code deductionAmount} 로 간다
	 * @param settlementDiffAmount <b>계약 축이다</b> — {@code 실제 − 예정}.
	 *                     {@code settlement_match.amount_difference} 는 {@code 예정 − 실제}
	 *                     라 부호가 반대이고, 여기서 뒤집어 낸다. 축이 다른 값이 둘이라
	 *                     헷갈리기 쉬운 자리다 (V21 컬럼 주석 · {@code set.md} SET-01)
	 * @param settlementLagDays 실제 입금일 − <b>매출일</b>이다. 자동 확정 판정에 쓰는 축
	 *                     (실제 입금일 − 예정일)과 다르다
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Settlement(
			String settlementId, String platform, LocalDate salesDate,
			long grossSalesAmount, long feeAmount, long deductionAmount,
			long expectedSettlementAmount, LocalDate expectedSettlementDate,
			Long actualDepositAmount, LocalDate actualDepositDate,
			Long settlementDiffAmount, Integer settlementLagDays,
			String reconciliationStatus, String cashFlowStatus) {

		static Settlement from(SettlementQueryService.Settlement value) {
			return new Settlement(value.settlementId(), value.platform(), value.salesDate(),
					value.grossSalesAmount(), value.feeAmount(), value.deductionAmount(),
					value.expectedSettlementAmount(), value.expectedSettlementDate(),
					value.actualDepositAmount(), value.actualDepositDate(),
					value.settlementDiffAmount(), value.settlementLagDays(),
					value.reconciliationStatus(), value.cashFlowStatus());
		}
	}

	/**
	 * {@code SET-01} 의 {@code summary}.
	 *
	 * @param averageLagDays 시차를 아는 건만 나눈 값. 한 건도 없으면 {@code null} 이다 —
	 *                       0 은 "시차가 없다" 는 뜻이라 사실이 아니다
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Summary(long expectedTotal, long depositedTotal, long unmatchedCount,
			BigDecimal averageLagDays) {

		static Summary from(SettlementQueryService.Summary value) {
			return new Summary(value.expectedTotal(), value.depositedTotal(),
					value.unmatchedCount(), value.averageLagDays());
		}
	}

	/** {@code SET-01} 응답. */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Settlements(List<Settlement> content, Summary summary) {

		public static Settlements from(SettlementQueryService.Settlements value) {
			return new Settlements(
					value.content().stream().map(Settlement::from).toList(),
					Summary.from(value.summary()));
		}
	}

	/** {@code SET-02} 의 후보 하나. */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Candidate(String eventId, long amount, OffsetDateTime occurredAt,
			BigDecimal score, long lagDays) {

		static Candidate from(SettlementQueryService.Candidate value) {
			return new Candidate(value.eventId(), value.amount(), value.occurredAt(),
					value.score(), value.lagDays());
		}
	}

	/**
	 * {@code SET-02} 한 건.
	 *
	 * @param side {@code EXPECTED} 만 낸다. 대사의 축이 정산 예정이라 예정 쪽만 훑을 수 있고,
	 *             붙지 못한 입금을 내려면 어느 입금이 정산 입금인지를 예정 없이 판별해야
	 *             한다 (OI-068)
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Reconciliation(String reconciliationId, String status, String side,
			String eventId, String platform, long amount, LocalDate expectedAt,
			List<Candidate> candidateMatches) {

		static Reconciliation from(SettlementQueryService.Reconciliation value) {
			return new Reconciliation(value.reconciliationId(), value.status(), value.side(),
					value.eventId(), value.platform(), value.amount(), value.expectedAt(),
					value.candidateMatches().stream().map(Candidate::from).toList());
		}
	}

	/** {@code SET-02} 응답. */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Reconciliations(List<Reconciliation> content) {

		public static Reconciliations from(List<SettlementQueryService.Reconciliation> values) {
			return new Reconciliations(values.stream().map(Reconciliation::from).toList());
		}
	}

	/** {@code SET-03} 응답. */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Linked(String reconciliationId, String status, long diffAmount, long lagDays,
			boolean twinRebuildRequired) {

		public static Linked from(
				com.ssafy.apseogage.financial.settlement.application
						.ReconciliationCommandService.Linked value) {
			return new Linked(value.reconciliationId(), value.status(), value.diffAmount(),
					value.lagDays(), value.twinRebuildRequired());
		}
	}
}

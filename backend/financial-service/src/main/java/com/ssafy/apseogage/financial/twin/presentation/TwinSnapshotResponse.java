package com.ssafy.apseogage.financial.twin.presentation;

import com.ssafy.apseogage.financial.twin.application.TwinSnapshotService;
import com.ssafy.apseogage.financial.twin.infrastructure.DebtBalanceReader;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinSnapshotReader;
import com.ssafy.apseogage.financial.twin.domain.BaselineProjection;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * FIN-I01 응답 (BE-018).
 *
 * <p>필드명·타입을 계약(`api-spec/internal/financial.md` §FIN-I01)이 정한 그대로 쓴다.
 * Simulation 의 {@code RestTwinSnapshotClient} 가 이 이름들로 파싱하므로 바꾸면 그쪽이
 * 깨진다 — 그쪽 코드는 이 작업 범위가 아니다.
 *
 * <h2>{@code twinVersionId} 와 {@code versionNo} 를 둘 다 낸다</h2>
 * OQ-014 {@code RESOLVED} 의 핵심이다. {@code simulation.simulation_run} 은 내부 PK 를
 * 저장하는데 계약의 {@code twinVersion} 은 번호다. Simulation 은 {@code financial} 스키마를
 * 읽을 수 없어 번호↔id 변환 수단이 없으므로 두 값을 함께 넘겨 둘 다 저장하게 한다.
 *
 * <h2>원문 거래를 담지 않는다</h2>
 * 계좌번호·거래 상대방 실명·카드번호가 없다 (NFR-006, FR-AI-019). {@code flowId} 는
 * 내부 PK 가 아니라 Twin 버전 안에서만 안정적인 식별자다.
 *
 * <p>BE-020은 저장된 부분 monthlyBaseline을 추가한다. nullable 금액은 dataStatus와
 * 함께 해석하며 부족한 현금을 0으로 바꾸지 않는다.
 *
 * <h2>{@code debtSchedule} 은 버전에 고정된 값이다 (BE-006)</h2>
 * {@code financial_twin_version.debt_snapshot} 을 읽는다. 현재 {@code loan_account} 를
 * 다시 읽지 않는다 — 과거 버전 조회에서 부채만 오늘 값이 나오면 안 된다 (FR-TWIN-004).
 *
 * <p>스냅샷이 없는 V16 이전 버전은 {@code null} 이라 <b>키 자체가 빠진다.</b> 빈 배열로
 * 내면 {@code debtBalance} 가 있는데 내역이 0건인 모순이 나간다.
 */
public record TwinSnapshotResponse(
		long twinVersionId,
		long versionNo,
		long businessId,
		Long storeId,
		Instant asOf,
		Instant sourceSyncedAt,
		String confidenceLevel,
		Integer dataCoverageDays,
		long currentCashBalance,
		Long debtBalance,
		List<String> limitations,
		List<RecurringFlow> recurringFlows,
		List<ExpectedFlow> expectedFlows,
		int unclassifiedTransactionCount,
		int unmatchedSettlementCount,
		MonthToDate monthToDate,
		BaselineProjection.ForecastBasis forecastBasis,
		List<BaselineProjection.MonthlyBaseline> monthlyBaseline,
		List<BaselineInput.CostComponent> costComponents,
		List<BaselineProjection.OperatingExpense> baselineOperatingExpenseMonthly,
		List<DebtItem> debtSchedule,
		com.ssafy.apseogage.financial.twin.domain.FrozenApprovedBaseline approvedBaseline,
		com.ssafy.apseogage.financial.twin.domain.FrozenEstimatedBaseline estimatedBaseline) {

	/**
	 * 반복 현금흐름 한 건.
	 *
	 * @param invalidDayPolicy 29~31일이 없는 달의 처리. 계약이 "MVP 는
	 *                         {@code LAST_CALENDAR_DAY}" 로 고정해 뒀다
	 * @param effectiveTo      버전 생성 때 복사한 {@code recurring_pattern.ends_at}.
	 *                         null이면 종료일 미지정이다
	 */
	public record RecurringFlow(String flowId, String direction, String category, long amount,
			Integer dayOfMonth, String effectiveFrom, String effectiveTo, String invalidDayPolicy) {}

	/**
	 * 확정 예정 흐름 한 건.
	 *
	 * @param reconciliationStatus 고정된 {@code UNMATCHED}만 계산 대상이다. MATCHED는 제외하며
	 *                             UNKNOWN/구버전 누락은 미지급 확인이 아니다.
	 */
	public record ExpectedFlow(String flowId, String direction, String category, long amount,
			Instant expectedAt, String sourceType, String reconciliationStatus) {}

	/** 기준월 시작 잔액과 {@code asOf} 이전의 당월 실제 누적. 전부 원 단위 정수다. */
	public record MonthToDate(long monthStartBalance, long actualCashIn, long actualCashOut) {}

	/**
	 * 부채 한 건의 상환 조건 (BE-006 · FR-DATA-020).
	 *
	 * <p>계약이 {@code array<object>} 타입만 정하고 필드를 정의하지 않아 BE-006 이 정했다.
	 * 적재된 값을 그대로 낸다 — 제공자가 주지 않은 값은 키를 내지 않는다.
	 *
	 * <p><b>원금·이자 분리를 담지 않는다.</b> 상환 방식별 상각 규칙이 계약에 없고
	 * {@code repaymentType} 이 enum 이 아닌 자유 문자열이라 방식별로 나눌 근거가 없다.
	 * 12개월 전개는 {@code monthlyBaseline} 을 만드는 BE-020 이 같은 서비스 안에서 한다.
	 *
	 * <p>{@code rateType}·{@code remainingMonths}·{@code prepaymentFeeRate} 도 없다 —
	 * 제공자가 주지 않아 적재 자체가 되지 않는다.
	 *
	 * @param debtId 부채 식별자. {@code loan_account.external_loan_id} 이며
	 *     {@code AccountTokens} 가 만든 결정적 토큰이다. 계좌번호 원문도 내부 PK 도 아니다.
	 *     {@code PublicId.Prefix} 에 대출 접두어가 없어 공개 식별자를 새로 만들지 않았다 —
	 *     그 enum 이 "임의로 만들지 말고 팀에 확인한다" 로 못박고 있다
	 * @param outstandingBalance 잔액. 원 단위 정수. 마이너스통장은 한도가 아니라 사용액이다
	 * @param repaymentAmount 월 상환액(원리금 합). 원 단위 정수
	 * @param repaymentType 상환 방식. enum 이 아니라 제공자 문자열 그대로다
	 */
	public record DebtItem(String debtId, String productName, long outstandingBalance,
			BigDecimal interestRate, Long repaymentAmount, Integer repaymentDay,
			Instant nextRepaymentAt, String repaymentType, Instant maturityAt) {}

	/** MVP 고정값. 계약이 정해 둔 것이라 판단이 아니다. */
	private static final String INVALID_DAY_POLICY = "LAST_CALENDAR_DAY";

	public static TwinSnapshotResponse from(long businessId, TwinSnapshotService.Snapshot s) {
		List<RecurringFlow> recurring = s.recurringFlows().stream()
				.map(TwinSnapshotResponse::toRecurring)
				.toList();
		List<ExpectedFlow> expected = s.expectedFlows().stream()
				.map(e->s.approvedBaseline()==null && s.estimatedBaseline()==null?toExpected(e):new ExpectedFlow(e.publicId(),e.direction(),e.category(),e.amount(),e.expectedAt(),e.sourceType(),e.reconciliationStatus()))
				.toList();
		return new TwinSnapshotResponse(
				s.twinVersionId(), s.versionNo(), businessId, s.storeId(),
				s.asOf(), s.sourceSyncedAt(), s.confidenceLevel(), s.dataCoverageDays(),
				s.currentCashBalance(), s.debtBalance(), s.limitations(),
				recurring, expected,
				s.unclassifiedTransactionCount(), s.unmatchedSettlementCount(),
				new MonthToDate(s.monthToDate().monthStartBalance(),
						s.monthToDate().actualCashIn(), s.monthToDate().actualCashOut()),
				s.forecastBasis(), s.monthlyBaseline(), s.costComponents(), s.baselineOperatingExpenseMonthly(),
				// null 이면 키가 빠진다. 빈 배열과 뜻이 다르다 (위 javadoc).
				s.debtSchedule() == null ? null
						: s.debtSchedule().stream().map(TwinSnapshotResponse::toDebt).toList(),s.approvedBaseline(),s.estimatedBaseline());
	}

	private static RecurringFlow toRecurring(TwinSnapshotReader.RecurringFlow r) {
		// flowId 는 패턴의 공개 식별자다. 내부 PK 를 노출하지 않는다 (공통규약 §5).
		return new RecurringFlow(r.publicId(), r.direction(), r.category(), r.amount(),
				r.dayOfMonth(), r.effectiveFrom() == null ? null : r.effectiveFrom().toString(),
				r.effectiveTo() == null ? null : r.effectiveTo().toString(), INVALID_DAY_POLICY);
	}

	private static DebtItem toDebt(DebtBalanceReader.LoanBalance loan) {
		// 내부 PK(loanAccountId)를 내지 않는다. 스냅샷에는 담겨 있지만 응답에는 토큰만 나간다.
		return new DebtItem(loan.externalLoanId(), loan.productName(), loan.outstandingBalance(),
				loan.interestRate(), loan.repaymentAmount(), loan.repaymentDay(),
				loan.nextRepaymentAt(), loan.repaymentType(), loan.maturityAt());
	}

	private static ExpectedFlow toExpected(TwinSnapshotReader.ExpectedFlow e) {
		// 예정 흐름에는 공개 식별자를 따로 두지 않았다. Twin 버전 안에서만 안정적이면 되므로
		// 원본 이벤트 식별자로 만든 접두 형태를 쓴다 — 내부 PK 를 그대로 노출하지 않는다.
		return new ExpectedFlow("flow_" + e.cashFlowEventId(), e.direction(), e.category(),
				e.amount(), e.expectedAt(), e.sourceType(), e.reconciliationStatus());
	}
}

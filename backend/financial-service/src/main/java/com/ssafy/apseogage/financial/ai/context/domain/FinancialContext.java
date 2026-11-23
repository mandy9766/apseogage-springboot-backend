package com.ssafy.apseogage.financial.ai.context.domain;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 챗봇에 넘기는 금융 Safe Context ({@code FIN-I02} 응답).
 *
 * <p><b>원문 거래를 담을 필드가 없다.</b> 계좌번호·거래 상대방 실명·카드번호를 담을
 * 자리가 없으면 실수로 보낼 수도 없다 (`NFR-034`, `FR-AI-019`).
 *
 * <p>금액은 모두 <b>원 단위 정수</b>다 (`FR-NORM-003`). 비율만 소수점을 쓴다.
 *
 * @param from                기간 시작 (포함)
 * @param to                  기간 종료 (포함)
 * @param twinVersionId       근거 Twin 내부 PK
 * @param versionNo           근거 Twin 버전 번호. 계약의 {@code twinVersion} 이 이 값이다 (`OQ-014`)
 * @param asOf                데이터 기준 시각
 * @param sourceSyncedAt      원자료 마지막 동기화 시각
 * @param currentCashBalance  현재 현금 잔액
 * @param monthly             월별 집계. 데이터가 없는 달은 없다
 * @param unclassifiedCount   미분류 거래 수
 * @param unmatchedCount      미대사 정산 수
 */
public record FinancialContext(
		LocalDate from,
		LocalDate to,
		long twinVersionId,
		long versionNo,
		OffsetDateTime asOf,
		OffsetDateTime sourceSyncedAt,
		long currentCashBalance,
		List<Monthly> monthly,
		int unclassifiedCount,
		int unmatchedCount) {

	public FinancialContext {
		Objects.requireNonNull(from, "from");
		Objects.requireNonNull(to, "to");
		monthly = List.copyOf(Objects.requireNonNullElse(monthly, List.of()));
	}

	/**
	 * 한 달의 확정 실적.
	 *
	 * <p><b>항목별 금액은 nullable 이다</b> (`S15P21A308-447`). 그 분류의 거래를 기간
	 * 안에서 한 건도 보지 못하면 {@code null} 이고, 봤는데 합이 0이면 {@code 0} 이다.
	 * 분류가 없는 상태에서 0을 내보내면 소비자가 그것을 확정 수치로 싣고, AI 가
	 * "매출은 0원입니다" 라고 말해도 교차검증을 통과한다.
	 *
	 * <p>{@code cashIn}·{@code cashOut}·{@code netCashFlow} 는 {@code direction} 기준이라
	 * 분류와 무관하다. 그래서 nullable 이 아니다.
	 *
	 * @param month             `YYYY-MM`
	 * @param sales             분류된 매출이 없으면 {@code null}
	 * @param materialCost      분류된 재료비가 없으면 {@code null}
	 * @param laborCost         분류된 인건비(`PAYROLL`)가 없으면 {@code null}
	 * @param rent              `RENT` event_type 이 없으면 {@code null}
	 * @param materialCostRatio 재료비 비중. <b>매출이 없거나 0이면 {@code null}</b> —
	 *                          0으로 나눈 값을 억지로 채우면 근거 없는 수치가 답변에 들어간다
	 * @param posSales          POS 매출 합계. <b>{@code sales} 와 다른 축이다</b> — {@code sales} 는
	 *                          계좌에 들어온 매출 입금이다 (BR-001). POS 자료가 없으면 {@code null}
	 */
	public record Monthly(
			String month,
			long cashIn,
			long cashOut,
			long netCashFlow,
			Long sales,
			Long materialCost,
			Long laborCost,
			Long rent,
			Double materialCostRatio,
			Long posSales) {
	}
}

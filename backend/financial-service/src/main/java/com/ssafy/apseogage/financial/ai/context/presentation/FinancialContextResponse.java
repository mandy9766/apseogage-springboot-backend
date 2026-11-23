package com.ssafy.apseogage.financial.ai.context.presentation;

import com.ssafy.apseogage.financial.ai.context.domain.FinancialContext;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * {@code FIN-I02} 응답 본문.
 *
 * <p>도메인 record 를 그대로 직렬화하지 않는다. 도메인은 집계에 편한 평탄한 모양이고
 * 계약은 {@code period}·{@code basis}·{@code coverage} 로 묶인 모양이다 — 도메인을
 * 고칠 때 계약이 따라 흔들리면 소비자(Simulation)가 같이 깨진다.
 *
 * <p><b>원문 거래를 담을 필드가 없다.</b> 이 응답이 그대로 Safe Context 가 되어 LLM
 * 프롬프트에 들어가므로, 담을 자리가 없어야 실수로도 나가지 않는다
 * ({@code NFR-034}, {@code FR-AI-019}).
 */
public record FinancialContextResponse(
		Period period,
		Basis basis,
		List<Monthly> monthly,
		long currentCashBalance,
		Coverage coverage) {

	public record Period(LocalDate from, LocalDate to) {
	}

	/**
	 * 근거 Twin.
	 *
	 * <p>{@code twinVersionId}(내부 PK)와 {@code versionNo}(버전 번호)를 <b>둘 다</b> 준다.
	 * 소비자는 감사 로그에 PK 를, 사용자 화면 근거 표기에 버전 번호를 쓴다 ({@code OQ-014}).
	 */
	public record Basis(
			long twinVersionId,
			long versionNo,
			OffsetDateTime asOf,
			OffsetDateTime sourceSyncedAt) {
	}

	/**
	 * 한 달의 확정 실적.
	 *
	 * <p><b>항목별 금액은 nullable 이다</b> (`S15P21A308-447`). 그 분류의 거래를 기간
	 * 안에서 한 건도 보지 못하면 {@code null} 이고, 봤는데 합이 0이면 {@code 0} 이다.
	 * 소비자는 {@code null} 인 항목을 <b>확정 수치로 싣지 않는다</b> — 분류가 없는 상태에서
	 * 0을 내보내면 AI 가 "매출은 0원입니다" 라고 말해도 교차검증을 통과하기 때문이다.
	 *
	 * @param sales             분류된 매출이 없으면 {@code null}
	 * @param materialCost      분류된 재료비가 없으면 {@code null}
	 * @param laborCost         분류된 인건비(`PAYROLL`)가 없으면 {@code null}
	 * @param rent              `RENT` event_type 이 없으면 {@code null}
	 * @param materialCostRatio 재료비 비중. <b>매출이 없거나 0이면 {@code null}</b> — 억지로 0을
	 *                          채우면 근거 없는 수치가 답변에 들어간다
	 * @param posSales          POS 매출 합계. {@code sales}(계좌 입금 기준)와 합치지 않는다 (BR-001).
	 *                          POS 자료가 없는 달은 {@code null}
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

	/**
	 * 데이터 완전성.
	 *
	 * <p><b>0이어도 반환한다.</b> 감추면 답변이 거짓이 된다 — 미분류 거래가 40건인데
	 * "8월 순현금흐름 +124만원"만 말하면 사용자는 완전한 수치로 믿는다.
	 */
	public record Coverage(int unclassifiedTransactionCount, int unmatchedSettlementCount) {
	}

	/** 도메인 결과를 계약 모양으로 옮긴다. */
	public static FinancialContextResponse from(FinancialContext c) {
		return new FinancialContextResponse(
				new Period(c.from(), c.to()),
				new Basis(c.twinVersionId(), c.versionNo(), c.asOf(), c.sourceSyncedAt()),
				c.monthly().stream()
						.map(m -> new Monthly(m.month(), m.cashIn(), m.cashOut(), m.netCashFlow(),
								m.sales(), m.materialCost(), m.laborCost(), m.rent(),
								m.materialCostRatio(), m.posSales()))
						.toList(),
				c.currentCashBalance(),
				new Coverage(c.unclassifiedCount(), c.unmatchedCount()));
	}
}

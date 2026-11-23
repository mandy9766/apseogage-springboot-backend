package com.ssafy.apseogage.financial.transaction.domain;

import com.ssafy.apseogage.financial.integration.domain.Direction;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * POS 일별 매출 → {@code cash_flow_event} (FR-NORM-001).
 *
 * <h2>현금 유입이 아니다</h2>
 * {@code affects_cash_balance = false} 다. BR-001 이 "POS 매출은 매출 발생 정보이며 실제
 * 계좌 현금 유입으로 간주하지 않는다" 고 못박는다. 현금이 되는 것은 정산 입금이고,
 * 그 입금은 계좌 거래의 {@code OBSERVED} 한 건으로 따로 들어온다. 여기서 현금으로 세면
 * 같은 돈을 두 번 센다 (FR-DATA-019).
 *
 * <p>그래도 {@code flow_status} 는 {@link FlowStatus#OBSERVED} 다. 이미 일어난 사건이기
 * 때문이다 — 예정({@code EXPECTED})도 계획({@code PLANNED})도 아니다. "현금이 아니다" 는
 * 사실은 상태가 아니라 {@code affects_cash_balance} 가 표현한다. 두 축을 섞지 않는다.
 *
 * <h2>계약에 없어 정한 것</h2>
 * <table>
 *   <caption>임의 기본값</caption>
 *   <tr><th>컬럼</th><th>값</th><th>이유</th></tr>
 *   <tr><td>{@code amount}</td><td>{@code net_sales_amount}</td>
 *       <td>{@code gross - cancel - refund = net} 이 적재 시점에 이미 검증된다. 셋을 각각
 *           이벤트로 내면 원본 1건이 이벤트 3건이 되어 재처리 멱등 유니크와 부딪힌다
 *           (open-issues OI-054). 버리지는 않고 {@code event_metadata} 에 남긴다</td></tr>
 *   <tr><td>{@code occurred_at}</td><td>{@code sales_date} 의 KST 자정</td>
 *       <td>집계 행은 발생 시각을 주지 않는다 (field-mapping §7 — {@code occurred_at=NULL}).
 *           그렇다고 비우면 완료 기준("날짜가 존재한다")을 못 지키고 월별 집계에도 못 들어간다.
 *           <b>파생값이라는 사실을 {@code event_metadata.derivedOccurredAt} 으로 남긴다</b> —
 *           남기지 않으면 실제 발생 시각과 구분할 수 없다</td></tr>
 *   <tr><td>{@code category}</td><td>{@code SALES}</td>
 *       <td>320 후속 승인: POS 출처가 매출임을 보장한다. 신규 INSERT만 적용하므로 사용자 변경은 유지한다.</td></tr>
 *   <tr><td>{@code review_status}</td><td>{@code NEEDS_REVIEW}</td>
 *       <td>출처 규칙과 사용자 확인은 별개다.</td></tr>
 * </table>
 *
 * <h2>같은 날 여러 건이 나온다</h2>
 * {@code pos_daily_sales} 는 (영업일, 결제수단) 단위라 하루에 여러 행이 될 수 있다.
 * 원본도 그만큼 있으므로 <b>원본 1건 = 이벤트 1건</b>은 그대로다.
 *
 * <p>{@code counterparty_name} 계열은 채우지 않는다. 집계에는 상대방이라는 개념이 없고,
 * 정규화 규칙도 아직 없다 (OI-053).
 */
public final class PosSaleNormalizer implements CashFlowNormalizer<PosDailySales> {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	@Override
	public SourceRecordType supports() {
		return SourceRecordType.POS_SALE;
	}

	/** 매핑 정본은 field-mapping §7.1 다 (field-mapping §0.2). */
	@Override
	public NormalizationRule rule() {
		return NormalizationRule.POS_SALE;
	}

	@Override
	public NormalizedCashFlow normalize(SourceRecordRef ref, PosDailySales sales) {
		if (ref.recordType() != SourceRecordType.POS_SALE) {
			throw new IllegalArgumentException("POS 매출 변환기에 다른 원본이 들어왔다: " + ref.recordType());
		}
		if (sales.netSalesAmount() < 0L) {
			// cash_flow_event_amount_ck 가 어차피 막지만, 여기서 막으면 어느 원본인지 안다.
			// 환불이 매출보다 큰 날이 실제로 있을 수 있고 그건 방향이 다른 사건이다 —
			// 지금 구조로는 표현할 수 없으므로 지어내지 않고 거부한다.
			throw new IllegalArgumentException(
					"순매출이 음수다 — 방향이 다른 사건이라 이 변환기로 표현할 수 없다 sourceRecordId="
							+ ref.sourceRecordId() + " net=" + sales.netSalesAmount());
		}
		return new NormalizedCashFlow(
				ref.businessId(),
				ref.storeId(),
				ref.sourceRecordId(),
				CashFlowEventType.POS_SALE,
				Direction.IN,
				sales.netSalesAmount(),
				FlowStatus.OBSERVED,
				midnight(sales.salesDate()),
				null,
				TransactionCategory.SALES,
				description(sales),
				CashFlowSourceType.POS,
				// BR-001 — 매출 발생 정보이며 계좌 현금 유입이 아니다.
				false,
				false,
				false,
				null,
				null,
				ClassificationSource.RULE,
				java.math.BigDecimal.ONE,
				metadata(sales),
				false,
				ReviewStatus.NEEDS_REVIEW);
	}

	/** 영업일의 KST 자정. 파생값이라는 사실은 {@code event_metadata} 가 말한다. */
	private static java.time.Instant midnight(LocalDate salesDate) {
		return salesDate.atStartOfDay(KST).toInstant();
	}

	/** 화면에 그대로 나갈 수 있는 짧은 설명. 원본에 적요라는 개념이 없어 우리가 만든다. */
	private static String description(PosDailySales sales) {
		return NormalizedCashFlow.truncate("POS 매출 " + sales.paymentMethod());
	}

	/**
	 * 버린 값이 없게 한다.
	 *
	 * <p>{@code amount} 가 순매출 하나라 총매출·취소·환불·주문수가 컬럼에서 사라진다.
	 * 정산 대사와 객단가 분석이 그 값을 쓰므로 여기 보존한다.
	 */
	private static Map<String, Object> metadata(PosDailySales sales) {
		Map<String, Object> metadata = new LinkedHashMap<>();
		metadata.put("paymentMethod", sales.paymentMethod());
		metadata.put("grossSalesAmount", sales.grossSalesAmount());
		metadata.put("cancelAmount", sales.cancelAmount());
		metadata.put("refundAmount", sales.refundAmount());
		metadata.put("orderCount", sales.orderCount());
		metadata.put("businessDay", sales.businessDay());
		metadata.put("salesDate", sales.salesDate().toString());
		// 발생 시각이 원본에 있었던 것이 아니라 salesDate 에서 만든 값이라는 표시.
		metadata.put("derivedOccurredAt", true);
		return metadata;
	}
}

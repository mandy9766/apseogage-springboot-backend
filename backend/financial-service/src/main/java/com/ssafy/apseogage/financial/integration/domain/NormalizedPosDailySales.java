package com.ssafy.apseogage.financial.integration.domain;

import java.time.LocalDate;

/**
 * 일자·결제수단 단위 매출 1건. {@code financial.pos_daily_sales} 에 대응한다.
 *
 * <p><b>이것은 현금 유입이 아니다</b> (BR-001). 현금이 되는 것은 정산 입금이므로
 * 여기서 {@code cash_flow_event} 를 만들지 않는다.
 *
 * <p>중복 방어선은 DB 의 {@code UNIQUE(data_source_id, store_id, sales_date, payment_method)} 다.
 *
 * @param netSalesAmount 원본에 없으면 {@code gross - cancel - refund} 로 계산한다.
 *                       원본 값이 있는데 계산과 다르면 원본을 보존하고 검증 경고를 남긴다
 */
public record NormalizedPosDailySales(
		Long businessId,
		ProviderCode provider,
		String storeCode,
		LocalDate salesDate,
		PosPaymentMethod paymentMethod,
		long grossSalesAmount,
		long cancelAmount,
		long refundAmount,
		long netSalesAmount,
		int orderCount,
		boolean businessDay) {
}

package com.ssafy.apseogage.financial.transaction.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * {@code financial.pos_daily_sales} 한 행 — 변환에 필요한 것만.
 *
 * <p>계좌 경로와 달리 <b>DB 에서 읽는다.</b> POS 원본은 파싱 결과가 자기 테이블에 영속돼
 * 있어 언제든 다시 변환할 수 있다 ({@code source_record} 1행 ↔ {@code pos_daily_sales} 1행).
 * 계좌 거래는 제공자 응답이 어댑터 밖으로 나오지 않아 수집 시점에만 변환할 수 있었다.
 *
 * <p>{@code integration} 의 {@code NormalizedPosDailySales} 를 쓰지 않는다. 저쪽은 파서의
 * 출력이라 {@code storeCode}·{@code provider} 같은 파일 맥락을 들고 있고 우리 내부 식별자가
 * 없다. 변환기가 필요한 것은 저장된 값이다.
 *
 * @param salesDate      영업일. 이 값이 발생 시각의 근거가 된다 — {@link PosSaleNormalizer} 참고
 * @param paymentMethod  결제수단. 같은 날이라도 수단마다 원본이 따로다
 * @param netSalesAmount {@code gross - cancel - refund}. 적재 시점에 검증된 값이다
 */
public record PosDailySales(
		LocalDate salesDate,
		String paymentMethod,
		long grossSalesAmount,
		long cancelAmount,
		long refundAmount,
		long netSalesAmount,
		int orderCount,
		boolean businessDay) {

	public PosDailySales {
		Objects.requireNonNull(salesDate, "salesDate");
		Objects.requireNonNull(paymentMethod, "paymentMethod");
	}
}

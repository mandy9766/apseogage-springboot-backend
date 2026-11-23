package com.ssafy.apseogage.financial.integration.domain;

import java.time.LocalDate;
import java.util.List;

/**
 * POS 연동 포트 (FR-DATA-005~007).
 *
 * <p>실제 연동(Toss Place)과 표준 파일 Import 가 같은 결과 타입을 만든다.
 * "실제 연동이 불가해도 표준 파일로 전체 흐름을 수행할 수 있다"(FR-DATA-005)를
 * 두 개의 다른 정규화 결과가 아니라 같은 DTO 로 만족시킨다.
 *
 * <p>결과는 일자·결제수단 단위 집계다. POS 매출은 현금 유입이 아니다 (BR-001).
 */
public interface PosPort {

	ProviderCode provider();

	boolean real();

	/**
	 * 사업장 확인용 Snapshot (FR-DATA-023).
	 *
	 * <p>사용자가 연결을 확정하기 <b>전에</b> 어떤 사업장에 붙는지 보여주기 위한 것이다.
	 * 제공되지 않는 항목은 null 로 둔다 — 채워 보이면 사용자가 잘못된 사업장을 확정한다.
	 */
	PosMerchantSnapshot fetchMerchantSnapshot(Long businessId, ProviderCredential credential, String serviceCode);

	/** 일자·결제수단 단위 매출 (FR-DATA-006). */
	List<NormalizedPosDailySales> fetchDailySales(Long businessId, ProviderCredential credential,
			String externalMerchantId, LocalDate from, LocalDate to);

	/**
	 * 상품별 매출 제공 여부 (FR-DATA-007 "제공 여부를 연결 화면에 표시한다").
	 *
	 * <p>표준 파일 경로는 일자 집계라 항상 {@code false} 다.
	 */
	boolean supportsItemLevelSales();
}

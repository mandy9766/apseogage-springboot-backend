package com.ssafy.apseogage.financial.integration.infrastructure.mock;

import com.ssafy.apseogage.financial.integration.domain.NormalizedSettlementExpectation;
import com.ssafy.apseogage.financial.integration.domain.PaymentChannel;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.SettlementImportPort;
import com.ssafy.apseogage.financial.integration.domain.SettlementImportResult;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets;
import java.io.InputStream;
import java.util.List;

/**
 * 정산 파일 Mock Adapter (FR-DATA-015, FR-DATA-021).
 *
 * <p>실제 카드·배달 정산 엑셀 샘플을 확보하지 못했다 (open-issues OI-002, OI-003).
 * 그동안 정산 흐름(예정 → 입금 대사 → Twin 반영)을 끝까지 돌려보기 위한 경로다.
 *
 * <p><b>업로드된 파일 내용을 읽지 않는다.</b> Mock 은 12개월 Seed 픽스처를 돌려준다.
 * 파일을 읽는 척하면 "샘플 없이도 파싱이 된다" 는 착각을 만든다.
 */
public class MockSettlementImportAdapter implements SettlementImportPort {

	private final SeedDatasets datasets;
	private final PaymentChannel channel;

	public MockSettlementImportAdapter(SeedDatasets datasets, PaymentChannel channel) {
		this.datasets = datasets;
		this.channel = channel;
	}

	@Override
	public ProviderCode provider() {
		return ProviderCode.MOCK;
	}

	@Override
	public boolean real() {
		return false;
	}

	@Override
	public PaymentChannel channel() {
		return channel;
	}

	@Override
	public SettlementImportResult parse(Long businessId, String originalFileName, InputStream content) {
		if (businessId == null) {
			throw new IllegalArgumentException("businessId 는 필수다 — 데이터 격리는 조회 시점에 강제한다");
		}
		List<NormalizedSettlementExpectation> rows = datasets.forBusiness(businessId).settlements(channel);
		return new SettlementImportResult(rows, List.of(), rows.size());
	}

	@Override
	public List<String> requiredColumns() {
		// Mock 은 파일을 읽지 않으므로 필수 열이 없다. 화면은 이 값이 비어 있으면
		// "표준 검증 없이 시연 데이터로 진행" 이라고 안내한다.
		return List.of();
	}
}

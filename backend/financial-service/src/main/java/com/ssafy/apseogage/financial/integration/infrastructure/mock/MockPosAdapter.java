package com.ssafy.apseogage.financial.integration.infrastructure.mock;

import com.ssafy.apseogage.financial.integration.domain.NormalizedPosDailySales;
import com.ssafy.apseogage.financial.integration.domain.PosMerchantSnapshot;
import com.ssafy.apseogage.financial.integration.domain.PosPort;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets;
import java.time.LocalDate;
import java.util.List;

/**
 * POS Mock Adapter (FR-DATA-015, FR-DATA-021).
 *
 * <p>Toss Place 접근 수단을 확보하기 전까지 POS 흐름 전체를 이 Adapter 로 돌린다
 * (open-issues OI-001).
 *
 * <p>사업장 Snapshot 은 <b>일부 항목을 일부러 비워 둔다.</b> FR-DATA-023 은 "제공 가능한
 * 항목을 사용자가 확인한 뒤 연결을 확정한다" 이므로, 화면이 "미제공" 을 실제로 그려 보는
 * 경로가 Mock 에서도 있어야 한다. 전부 채우면 그 분기가 시연에서 한 번도 안 밟힌다.
 */
public class MockPosAdapter implements PosPort {

	private final SeedDatasets datasets;

	public MockPosAdapter(SeedDatasets datasets) {
		this.datasets = datasets;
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
	public PosMerchantSnapshot fetchMerchantSnapshot(Long businessId, ProviderCredential credential,
			String serviceCode) {
		requireBusinessId(businessId);
		return new PosMerchantSnapshot(
				"mock-merchant-" + businessId,
				"앞서카페 시연점",
				"123-**-67890",
				"박사장",
				"010-****-5678",
				"서울 강남구 테헤란로 123",
				// 영업시간은 제공하지 않는 제공자를 가정한다 — "미제공" 표기 경로를 살려 둔다.
				null);
	}

	@Override
	public List<NormalizedPosDailySales> fetchDailySales(Long businessId, ProviderCredential credential,
			String externalMerchantId, LocalDate from, LocalDate to) {
		requireBusinessId(businessId);
		return datasets.forBusiness(businessId).dailySales(from, to);
	}

	@Override
	public boolean supportsItemLevelSales() {
		// 표준 파일 경로와 같은 수준으로 맞춘다. Mock 이 real 보다 많이 주면
		// 시연에서 되던 화면이 실연동에서 안 되는 일이 생긴다 (FR-DATA-007).
		return false;
	}

	private static void requireBusinessId(Long businessId) {
		if (businessId == null) {
			throw new IllegalArgumentException("businessId 는 필수다 — 데이터 격리는 조회 시점에 강제한다");
		}
	}
}

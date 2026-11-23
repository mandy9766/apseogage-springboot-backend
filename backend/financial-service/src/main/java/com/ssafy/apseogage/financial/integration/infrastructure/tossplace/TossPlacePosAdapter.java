package com.ssafy.apseogage.financial.integration.infrastructure.tossplace;

import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.NormalizedPosDailySales;
import com.ssafy.apseogage.financial.integration.domain.PosMerchantSnapshot;
import com.ssafy.apseogage.financial.integration.domain.PosPort;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationProperties;
import java.time.LocalDate;
import java.util.List;

/**
 * Toss Place POS real Adapter — <b>아직 구현하지 않았다.</b>
 *
 * <p>2026-09-08 기준 개발자센터 앱 등록·가맹점 연결 자격을 확보하지 못해
 * 단 한 번도 호출해 보지 못했다 (open-issues OI-001).
 *
 * <p>공개 문서로 확인한 것은 {@code docs/integration/capability-matrix.md} §3 에 있다 —
 * 인증({@code x-access-key} / {@code x-secret-key}), Base URL, 페이징, 호출 제한,
 * 주문·결제 필드까지 문서 근거로는 나와 있다. 그래도 여기에 구현을 채우지 않는다.
 * <b>호출해 확인하지 않은 매핑은 맞는지 알 수 없고</b>, 틀린 채로 들어가면 매출 금액이
 * 조용히 어긋난 상태로 Twin 과 Simulation 까지 흘러간다.
 *
 * <p>대신 두 가지를 보장한다.
 * <ol>
 *   <li>{@code ADAPTER_POS=real} 인데 Credential 이 비어 있으면 <b>기동 시점</b>에 실패한다.
 *       런타임에 조용히 mock 으로 떨어지지 않는다.</li>
 *   <li>Credential 이 채워져 있어도 호출하면 명확히 실패한다 — "설정은 됐는데 왜 빈 값이지"
 *       를 겪지 않도록 이유와 이슈 번호를 메시지에 담는다.</li>
 * </ol>
 *
 * <p>접근 자격을 얻으면 이 클래스만 채우면 된다. {@link PosPort} 계약과
 * {@code MockPosAdapter} 는 바뀌지 않는다 — 그것이 포트를 먼저 만든 이유다.
 */
public class TossPlacePosAdapter implements PosPort {

	private static final String NOT_IMPLEMENTED =
			"Toss Place 연동은 아직 실호출로 검증하지 않았다. ADAPTER_POS=mock 으로 두거나 "
					+ "표준 POS 파일(POS_SALES)을 쓴다 (open-issues OI-001)";

	public TossPlacePosAdapter(IntegrationProperties.TossPlace config) {
		if (isBlank(config.baseUrl()) || isBlank(config.clientId()) || isBlank(config.clientSecret())) {
			throw new IllegalStateException(
					"ADAPTER_POS=real 인데 TOSS_PLACE_BASE_URL / TOSS_PLACE_CLIENT_ID / TOSS_PLACE_CLIENT_SECRET "
							+ "가 비어 있다. 2026-09-08 기준 접근 수단 미확보 (open-issues OI-001)");
		}
	}

	@Override
	public ProviderCode provider() {
		return ProviderCode.TOSS_PLACE;
	}

	@Override
	public boolean real() {
		return true;
	}

	@Override
	public PosMerchantSnapshot fetchMerchantSnapshot(Long businessId, ProviderCredential credential,
			String serviceCode) {
		throw notImplemented();
	}

	@Override
	public List<NormalizedPosDailySales> fetchDailySales(Long businessId, ProviderCredential credential,
			String externalMerchantId, LocalDate from, LocalDate to) {
		throw notImplemented();
	}

	@Override
	public boolean supportsItemLevelSales() {
		// 문서상 orderLineItems 로 제공될 가능성이 높지만 필드명·수량 타입을 확인하지 못했다.
		// 모르는 것을 true 로 두면 화면이 "상품별 매출 제공" 이라고 잘못 안내한다 (FR-DATA-007).
		return false;
	}

	private IntegrationException notImplemented() {
		return new IntegrationException(IntegrationErrorType.UNKNOWN, ProviderCode.TOSS_PLACE, null, NOT_IMPLEMENTED);
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}
}

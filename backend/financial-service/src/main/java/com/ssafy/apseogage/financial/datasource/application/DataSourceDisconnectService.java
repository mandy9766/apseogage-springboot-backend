package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.domain.ConnectionStatus;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceRepository;
import com.ssafy.apseogage.financial.datasource.infrastructure.ExternalCredentialRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * DS-05 데이터 소스 연결 해제.
 *
 * <h2>수집한 거래를 지우지 않는다</h2>
 * 신규 수집만 멈춘다. {@code source_record}·{@code collection_*} 를 그대로 두므로
 * 사용자가 DS-04 로 되살리면 과거 이력이 이어진다.
 *
 * <h2>{@code keepData=false} 를 무시한다 (D-10 · OI-028)</h2>
 * MVP 는 물리 삭제를 하지 않는다. 그러면 {@code keepData=false} 요청에
 * {@code keptTransactions: 0} 을 돌려주는 것이 <b>거짓</b>이 되므로,
 * 파라미터를 무시하고 <b>실제 보존 건수</b>를 그대로 내린다.
 *
 * <p>즉 이 API 는 사용자가 요청한 것과 다르게 동작한다. 그 사실을 숨기지 않고
 * OI-028 에 남겼다 — 대안은 계약에 있는 파라미터를 {@code 400} 으로 거부하는 것이고,
 * 그쪽이 계약을 더 크게 깬다.
 *
 * <h2>멱등하다</h2>
 * 이미 {@code DISCONNECTED} 인 소스에 다시 호출해도 {@code 200} 이다. 단
 * {@code disconnected_at} 과 {@code revoked_at} 을 <b>덮어쓰지 않는다</b> —
 * 멱등은 "같은 결과" 이지 "같은 일을 다시 함" 이 아니고, 덮어쓰면 최초 해제 시각을 잃는다.
 */
@Service
public class DataSourceDisconnectService {

	/** 소스 유형별로 못 쓰게 되는 기능. 저장할 컬럼이 없어 코드에 둔다. */
	private static final Map<SourceKind, List<String>> AFFECTED_FEATURES =
			new EnumMap<>(Map.of(
					SourceKind.BANK_ACCOUNT, List.of("현금 잔액 추적", "입출금 기반 반복 탐지"),
					SourceKind.HELD_CARD, List.of("보유 카드 거래·청구 신규 수집"),
					SourceKind.LOAN, List.of("부채 상환 계획", "이자 부담 분석"),
					SourceKind.POS, List.of("POS 매출 패턴", "요일·시간대 매출 분석"),
					SourceKind.CARD_SETTLEMENT, List.of("카드 정산 예정 입금", "정산 대사"),
					SourceKind.DELIVERY_SETTLEMENT, List.of("배달 정산 예정 입금", "정산 대사")));

	/**
	 * 보존 정책 안내.
	 *
	 * <p><b>기간을 쓰지 않는다</b> (D-10 · OI-027). {@code ds.md} 예시의 "90일" 은
	 * NFR-031 에 근거가 없다. 근거 없는 기간을 사용자에게 약속하면 나중에 그 약속을
	 * 지키거나 번복해야 한다. 기간이 확정되면 이 문구와 {@code ds.md} 를 함께 고친다.
	 */
	private static final String RETENTION_POLICY =
			"이미 수집한 거래는 그대로 보존되며 신규 수집만 중단됩니다. 보존 기간은 별도 안내를 따릅니다.";

	private final DataSourceRepository dataSources;
	private final ExternalCredentialRepository credentials;
	private final Clock clock;

	public DataSourceDisconnectService(DataSourceRepository dataSources,
			ExternalCredentialRepository credentials, Clock clock) {

		this.dataSources = dataSources;
		this.credentials = credentials;
		this.clock = clock;
	}

	@Transactional
	public DisconnectResult disconnect(long businessId, String dataSourceId) {
		DataSourceEntity source = dataSources
				.findByBusinessIdAndPublicIdForUpdate(businessId, dataSourceId)
				// 없는 자원과 타 사업장 자원을 구분하지 않는다 (규약 §2).
				.orElseThrow(() -> new BusinessException(ErrorCode.DATA_SOURCE_NOT_FOUND));

		SourceKind kind = SourceKind.fromStorage(source.sourceType())
				// 계약이 표현할 수 없는 행은 존재를 드러내지 않는다 (OI-032).
				.orElseThrow(() -> new BusinessException(ErrorCode.DATA_SOURCE_NOT_FOUND));

		Instant now = clock.instant();
		boolean alreadyDisconnected =
				ConnectionStatus.DISCONNECTED.name().equals(source.connectionStatus());

		long revoked = 0;
		if (!alreadyDisconnected) {
			source.markDisconnected(now);
			revoked = credentials.revokeByDataSource(businessId, source.dataSourceId(), now);
		}

		// keptTransactions 는 실제 보존 건수다. keepData 를 보지 않는다 (D-10).
		long keptTransactions = dataSources.countRecordsByBusinessId(businessId).stream()
				.filter(row -> source.dataSourceId().equals(row.getDataSourceId()))
				.mapToLong(DataSourceRepository.SourceRecordCount::getRecordCount)
				.sum();

		return new DisconnectResult(
				source.publicId(),
				ConnectionStatus.DISCONNECTED,
				keptTransactions,
				AFFECTED_FEATURES.getOrDefault(kind, List.of()),
				RETENTION_POLICY,
				credentialRevoked(businessId, source.dataSourceId(), revoked, alreadyDisconnected));
	}

	/**
	 * 저장된 연결정보를 폐기했는가.
	 *
	 * <p>"폐기했다" 고 말하려면 실제로 폐기했거나, <b>애초에 폐기할 것이 없었어야</b> 한다.
	 * 계좌 소스는 후자다 — OI-005 Q1 이 D 로 확정돼 저장하는 자격증명이 없다.
	 * 이미 해제된 소스도 이전 호출에서 폐기가 끝났으므로 {@code true} 다.
	 */
	private boolean credentialRevoked(long businessId, Long dataSourceId,
			long revokedNow, boolean alreadyDisconnected) {

		if (revokedNow > 0 || alreadyDisconnected) {
			return true;
		}
		// 살아 있는 자격증명 행이 하나도 없으면 폐기할 것이 없었다는 뜻이다.
		return credentials.countByBusinessIdAndDataSourceId(businessId, dataSourceId) == 0;
	}

	/**
	 * DS-05 응답.
	 *
	 * @param keptTransactions 보존되는 거래 건수. {@code keepData} 와 무관한 실제 값이다
	 * @param affectedFeatures 사용 불가해지는 기능
	 * @param credentialRevoked 저장된 연결정보 폐기 여부
	 */
	public record DisconnectResult(
			String dataSourceId,
			ConnectionStatus status,
			long keptTransactions,
			List<String> affectedFeatures,
			String dataRetentionPolicy,
			boolean credentialRevoked) {

		public DisconnectResult {
			affectedFeatures = affectedFeatures == null ? List.of() : List.copyOf(affectedFeatures);
		}
	}
}

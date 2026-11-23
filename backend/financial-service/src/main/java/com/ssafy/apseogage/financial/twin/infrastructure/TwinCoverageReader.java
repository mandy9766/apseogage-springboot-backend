package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.time.Instant;
import java.time.OffsetDateTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Twin 버전의 자료 범위와 미확정 건수 (BE-018 · FR-TWIN-008).
 *
 * <p>한 번의 조회로 버전 헤더에 필요한 값을 모은다. 따로 읽으면 조회 사이에 새 이벤트가
 * 들어와 "구간은 9월까지인데 건수는 10월치를 센" 버전이 만들어진다.
 *
 * <h2>{@code unmatched_settlement_count} 가 0 인 것의 뜻</h2>
 * {@code settlement_expectation} 중 확정된 MATCHED만 제외한다 (SET-01·02).
 * PENDING·UNMATCHED·DELAYED·AMOUNT_MISMATCH는 모두 미확정이다.
 * 0은 해당 범위에 미확정 정산이 없다는 뜻이며, 정산 원자료가 모두 확보됐다는 뜻은 아니다.
 *
 * <h2>{@code unclassified_transaction_count} 에서 빼는 것</h2>
 * 정산 파일({@code SETTLEMENT_FILE})의 {@code SETTLEMENT}·{@code EXPECTED} 행은 분류할 거래가 아니라
 * 입금 예정이다 (2026-09-26 demo-realism-polish §1). 계좌(BANK)의 정산 입금은 그대로 센다.
 * {@code TransactionListReader} 와 같은 조건이다.
 */
@Component
public class TwinCoverageReader {

	/**
	 * 자료 구간은 {@code cash_flow_event} 의 실제 발생 시각으로 잡는다.
	 *
	 * <p>{@code occurred_at} 이 없는 예정 이벤트는 구간 계산에서 뺀다 —
	 * 보유 일수는 "우리가 가진 과거 자료의 길이" 이지 미래 예정까지가 아니다.
	 * 미래를 포함하면 자료가 3개월뿐인 사업장이 정산 예정 때문에 HIGH 로 올라간다.
	 */
	/**
	 * {@code source_synced_at} 은 {@code data_source.last_success_at} 이다.
	 * {@code last_synced_at} 은 {@code financial_account} 쪽 컬럼이라 이름이 비슷하지만
	 * 다른 테이블이다 — 원자료의 마지막 동기화 시각은 소스 단위로 잡는다.
	 */
	private static final String SQL = """
			SELECT
			  (SELECT MIN(e.occurred_at) FROM financial.cash_flow_event e
			    WHERE e.business_id = :businessId
			      AND (CAST(:storeId AS BIGINT) IS NULL OR e.store_id = :storeId OR e.store_id IS NULL)
			      AND e.is_excluded = FALSE
			      AND e.occurred_at IS NOT NULL)                               AS data_start,
			  (SELECT MAX(e.occurred_at) FROM financial.cash_flow_event e
			    WHERE e.business_id = :businessId
			      AND (CAST(:storeId AS BIGINT) IS NULL OR e.store_id = :storeId OR e.store_id IS NULL)
			      AND e.is_excluded = FALSE
			      AND e.occurred_at IS NOT NULL)                               AS data_end,
			  (SELECT COUNT(*) FROM financial.cash_flow_event e
			    WHERE e.business_id = :businessId
			      AND (CAST(:storeId AS BIGINT) IS NULL OR e.store_id = :storeId OR e.store_id IS NULL)
			      AND e.is_excluded = FALSE
			      AND e.classification_source = 'UNCLASSIFIED'
			      AND NOT (e.source_type = 'SETTLEMENT_FILE' AND e.event_type = 'SETTLEMENT'
			               AND e.flow_status = 'EXPECTED'))                    AS unclassified,
			  (SELECT COUNT(*) FROM financial.settlement_expectation s
			    WHERE s.business_id = :businessId
			      AND (CAST(:storeId AS BIGINT) IS NULL OR s.store_id = :storeId OR s.store_id IS NULL)
			      AND s.settlement_status <> 'MATCHED')                        AS unmatched,
			  (SELECT MAX(d.last_success_at) FROM financial.data_source d
			    WHERE d.business_id = :businessId
			      AND (CAST(:storeId AS BIGINT) IS NULL OR d.store_id = :storeId OR d.store_id IS NULL)) AS source_synced_at
			""";

	private final JdbcClient jdbcClient;

	public TwinCoverageReader(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	/**
	 * @param coverageDays 자료 보유 일수. 자료가 없으면 {@code 0} 이다 —
	 *                     NULL 로 두면 읽는 쪽이 "모른다" 와 "없다" 를 구분하지 못한다
	 */
	public record Coverage(Instant dataStart, Instant dataEnd, int coverageDays,
			int unclassifiedCount, int unmatchedSettlementCount, Instant sourceSyncedAt) {}

	public Coverage read(TwinScope scope) {
		return jdbcClient.sql(SQL)
				.param("businessId", scope.businessId())
				.param("storeId", scope.storeId())
				.query((rs, rowNum) -> {
					Instant start = instant(rs.getObject("data_start", OffsetDateTime.class));
					Instant end = instant(rs.getObject("data_end", OffsetDateTime.class));
					int days = 0;
					if (start != null && end != null) {
						// 하루치만 있어도 1일로 센다. 0 은 자료가 아예 없다는 뜻으로 남긴다.
						days = (int) java.time.Duration.between(start, end).toDays() + 1;
					}
					return new Coverage(start, end, days,
							rs.getInt("unclassified"), rs.getInt("unmatched"),
							instant(rs.getObject("source_synced_at", OffsetDateTime.class)));
				})
				.single();
	}

	private static Instant instant(OffsetDateTime value) {
		return value == null ? null : value.toInstant();
	}
}

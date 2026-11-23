package com.ssafy.apseogage.financial.settlement.infrastructure;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.settlement.domain.SettlementEstimator;
import com.ssafy.apseogage.financial.settlement.domain.SettlementEstimator.Deposit;
import com.ssafy.apseogage.financial.settlement.domain.SettlementEstimator.Sale;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 원본 원장은 읽기만 한다. 입금 분류를 추정하거나 BE-016 대사 링크를 쓰지 않는다. */
@Repository
public class SettlementEvidenceReader {

	public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
	private final JdbcTemplate jdbc;

	public SettlementEvidenceReader(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	public record Scope(long businessId, long storeId, long posSourceId, long bankSourceId,
			String posPublicId, String bankPublicId, boolean isMock, String seedVersion) {}
	public record Observations(LocalDate from, LocalDate through, LocalDate salesThrough,
			List<Sale> sales, List<Deposit> deposits) {}
	private record Source(long id, Long storeId, boolean mock, String seedVersion) {}

	public Scope resolve(long businessId, long storeId, String posPublicId, String bankPublicId) {
		Source pos = source(businessId, storeId, posPublicId, "POS", false);
		Source bank = source(businessId, storeId, bankPublicId, "BANK_ACCOUNT", true);
		if (pos.mock() != bank.mock() || pos.mock() && (pos.seedVersion() == null
				|| pos.seedVersion().isBlank() || !Objects.equals(pos.seedVersion(), bank.seedVersion()))) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "실제 자료와 샘플 자료 또는 서로 다른 샘플을 함께 사용할 수 없습니다.");
		}
		return new Scope(businessId, storeId, pos.id(), bank.id(), posPublicId, bankPublicId, pos.mock(), pos.seedVersion());
	}

	private Source source(long businessId, long storeId, String publicId, String type, boolean shared) {
		return jdbc.query("""
				SELECT data_source_id,store_id,is_mock,seed_version FROM financial.data_source
				WHERE business_id=? AND public_id=? AND source_type=? AND (store_id=? OR (? AND store_id IS NULL))
				""", (rs, n) -> new Source(rs.getLong("data_source_id"), rs.getObject("store_id", Long.class),
						rs.getBoolean("is_mock"), rs.getString("seed_version")), businessId, publicId, type, storeId, shared)
				.stream().findFirst().orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
	}

	public Observations read(Scope scope, Instant now) {
		LocalDate through = now.atZone(ZONE).toLocalDate();
		LocalDate from = through.minusDays(89);
		LocalDate salesThrough = through.minusDays(SettlementEstimator.MAX_LAG);
		var sales = jdbc.query("""
				SELECT sales_date,net_sales_amount FROM financial.pos_daily_sales
				WHERE business_id=? AND store_id=? AND data_source_id=? AND payment_method='CARD'
				  AND sales_date BETWEEN ? AND ? AND net_sales_amount>0 AND cancel_amount>=0 AND refund_amount>=0
				  AND gross_sales_amount::numeric - cancel_amount::numeric - refund_amount::numeric = net_sales_amount
				ORDER BY sales_date,pos_daily_sales_id
				""", (rs, n) -> new Sale(rs.getObject("sales_date", LocalDate.class), rs.getLong("net_sales_amount")),
				scope.businessId(), scope.storeId(), scope.posSourceId(), from, salesThrough);
		var deposits = jdbc.query("""
				SELECT c.public_id,c.occurred_at,c.amount FROM financial.cash_flow_event c
				JOIN financial.source_record r ON r.source_record_id=c.source_record_id
				WHERE c.business_id=? AND c.store_id=? AND r.business_id=c.business_id
				  AND (r.store_id IS NULL OR r.store_id=c.store_id) AND r.data_source_id=?
				  AND r.record_type='BANK_TRANSACTION' AND c.source_type='BANK'
				  AND c.flow_status='OBSERVED' AND c.direction='IN' AND c.amount>0
				  AND c.event_type='SETTLEMENT' AND c.user_confirmed AND c.affects_cash_balance AND NOT c.is_excluded
				  AND NOT EXISTS (SELECT 1 FROM financial.cash_flow_event duplicate
				      WHERE duplicate.source_record_id=c.source_record_id AND duplicate.cash_flow_event_id<>c.cash_flow_event_id
				        AND duplicate.flow_status='OBSERVED' AND duplicate.source_type='BANK'
				        AND duplicate.direction='IN' AND duplicate.affects_cash_balance AND NOT duplicate.is_excluded)
				  AND c.occurred_at>=? AND c.occurred_at<=?
				ORDER BY c.occurred_at,c.public_id
				""", (rs, n) -> new Deposit(rs.getString("public_id"),
						rs.getObject("occurred_at", OffsetDateTime.class).atZoneSameInstant(ZONE).toLocalDate(), rs.getLong("amount")),
				scope.businessId(), scope.storeId(), scope.bankSourceId(), from.atStartOfDay(ZONE).toOffsetDateTime(), now.atOffset(java.time.ZoneOffset.UTC));
		return new Observations(from, through, salesThrough, sales, deposits);
	}
}

package com.ssafy.apseogage.financial.settlement.infrastructure;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.settlement.application.SettlementAssumptionService.Decision;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementEvidenceReader.Scope;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SettlementAssumptionStore {

	private final JdbcTemplate jdbc;
	public SettlementAssumptionStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }
	public record Stored(Decision decision, String requestHash) {}

	public Optional<Stored> read(Scope scope) { return select(scope, false); }

	/**
	 * 결정과 예정 생성을 POS 소스 단위로 직렬화한다. 은행별 행 잠금만으로는
	 * 다른 은행의 첫 승인이 추가되는 것을 막지 못한다. 항상 가정/원본 행보다 먼저 잡는다.
	 * NO KEY UPDATE는 FK 확인의 KEY SHARE와 충돌하지 않는다.
	 */
	public boolean lockPosSource(long businessId, long storeId, long posSourceId) {
		return !jdbc.queryForList("""
				SELECT data_source_id FROM financial.data_source
				WHERE business_id=? AND store_id=? AND data_source_id=? AND source_type='POS'
				FOR NO KEY UPDATE
				""", Long.class, businessId, storeId, posSourceId).isEmpty();
	}

	/** 호출자의 트랜잭션 안에서 최초 생성과 기존 결정을 직렬화한다. */
	public Stored lock(Scope scope) {
		if (!lockPosSource(scope.businessId(), scope.storeId(), scope.posSourceId())) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
		jdbc.update("""
				INSERT INTO financial.settlement_assumption (business_id,store_id,pos_source_id,bank_source_id)
				VALUES (?,?,?,?) ON CONFLICT DO NOTHING
				""", scope.businessId(), scope.storeId(), scope.posSourceId(), scope.bankSourceId());
		return select(scope, true).orElseThrow();
	}

	private Optional<Stored> select(Scope scope, boolean lock) {
		return jdbc.query("""
				SELECT version,status,approved_rate,approved_lag_days,evidence_hash,request_hash,decided_at
				FROM financial.settlement_assumption WHERE business_id=? AND store_id=? AND pos_source_id=? AND bank_source_id=?
				""" + (lock ? " FOR UPDATE" : ""), (rs, n) -> {
			var at = rs.getObject("decided_at", OffsetDateTime.class);
			return new Stored(new Decision(rs.getLong("version"), rs.getString("status"), rs.getBigDecimal("approved_rate"),
					rs.getObject("approved_lag_days", Integer.class), rs.getString("evidence_hash"), at == null ? null : at.toInstant()), rs.getString("request_hash"));
		}, scope.businessId(), scope.storeId(), scope.posSourceId(), scope.bankSourceId()).stream().findFirst();
	}

	public Decision save(Scope scope, Decision decision, long userId, String requestHash, String snapshot) {
		jdbc.update("""
				UPDATE financial.settlement_assumption SET version=?,status=?,approved_rate=?,approved_lag_days=?,
				evidence_hash=?,request_hash=?,decided_by=?,decided_at=?
				WHERE business_id=? AND store_id=? AND pos_source_id=? AND bank_source_id=?
				""", decision.version(), decision.status(), decision.effectiveDeductionRate(), decision.lagCalendarDays(),
				decision.evidenceHash(), requestHash, userId, decision.decidedAt().atOffset(ZoneOffset.UTC),
				scope.businessId(), scope.storeId(), scope.posSourceId(), scope.bankSourceId());
		jdbc.update("""
				INSERT INTO financial.settlement_assumption_revision (business_id,store_id,pos_source_id,bank_source_id,
				version,status,approved_rate,approved_lag_days,evidence_hash,request_hash,decided_by,decided_at,estimate_snapshot)
				VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb)
				""", scope.businessId(), scope.storeId(), scope.posSourceId(), scope.bankSourceId(), decision.version(), decision.status(),
				decision.effectiveDeductionRate(), decision.lagCalendarDays(), decision.evidenceHash(), requestHash, userId,
				decision.decidedAt().atOffset(ZoneOffset.UTC), snapshot);
		return read(scope).orElseThrow().decision();
	}
}

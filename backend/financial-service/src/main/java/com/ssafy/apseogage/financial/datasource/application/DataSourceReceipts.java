package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.heldcard.domain.HeldCardHash;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/** The response and source mutation commit together. Redis is an admission/cache layer. */
@Component
public class DataSourceReceipts {

	private static final Logger log = LoggerFactory.getLogger(DataSourceReceipts.class);
	private final JdbcTemplate jdbc;
	private final TransactionTemplate transaction;
	private final ObjectMapper json;
	private final IdempotencyGuard guard;

	public DataSourceReceipts(JdbcTemplate jdbc, TransactionTemplate transaction,
			ObjectMapper json, IdempotencyGuard guard) {
		this.jdbc = jdbc;
		this.transaction = transaction;
		this.json = json;
		this.guard = guard;
	}

	public <T> T execute(long business, String operation, String key, Object command,
			String authorizationCode, Class<T> responseType, Supplier<T> write,
			Function<T, String> sourceId) {
		// Record field order is stable; JSON preserves nulls and field boundaries.
		// Persist only the scoped digest, never credentials or a separate credential hash.
		String hash = HeldCardHash.sha256(json.writeValueAsString(new Object[] {
				"ds-receipt-v1", business, operation, key, command, authorizationCode
		}));
		boolean[] reserved = {false};
		boolean[] replay = {false};
		T result;
		try {
			result = transaction.execute(status -> {
				jdbc.query("select pg_advisory_xact_lock(?,?)", rs -> {}, 23301,
						(business + ":" + operation + ":" + key).hashCode());
				var prior = jdbc.query("""
						SELECT request_hash, response_json::text
						FROM financial.data_source_request_receipt
						WHERE business_id = ? AND operation = ? AND idempotency_key = ?
						""", (rs, n) -> new String[] {rs.getString(1), rs.getString(2)},
						business, operation, key);
				if (!prior.isEmpty()) {
					if (!hash.equals(prior.getFirst()[0])) {
						throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
					}
					replay[0] = true;
					return json.readValue(prior.getFirst()[1], responseType);
				}
				// Redis-only legacy results cannot prove request equality.
				if (guard.reserve(business, operation, key).isPresent()) {
					throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
				}
				reserved[0] = true;
				T created = write.get();
				jdbc.update("""
						INSERT INTO financial.data_source_request_receipt
						    (business_id, operation, idempotency_key, request_hash,
						     data_source_public_id, response_json)
						VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb))
						""", business, operation, key, hash, sourceId.apply(created),
						json.writeValueAsString(created));
				return created;
			});
		} catch (RuntimeException failure) {
			if (reserved[0]) {
				guard.release(business, operation, key);
			}
			throw failure;
		}
		if (!replay[0]) {
			try {
				guard.complete(business, operation, key, sourceId.apply(result));
			} catch (RuntimeException failure) {
				// The DB commit succeeded. Retries recover without this cache entry.
				log.warn("Data source receipt committed; Redis completion unavailable. operation={}", operation);
			}
		}
		return result;
	}
}

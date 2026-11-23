package com.ssafy.apseogage.simulation.card.infrastructure;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * CARD-02 멱등 기록 (V20 {@code simulation.scenario_card_idempotency}).
 *
 * <p>조회는 <b>반드시 시나리오 행을 잠근 트랜잭션 안</b>에서 한다. 잠금 밖에서 읽으면 경합에서
 * 진 쪽이 이미 "없음" 을 본 뒤라 카드를 또 만들고 UNIQUE 충돌로 409 가 나는데, 본문이 같은데
 * "다른 본문 재사용" 코드를 주는 셈이라 계약 위반이다 ({@code common.md} §8.4).
 * {@code BusinessService.create} 가 {@code findByIdForUpdate} 안에서 조회한 것과 같은 이유다.
 *
 * <p>UNIQUE 제약은 최종 방어선으로 남긴다 — 애플리케이션 조회가 먼저 막고, 제약은 그것이
 * 뚫렸을 때를 위한 것이다 ({@code IdempotencyGuard} javadoc 의 NFR-003 규범과 같다).
 */
@Repository
public class JdbcCardIdempotencyRepository {

	/** 저장된 멱등 기록. {@code cardPublicId} 는 공개 ID 다 — 카드 행은 버전마다 재삽입된다. */
	public record Record(String idempotencyKey, String requestHash, String cardPublicId, long createdVersionNo) {}

	private final NamedParameterJdbcTemplate jdbc;

	public JdbcCardIdempotencyRepository(DataSource source) {
		this.jdbc = new NamedParameterJdbcTemplate(source);
	}

	public Optional<Record> find(long scenarioId, String idempotencyKey) {
		List<Record> found = jdbc.query("""
				SELECT idempotency_key, request_hash, card_public_id, created_version_no
				  FROM simulation.scenario_card_idempotency
				 WHERE scenario_id=:scenario AND idempotency_key=:key""",
				Map.of("scenario", scenarioId, "key", idempotencyKey),
				(rs, row) -> new Record(rs.getString("idempotency_key"), rs.getString("request_hash"),
						rs.getString("card_public_id"), rs.getLong("created_version_no")));
		return found.isEmpty() ? Optional.empty() : Optional.of(found.get(0));
	}

	public void save(long scenarioId, String idempotencyKey, String requestHash,
			String cardPublicId, long createdVersionNo, OffsetDateTime now) {
		var params = new MapSqlParameterSource()
				.addValue("scenario", scenarioId)
				.addValue("key", idempotencyKey)
				.addValue("hash", requestHash)
				.addValue("card", cardPublicId)
				.addValue("version", createdVersionNo)
				.addValue("now", now);
		jdbc.update("""
				INSERT INTO simulation.scenario_card_idempotency
				       (scenario_id, idempotency_key, request_hash, card_public_id, created_version_no, created_at)
				VALUES (:scenario, :key, :hash, :card, :version, :now)""", params);
	}
}

package com.ssafy.apseogage.financial.transaction.infrastructure;

import com.ssafy.apseogage.financial.transaction.domain.ApplyScope;
import com.ssafy.apseogage.financial.transaction.domain.ScopeToken;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 적용 대상을 읽는다 ({@code TX-05} · {@code TX-02} 의 2단계).
 *
 * <p><b>JPA 엔티티를 만들지 않는다.</b> {@code cash_flow_event} 의 쓰기 주인은
 * {@code BE-013}(정규화)이 될 예정이고, 여기서 엔티티를 만들면 그 작업과 중복된다. 그리고
 * 이 기능의 핵심 연산은 {@code FOR UPDATE} 와 단일 {@code UPDATE} 라 JPA 로 감싸면 보장
 * 범위가 흐려진다 (Spec §핵심 설계 8).
 *
 * <p>시각은 KST 로 고정한다. 서버 기본 타임존에 기대면 환경마다 다른 문자열이 나오고,
 * 그 값이 {@code scopeToken} 입력이라 <b>토큰이 환경에 따라 달라진다.</b>
 */
@Component
public class ClassificationScopeReader {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	/** 대상 한 건. {@code publicId} 는 응답·토큰에, 내부 PK 는 갱신에 쓴다. */
	public record Target(
			long cashFlowEventId,
			String publicId,
			long classificationVersion,
			String direction,
			String counterparty,
			OffsetDateTime occurredAt,
			long amount,
			String category) {

		ScopeToken.Member toMember() {
			return new ScopeToken.Member(publicId, classificationVersion, direction, counterparty,
					occurredAt == null ? null : occurredAt.atZoneSameInstant(KST).toOffsetDateTime().toString());
		}
	}

	/** 기준 거래. 대상 조건을 여기서 뽑는다. */
	public record BaseTransaction(
			long cashFlowEventId,
			String publicId,
			Long storeId,
			String direction,
			String counterparty) {
	}

	private final JdbcClient jdbc;

	public ClassificationScopeReader(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * 기준 거래를 찾는다.
	 *
	 * <p>{@code businessId} 까지 조건에 넣는다 — 타 사업장 거래는 <b>없는 것으로</b> 보이게
	 * 한다. {@code 403} 을 쓰면 자원 존재가 새어 나간다 (공통규약 §7).
	 */
	public Optional<BaseTransaction> findBase(long businessId, long storeId, String publicId) {
		return jdbc.sql("""
						SELECT cash_flow_event_id, public_id, store_id, direction,
						       counterparty_name_normalized
						  FROM financial.cash_flow_event
						 WHERE public_id = :publicId
						   AND business_id = :businessId
						   AND store_id = :storeId
						""")
				.param("publicId", publicId)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.query((rs, n) -> new BaseTransaction(
						rs.getLong("cash_flow_event_id"),
						rs.getString("public_id"),
						(Long) rs.getObject("store_id"),
						rs.getString("direction"),
						rs.getString("counterparty_name_normalized")))
				.optional();
	}

	/**
	 * 적용 대상을 읽는다.
	 *
	 * <p>{@code SAME_MERCHANT} 의 대상은 <b>서버가 정한다</b> — 클라이언트가 보낸 목록을 받지
	 * 않는다 (Spec §핵심 설계 1). 거래처가 비어 있으면 범위를 넓히지 않고 기준 거래만 본다.
	 *
	 * @param forUpdate {@code true} 면 조회된 행을 잠근다. <b>삽입은 막지 못한다</b> — 존재하지
	 *                  않는 행을 잠글 수 없다. 신규 유입은 {@code scopeToken} 비교가 잡는다
	 *                  (Spec §핵심 설계 8)
	 */
	public List<Target> findTargets(
			long businessId, long storeId, BaseTransaction base, ApplyScope scope, boolean forUpdate) {

		boolean bulk = scope.isBulk() && base.counterparty() != null && !base.counterparty().isBlank();
		String sql = """
				SELECT cash_flow_event_id, public_id, classification_version, direction,
				       counterparty_name_normalized, occurred_at, amount, category
				  FROM financial.cash_flow_event
				 WHERE business_id = :businessId
				   AND store_id = :storeId
				   AND (:bulk = false AND cash_flow_event_id = :baseId
				        OR :bulk = true
				           AND counterparty_name_normalized = :counterparty
				           AND direction = :direction)
				 ORDER BY cash_flow_event_id
				""" + (forUpdate ? " FOR UPDATE" : "");

		return jdbc.sql(sql)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.param("bulk", bulk)
				.param("baseId", base.cashFlowEventId())
				.param("counterparty", base.counterparty())
				.param("direction", base.direction())
				.query((rs, n) -> new Target(
						rs.getLong("cash_flow_event_id"),
						rs.getString("public_id"),
						rs.getLong("classification_version"),
						rs.getString("direction"),
						rs.getString("counterparty_name_normalized"),
						rs.getObject("occurred_at", OffsetDateTime.class),
						rs.getLong("amount"),
						rs.getString("category")))
				.list();
	}

	/** 대상 집합의 다이제스트. 조건 문자열까지 넣어 다른 범위가 같은 토큰을 갖지 않게 한다. */
	public String tokenOf(ApplyScope scope, long storeId, BaseTransaction base, List<Target> targets) {
		String condition = scope.isBulk()
				? "counterparty=" + base.counterparty() + ";direction=" + base.direction()
				: "transaction=" + base.publicId();
		return ScopeToken.of(scope, storeId, condition, targets.stream().map(Target::toMember).toList());
	}

	/** 실제로 적용될 범위. 거래처가 없으면 넓히지 않는다 — 응답에 이 값을 밝힌다. */
	public ApplyScope effectiveScope(ApplyScope requested, BaseTransaction base) {
		boolean namable = base.counterparty() != null && !base.counterparty().isBlank();
		return requested.isBulk() && namable ? ApplyScope.SAME_MERCHANT : ApplyScope.THIS_ONLY;
	}
}

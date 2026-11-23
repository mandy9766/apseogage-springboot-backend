package com.ssafy.apseogage.financial.transaction.infrastructure;

import com.ssafy.apseogage.financial.transaction.domain.RuleStatus;
import com.ssafy.apseogage.financial.common.text.MerchantNameNormalizer;
import com.ssafy.apseogage.financial.transaction.domain.RuleType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 분류 규칙 저장 ({@code TX-02} 의 규칙 생성·갱신, {@code TX-03}, {@code TX-04}).
 *
 * <p><b>거래처 단위 직렬화의 지점이다.</b> {@code SAME_MERCHANT} 적용과 되돌리기가 모두 이
 * 행을 잠그므로, 같은 거래처에 대한 요청이 줄을 선다. 기준 거래를 잠그는 것으로는 부족하다 —
 * 같은 거래처의 서로 다른 기준 거래에서 오면 다른 행을 잡아 동시에 진행된다
 * (Spec §핵심 설계 8).
 */
@Component
public class ClassificationRuleStore {

	public record Rule(
			long id,
			String publicId,
			String counterparty,
			String direction,
			String category,
			String storedType,
			RuleStatus status,
			boolean excluded,
			String excludeReason,
			Long storeId,
			OffsetDateTime createdAt) {

		/** 생성 주체. V1의 적용 대상과 TX-02 저장 형식을 원본 그대로 보존한 채 해석한다. */
		public RuleType type() {
			return RuleType.fromColumn(storedType);
		}

		/** V1 시절 규칙 — 매장이 없어 <b>사업장 전체</b>에 걸린다. */
		public boolean businessWide() {
			return storeId == null;
		}

		/**
		 * 되돌릴 수 있는가.
		 *
		 * <p>저장하지 않고 파생한다. 저장하면 {@code rule_status} 와 어긋날 수 있다.
		 *
		 * <p>셋을 모두 만족해야 한다.
		 * <ul>
		 *   <li>{@code ACTIVE} — 이미 되돌린 것을 두 번 되돌리면 스냅샷이 두 번 덮인다
		 *   <li>원래 저장값이 {@code USER_INPUT} — TX-02의 복원 이력 형식을 지원하는 규칙이다.
		 *       V1 사용자 규칙도 생성 주체는 같지만 기존 적용의 복원 근거를 보장할 수 없다
		 *   <li><b>매장 범위</b> — 사업장 공통 규칙(V1 시절, {@code store_id IS NULL})을
		 *       매장 경로에서 되돌리면 <b>다른 매장까지 영향을 준다.</b> 그 매장 사용자는
		 *       예고 없이 규칙을 잃는다. 목록에는 보이되 여기서는 되돌리지 않는다
		 * </ul>
		 */
		public boolean revertible() {
			return status == RuleStatus.ACTIVE && RuleType.USER_INPUT.name().equals(storedType) && !businessWide();
		}
	}

	private final JdbcClient jdbc;

	public ClassificationRuleStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** INSERT 와 잠금 사이에 되돌리기가 끼어들 수 있는 횟수의 상한. 둘째 시도에서 거의 항상 끝난다. */
	private static final int ACQUIRE_ATTEMPTS = 3;

	/**
	 * 규칙을 확보하고 잠근다.
	 *
	 * <p><b>먼저 만들고 잠근다.</b> 부분 유니크 인덱스만으로는 동시 요청 중 하나가 제약 위반으로
	 * 실패할 뿐 흐름이 정의되지 않는다. {@code ON CONFLICT DO NOTHING} 으로 이긴 쪽의 행을
	 * 만들고, <b>진 쪽은 실패하지 않고 그 행을 잠근 뒤 갱신으로 이어간다</b>
	 * (Spec §핵심 설계 8 가).
	 *
	 * <p><b>왜 반복하는가.</b> {@code DO NOTHING} 은 충돌한 기존 행을 <b>잠그지 않는다.</b> 그래서
	 * INSERT 와 {@code FOR UPDATE} 사이에 다른 트랜잭션의 되돌리기가 커밋되면 잠글 {@code ACTIVE}
	 * 행이 없다. 잠금이 그 트랜잭션에 막혀 있다가 커밋 뒤 재평가돼 빈 결과가 되는 경로도 같다.
	 * 그때는 다시 만들면 된다 — 되돌려진 행은 부분 인덱스 밖이라 새 INSERT 가 통한다.
	 * 재확보 뒤의 대상 검증은 호출자가 그대로 이어간다 (Spec §핵심 설계 8 — 만들고 잠그는 사이).
	 *
	 * @return 상한 안에 확보하지 못하면 비어 있다. 판정은 호출자가 한다 — 저장소가 업무 예외를
	 *         던지지 않는다
	 */
	public Optional<Rule> acquire(long businessId, long storeId, long actorUserId,
			String counterparty, String direction,
			String category, boolean excluded, String excludeReason, OffsetDateTime now) {

		counterparty = MerchantNameNormalizer.normalize(counterparty);
		if (counterparty == null) {
			throw new IllegalArgumentException("A classification rule requires an identifiable merchant");
		}
		for (int attempt = 0; attempt < ACQUIRE_ATTEMPTS; attempt++) {
			insertIfAbsent(businessId, storeId, actorUserId, counterparty, direction,
					category, excluded, excludeReason, now);
			Optional<Rule> locked = lockActive(storeId, counterparty, direction);
			if (locked.isPresent()) {
				return locked;
			}
		}
		return Optional.empty();
	}

	/** 같은 거래처의 {@code ACTIVE} 규칙이 없을 때만 만든다. 있으면 아무것도 하지 않고 잠그지도 않는다. */
	private void insertIfAbsent(long businessId, long storeId, long actorUserId,
			String counterparty, String direction,
			String category, boolean excluded, String excludeReason, OffsetDateTime now) {

		// 분류와 제외는 다른 축이다. 분류 없이 제외만 하는 규칙도 정상이며,
		// 그때 category 에 임의의 값을 채우지 않는다 (BR-013).
		jdbc.sql("""
						INSERT INTO financial.classification_rule
						  (business_id, created_by_user_id, rule_type, merchant_name_normalized,
						   direction, category, is_excluded, exclude_reason,
						   apply_scope, rule_status, public_id, store_id,
						   created_at, updated_at)
						VALUES
						  (:businessId, :actor, 'USER_INPUT', :counterparty,
						   :direction, :category, :excluded, :excludeReason,
						   'SAME_MERCHANT', 'ACTIVE',
						   'rule_' || replace(gen_random_uuid()::text, '-', ''), :storeId,
						   :now, :now)
						ON CONFLICT (store_id, merchant_name_normalized, direction)
						  WHERE rule_status = 'ACTIVE'
						DO NOTHING
						""")
				.param("businessId", businessId)
				.param("storeId", storeId)
				.param("actor", actorUserId)
				.param("counterparty", counterparty)
				.param("direction", direction)
				.param("category", category)
				.param("excluded", excluded)
				.param("excludeReason", excludeReason)
				.param("now", now)
				.update();
	}

	/** 거래처의 {@code ACTIVE} 규칙을 잠근다. */
	public Optional<Rule> lockActive(long storeId, String counterparty, String direction) {
		return jdbc.sql(baseSelect() + """
						 WHERE store_id = :storeId
						   AND merchant_name_normalized = :counterparty
						   AND direction = :direction
						   AND rule_status = 'ACTIVE'
						 FOR UPDATE
						""")
				.param("storeId", storeId)
				.param("counterparty", counterparty)
				.param("direction", direction)
				.query(this::map)
				.optional();
	}

	/**
	 * 공개 식별자로 잠근다. 되돌리기가 쓴다.
	 *
	 * <p><b>{@code store_id IS NULL} 도 받는다.</b> V1 시절 규칙에는 매장이 없고 승급이 그것을
	 * 지어내지 않았다 (BR-013). 매장으로만 거르면 그 규칙은 되돌릴 수도 없이 조용히 사라진다.
	 */
	public Optional<Rule> lockByPublicId(long businessId, long storeId, String publicId) {
		return jdbc.sql(baseSelect() + """
						 WHERE public_id = :publicId
						   AND business_id = :businessId
						   AND (store_id = :storeId OR store_id IS NULL)
						 FOR UPDATE
						""")
				.param("publicId", publicId)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.query(this::map)
				.optional();
	}

	/**
	 * 규칙이 담은 결정을 갱신한다. 같은 값이면 건드리지 않는다.
	 *
	 * <p>{@code null} 인 항목은 "이번 요청이 정하지 않았다" 는 뜻이라 기존 값을 유지한다 —
	 * 분류만 바꾸는 요청이 제외 결정을 지우지 않는다.
	 */
	public void updateDecision(long ruleId, String category, Boolean excluded, String excludeReason,
			OffsetDateTime now) {

		jdbc.sql("""
						UPDATE financial.classification_rule
						   SET category = coalesce(cast(:category AS varchar), category),
						       is_excluded = coalesce(cast(:excluded AS boolean), is_excluded),
						       exclude_reason = CASE
						           WHEN coalesce(cast(:excluded AS boolean), is_excluded)
						           THEN coalesce(cast(:excludeReason AS varchar), exclude_reason)
						           ELSE NULL END,
						       updated_at = :now
						 WHERE classification_rule_id = :id
						""")
				.param("id", ruleId).param("category", category)
				.param("excluded", excluded).param("excludeReason", excludeReason)
				.param("now", now)
				.update();
	}

	/** 되돌린다. 행을 지우지 않는다 — 감사 이력이 남아야 한다 ({@code FR-DATA-013}). */
	public void markReverted(long ruleId, OffsetDateTime now) {
		jdbc.sql("""
						UPDATE financial.classification_rule
						   SET rule_status = 'REVERTED', updated_at = :now
						 WHERE classification_rule_id = :id
						""")
				.param("id", ruleId).param("now", now)
				.update();
	}

	/**
	 * {@code TX-03} 목록. 적용 건수는 이력에서 파생한다 — 저장하면 어긋난다.
	 *
	 * <p><b>매장이 없는 V1 시절 규칙도 함께 내린다.</b> 감추면 사용자는 자기가 만든 규칙이
	 * 사라진 줄 알고, 되돌릴 방법도 없어진다. 새 규칙은 항상 매장을 갖는다({@link #acquire}).
	 */
	public List<Rule> list(long businessId, long storeId, int page, int size) {
		return jdbc.sql(baseSelect() + """
						 WHERE business_id = :businessId
						   AND (store_id = :storeId OR store_id IS NULL)
						 ORDER BY created_at DESC, classification_rule_id DESC
						 LIMIT :size OFFSET :offset
						""")
				.param("businessId", businessId).param("storeId", storeId)
				.param("size", size).param("offset", (long) page * size)
				.query(this::map)
				.list();
	}

	public long count(long businessId, long storeId) {
		return jdbc.sql("""
						SELECT count(*) FROM financial.classification_rule
						 WHERE business_id = :businessId
						   AND (store_id = :storeId OR store_id IS NULL)
						""")
				.param("businessId", businessId).param("storeId", storeId)
				.query(Long.class).single();
	}

	/** 이 규칙이 지금 소유한 거래 수. {@code appliedCount} 다. */
	public long appliedCount(long ruleId) {
		return jdbc.sql("""
						SELECT count(*) FROM financial.cash_flow_event e
						 JOIN financial.transaction_classification_change c
						   ON c.transaction_classification_change_id = e.owning_change_id
						 WHERE c.classification_rule_id = :ruleId
						""")
				.param("ruleId", ruleId)
				.query(Long.class).single();
	}

	private String baseSelect() {
		return """
				SELECT classification_rule_id, public_id, merchant_name_normalized, direction,
				       category, rule_type, rule_status, is_excluded, exclude_reason,
				       store_id, created_at
				  FROM financial.classification_rule
				""";
	}

	private Rule map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
		return new Rule(
				rs.getLong("classification_rule_id"),
				rs.getString("public_id"),
				rs.getString("merchant_name_normalized"),
				rs.getString("direction"),
				rs.getString("category"),
				// V1 행의 MERCHANT / DESCRIPTION / AMOUNT_RANGE · ARCHIVED 를 valueOf 로 읽으면 500 이다.
				// 생성 주체로 접어 저장하면 V1 사용자 규칙의 되돌리기까지 잘못 허용하게 된다.
				rs.getString("rule_type"),
				RuleStatus.fromColumn(rs.getString("rule_status")),
				rs.getBoolean("is_excluded"),
				rs.getString("exclude_reason"),
				(Long) rs.getObject("store_id"),
				rs.getObject("created_at", OffsetDateTime.class));
	}
}

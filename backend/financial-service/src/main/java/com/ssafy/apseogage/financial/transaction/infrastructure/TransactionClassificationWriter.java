package com.ssafy.apseogage.financial.transaction.infrastructure;

import com.ssafy.apseogage.financial.transaction.domain.ChangeKind;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 거래 분류를 바꾸고 그 변경을 남긴다 ({@code TX-02} · {@code TX-04}).
 *
 * <p>세 가지 불변식이 이 클래스에 걸려 있다.
 *
 * <ol>
 *   <li><b>검증한 대상만 갱신한다.</b> 갱신은 {@code WHERE cash_flow_event_id IN (:ids)} 이고
 *       거래처 조건을 다시 조회하지 않는다. 조건으로 다시 조회하면 검증 이후 커밋된 신규
 *       거래까지 바뀐다 — 사용자가 보지 못한 거래다 (Spec §핵심 설계 8)
 *   <li><b>실제로 달라질 때만 버전을 올린다.</b> 같은 값을 다시 쓰는 요청이 버전을 올리면
 *       아무것도 바꾸지 않은 요청이 남의 토큰을 무효화한다 (Spec §핵심 설계 4)
 *   <li><b>이력은 append-only 다.</b> {@code UPDATE}·{@code DELETE} 를 하지 않는다.
 *       {@code FR-DATA-013} 의 감사 이력 보존이 여기 걸려 있다
 * </ol>
 */
@Component
public class TransactionClassificationWriter {

	/** 한 거래의 분류 상태. 변경 전후를 같은 모양으로 다룬다. */
	public record State(
			String category,
			boolean excluded,
			String excludeReason,
			String memo,
			String classificationSource,
			boolean userConfirmed, boolean oneTime) {
	}

	/** 적용할 결정. {@code null} 은 "바꾸지 않는다" 다. */
	public record Decision(String category, Boolean excluded, String excludeReason, String memo, Boolean oneTime) {
		public Decision(String category, Boolean excluded, String excludeReason, String memo) {
			this(category, excluded, excludeReason, memo, null);
		}

		public State applyTo(State current) {
			boolean nextExcluded = excluded != null ? excluded : current.excluded();
			return new State(
					category != null ? category : current.category(),
					nextExcluded,
					// 제외가 풀리면 사유도 사라진다 — 짝 CHECK 가 DB 에서도 막는다.
					nextExcluded ? (excluded != null ? excludeReason : current.excludeReason()) : null,
					memo != null ? memo : current.memo(),
					"USER_INPUT",
					true, oneTime != null ? oneTime : current.oneTime());
		}
	}

	private final JdbcClient jdbc;

	public TransactionClassificationWriter(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * 잠긴 대상들의 현재 상태.
	 *
	 * <p><b>소유 포인터를 함께 읽는다.</b> 값이 같아도 소유가 규칙에서 사용자로 넘어가는
	 * 경우가 있고, 그것을 모르면 되돌리기가 사용자 결정을 지운다 (Spec §핵심 설계 7).
	 */
	public List<StateOf> statesOf(List<Long> eventIds) {
		if (eventIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("""
						SELECT cash_flow_event_id, category, is_excluded, exclude_reason, memo,
						       classification_source, user_confirmed, owning_change_id, is_one_time
						  FROM financial.cash_flow_event
						 WHERE cash_flow_event_id IN (:ids)
						 ORDER BY cash_flow_event_id
						""")
				.param("ids", eventIds)
				.query((rs, n) -> new StateOf(
						rs.getLong("cash_flow_event_id"),
						new State(
								rs.getString("category"),
								rs.getBoolean("is_excluded"),
								rs.getString("exclude_reason"),
								rs.getString("memo"),
								rs.getString("classification_source"),
								rs.getBoolean("user_confirmed"), rs.getBoolean("is_one_time")),
						(Long) rs.getObject("owning_change_id")))
				.list();
	}

	/** 이 규칙이 지금 이 거래를 소유하고 있는지. 없으면 소유 이전이다. */
	public boolean ownedBy(Long owningChangeId, long ruleId) {
		if (owningChangeId == null) {
			return false;
		}
		return jdbc.sql("""
						SELECT count(*) FROM financial.transaction_classification_change
						 WHERE transaction_classification_change_id = :id
						   AND classification_rule_id = :ruleId
						   AND change_kind = 'RULE_APPLY'
						""")
				.param("id", owningChangeId).param("ruleId", ruleId)
				.query(Integer.class).single() > 0;
	}

	public record StateOf(long cashFlowEventId, State state, Long owningChangeId) {
	}

	/**
	 * 한 거래를 갱신한다.
	 *
	 * <p>같은 값이면 갱신하지 않는다 — {@code IS DISTINCT FROM} 이 아니라 호출자가 상태를
	 * 비교해 거른다. 버전 증가와 이력 기록이 같은 판단을 써야 하기 때문이다.
	 *
	 * @return 실제로 바뀐 행 수 (0 또는 1)
	 */
	public int applyTo(long eventId, State next, Long owningChangeId, OffsetDateTime now) {
		return jdbc.sql("""
						UPDATE financial.cash_flow_event
						   SET category = :category,
						       is_excluded = :excluded,
						       exclude_reason = :excludeReason,
						       memo = :memo,
						       classification_source = :source,
						       user_confirmed = :confirmed,
						       is_one_time = :oneTime,
						       owning_change_id = :owning,
						       classification_version = classification_version + 1,
						       updated_at = :now
						 WHERE cash_flow_event_id = :id
						""")
				.param("id", eventId)
				.param("category", next.category())
				.param("excluded", next.excluded())
				.param("excludeReason", next.excludeReason())
				.param("memo", next.memo())
				.param("source", next.classificationSource())
				.param("confirmed", next.userConfirmed())
				.param("oneTime", next.oneTime())
				.param("owning", owningChangeId)
				.param("now", now)
				.update();
	}

	/** 변경을 남기고 그 식별자를 돌려준다. {@code RULE_APPLY} 면 소유 포인터가 이것을 가리킨다. */
	public long record(long eventId, Long ruleId, ChangeKind kind, State before, State after,
			long actorUserId, String requestId, OffsetDateTime now) {

		return jdbc.sql("""
						INSERT INTO financial.transaction_classification_change
						  (cash_flow_event_id, classification_rule_id, change_kind,
						   before_category, before_is_excluded, before_exclude_reason, before_memo,
						   before_classification_source, before_user_confirmed,
						   after_category, after_is_excluded, after_exclude_reason, after_memo,
						   after_classification_source, after_user_confirmed,
						   before_is_one_time, after_is_one_time, actor_user_id, request_id, changed_at)
						VALUES
						  (:eventId, :ruleId, :kind,
						   :bCategory, :bExcluded, :bReason, :bMemo, :bSource, :bConfirmed,
						   :aCategory, :aExcluded, :aReason, :aMemo, :aSource, :aConfirmed,
						   :bOneTime, :aOneTime, :actor, :requestId, :now)
						RETURNING transaction_classification_change_id
						""")
				.param("eventId", eventId).param("ruleId", ruleId).param("kind", kind.name())
				.param("bCategory", before.category()).param("bExcluded", before.excluded())
				.param("bReason", before.excludeReason()).param("bMemo", before.memo())
				.param("bSource", before.classificationSource()).param("bConfirmed", before.userConfirmed())
				.param("aCategory", after.category()).param("aExcluded", after.excluded())
				.param("aReason", after.excludeReason()).param("aMemo", after.memo())
				.param("aSource", after.classificationSource()).param("aConfirmed", after.userConfirmed())
				.param("bOneTime", before.oneTime()).param("aOneTime", after.oneTime())
				.param("actor", actorUserId).param("requestId", requestId).param("now", now)
				.query(Long.class).single();
	}

	/** 소유 포인터만 옮긴다. 값이 그대로일 때도 소유는 바뀔 수 있다. */
	public void takeOwnership(long eventId, long changeId, OffsetDateTime now) {
		jdbc.sql("""
						UPDATE financial.cash_flow_event
						   SET owning_change_id = :changeId,
						       classification_version = classification_version + 1,
						       updated_at = :now
						 WHERE cash_flow_event_id = :id
						   AND owning_change_id IS DISTINCT FROM :changeId
						""")
				.param("id", eventId).param("changeId", changeId).param("now", now)
				.update();
	}

	/**
	 * 되돌린다 — <b>판정과 복원이 한 문장이다.</b>
	 *
	 * <p>나누면 그 사이에 소유가 바뀐다. 마지막 조건({@code owning_change_id = ...})이 소유
	 * 판정이고, 규칙 적용 이후 개별로 수정된 거래는 포인터가 끊겨 <b>자동으로 건너뛴다</b>
	 * (Spec §핵심 설계 7).
	 *
	 * @return 실제로 복원된 거래 수
	 */
	public List<Long> revert(long ruleId, OffsetDateTime now) {
		return jdbc.sql("""
						UPDATE financial.cash_flow_event e
						   SET category = c.before_category,
						       is_excluded = c.before_is_excluded,
						       exclude_reason = c.before_exclude_reason,
						       memo = c.before_memo,
						       classification_source = c.before_classification_source,
						       user_confirmed = c.before_user_confirmed,
						       owning_change_id = NULL,
						       classification_version = e.classification_version + 1,
						       updated_at = :now
						  FROM financial.transaction_classification_change c
						 WHERE c.classification_rule_id = :ruleId
						   AND c.change_kind = 'RULE_APPLY'
						   AND e.cash_flow_event_id = c.cash_flow_event_id
						   AND e.owning_change_id = c.transaction_classification_change_id
						RETURNING e.cash_flow_event_id
						""")
				.param("ruleId", ruleId).param("now", now)
				.query(Long.class)
				.list();
	}

	/**
	 * 되돌리기 대상이 될 수 있었던 거래의 <b>중복 제거</b> 집합 크기.
	 *
	 * <p>이력 행 수로 세면 한 거래에 {@code RULE_APPLY} 가 둘 쌓였을 때 정상 복원인데도
	 * 건너뜀으로 계산된다 (Spec §핵심 설계 7).
	 */
	public int everOwnedCount(long ruleId) {
		return jdbc.sql("""
						SELECT count(DISTINCT cash_flow_event_id)
						  FROM financial.transaction_classification_change
						 WHERE classification_rule_id = :ruleId AND change_kind = 'RULE_APPLY'
						""")
				.param("ruleId", ruleId)
				.query(Integer.class).single();
	}

	/**
	 * 되돌리기 직전 상태 — {@code REVERT} 이력의 {@code before_*} 는 이 값이다.
	 *
	 * <p><b>읽으면서 잠근다.</b> 잠그지 않으면 이 조회와 복원 {@code UPDATE} 사이에 개별
	 * 수정이 커밋될 수 있다. 그러면 {@code UPDATE} 는 소유 조건 때문에 그 거래를 건너뛰는데
	 * 감사 기록은 처음 읽은 목록 전부에 남아, <b>실제로 되돌리지 않은 거래에 {@code REVERT}
	 * 가 생긴다.</b>
	 */
	public List<StateOf> ownedStates(long ruleId) {
		return jdbc.sql("""
						SELECT e.cash_flow_event_id, e.category, e.is_excluded, e.exclude_reason,
						       e.memo, e.classification_source, e.user_confirmed, e.owning_change_id, e.is_one_time
						  FROM financial.cash_flow_event e
						  JOIN financial.transaction_classification_change c
						    ON c.transaction_classification_change_id = e.owning_change_id
						 WHERE c.classification_rule_id = :ruleId
						 ORDER BY e.cash_flow_event_id
						 FOR UPDATE OF e
						""")
				.param("ruleId", ruleId)
				.query((rs, n) -> new StateOf(
						rs.getLong("cash_flow_event_id"),
						new State(
								rs.getString("category"),
								rs.getBoolean("is_excluded"),
								rs.getString("exclude_reason"),
								rs.getString("memo"),
								rs.getString("classification_source"),
								rs.getBoolean("user_confirmed"), rs.getBoolean("is_one_time")),
						(Long) rs.getObject("owning_change_id")))
				.list();
	}

	/** 복원 뒤 상태 — {@code REVERT} 이력의 {@code after_*} 다. */
	public List<StateOf> statesOfIds(List<Long> ids) {
		return statesOf(ids);
	}
}

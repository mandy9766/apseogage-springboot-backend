package com.ssafy.apseogage.financial.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.transaction.application.ClassificationRuleRevert;
import com.ssafy.apseogage.financial.transaction.application.ClassificationScopeQuery;
import com.ssafy.apseogage.financial.transaction.application.TransactionClassificationChange;
import com.ssafy.apseogage.financial.transaction.domain.ApplyScope;
import com.ssafy.apseogage.financial.transaction.infrastructure.ClassificationRuleStore;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.Decision;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * 규칙 확보(INSERT)와 잠금(FOR UPDATE) 사이에 되돌리기가 커밋되는 경합 (2차 코드 리뷰 P2).
 *
 * <p>{@code ON CONFLICT DO NOTHING} 은 충돌한 기존 행을 잠그지 않는다. 그 틈에 다른 트랜잭션이
 * 그 규칙을 되돌리면 잠글 {@code ACTIVE} 행이 없다. 고치기 전 코드는 여기서
 * {@code IllegalStateException} — 500 — 이었다.
 *
 * <p>프로덕션 코드에 테스트 분기를 넣지 않는다. 저장소를 감싸 <b>그 시점</b>에만 개입한다
 * ({@code TransactionClassificationConcurrencyTest} 와 같은 방식).
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, TransactionClassificationRuleAcquireTest.Hooks.class})
class TransactionClassificationRuleAcquireTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final long ACTOR = 9001L;

	@TestConfiguration(proxyBeanMethods = false)
	static class Hooks {

		/** 첫 {@code lockActive} 직전에 한 번만 실행된다. 재시도의 두 번째 잠금은 그대로 지나간다. */
		static final AtomicReference<Runnable> BEFORE_FIRST_LOCK = new AtomicReference<>();
		/** {@code lockActive} 가 몇 번 불렸나 — 재시도가 실제로 일어났는지 본다. */
		static final AtomicInteger LOCK_CALLS = new AtomicInteger();

		@Bean
		@Primary
		ClassificationRuleStore hookedRules(JdbcClient jdbc) {
			return new ClassificationRuleStore(jdbc) {
				@Override
				public Optional<Rule> lockActive(long storeId, String counterparty, String direction) {
					LOCK_CALLS.incrementAndGet();
					Runnable interleave = BEFORE_FIRST_LOCK.getAndSet(null);
					if (interleave != null) {
						interleave.run();
					}
					return super.lockActive(storeId, counterparty, direction);
				}
			};
		}
	}

	@Autowired
	private TransactionClassificationChange change;

	@Autowired
	private ClassificationRuleRevert revert;

	@Autowired
	private ClassificationScopeQuery scopeQuery;

	@Autowired
	private JdbcClient jdbc;

	@BeforeEach
	void seed() {
		Hooks.BEFORE_FIRST_LOCK.set(null);
		Hooks.LOCK_CALLS.set(0);

		jdbc.sql("UPDATE financial.cash_flow_event SET owning_change_id = NULL").update();
		jdbc.sql("DELETE FROM financial.transaction_classification_change").update();
		jdbc.sql("DELETE FROM financial.cash_flow_event").update();
		jdbc.sql("DELETE FROM financial.classification_rule").update();

		insert("cfe_a", "MERCHANT_A");
		insert("cfe_b", "MERCHANT_A");
	}

	@Test
	@DisplayName("규칙이 대상을 소유하지 않았다면 — 다시 만들어 적용된다. 500 이 아니다")
	void reacquiresWhenRuleIsRevertedBetweenInsertAndLock() {
		// 같은 거래처의 ACTIVE 규칙이 이미 있다. 거래는 소유하지 않는다 (직접 넣었다).
		String existing = insertActiveRule("MERCHANT_A", "TAX_ETC");

		// INSERT 가 이 규칙과 충돌해 아무것도 하지 않은 직후, 별 트랜잭션이 실제 경로로 되돌린다.
		Hooks.BEFORE_FIRST_LOCK.set(() -> inAnotherTransaction(
				() -> revert.revert(BUSINESS_ID, STORE_ID, ACTOR, "side", existing)));

		TransactionClassificationChange.Result result = bulk("PAYROLL");

		assertThat(Hooks.LOCK_CALLS.get()).as("첫 잠금이 비어 한 번 더 만들었다").isEqualTo(2);
		assertThat(result.affectedTransactionCount()).isEqualTo(2);
		assertThat(result.createdRule()).isNotNull();
		assertThat(result.createdRule().publicId()).as("되돌려진 규칙이 아니라 새 규칙이다").isNotEqualTo(existing);
		assertThat(statusOf(existing)).isEqualTo("REVERTED");
		assertThat(activeRuleCount()).isEqualTo(1);
		assertThat(categoryOf("cfe_a")).isEqualTo("PAYROLL");
		assertThat(categoryOf("cfe_b")).isEqualTo("PAYROLL");
	}

	@Test
	@DisplayName("규칙이 대상을 소유했다면 — 재확보 뒤 토큰 검증이 409 로 막는다. 조용히 덮지 않는다")
	void tokenCheckStillRunsAfterReacquire() {
		// 규칙이 실제 적용을 거쳐 두 거래를 소유한다.
		TransactionClassificationChange.Result first = bulk("PAYROLL");
		String owning = first.createdRule().publicId();
		String confirmed = token("cfe_a");
		// 첫 적용의 잠금 1회는 이 시나리오의 관심이 아니다 — 두 번째 요청 안의 횟수만 센다.
		Hooks.LOCK_CALLS.set(0);

		// 두 번째 일괄의 INSERT 직후 그 규칙을 되돌린다 — 두 거래의 classification_version 이 오른다.
		Hooks.BEFORE_FIRST_LOCK.set(() -> inAnotherTransaction(
				() -> revert.revert(BUSINESS_ID, STORE_ID, ACTOR, "side", owning)));

		assertThatThrownBy(() -> change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", "cfe_a",
				ApplyScope.SAME_MERCHANT, new Decision("TAX_ETC", null, null, null), confirmed))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.CLASSIFICATION_SCOPE_CHANGED));

		assertThat(Hooks.LOCK_CALLS.get()).as("재확보는 됐다 — 막은 것은 토큰 검증이다").isEqualTo(2);
		// 롤백됐다. 재확보로 만든 규칙도 남지 않고, 거래는 되돌린 상태 그대로다.
		assertThat(activeRuleCount()).isZero();
		assertThat(categoryOf("cfe_a")).isNull();
		assertThat(categoryOf("cfe_b")).isNull();
	}

	// ─────────────────────────────────────────────────────────

	/** 호출 스레드의 트랜잭션에 합류하지 않도록 새 스레드에서 돌리고 끝까지 기다린다. */
	private static void inAnotherTransaction(Runnable work) {
		AtomicReference<Throwable> failure = new AtomicReference<>();
		Thread side = new Thread(() -> {
			try {
				work.run();
			} catch (Throwable e) {
				failure.set(e);
			}
		}, "side-transaction");
		side.start();
		try {
			side.join(20_000);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		assertThat(side.isAlive()).as("별 트랜잭션이 20초 안에 끝났다 — 막혔다면 잠금 순서가 틀렸다").isFalse();
		if (failure.get() != null) {
			throw new AssertionError("별 트랜잭션이 실패했다", failure.get());
		}
	}

	private void insert(String publicId, String merchant) {
		jdbc.sql("""
						INSERT INTO financial.cash_flow_event
						  (business_id, event_type, direction, amount, flow_status, occurred_at,
						   source_type, affects_cash_balance, is_excluded, is_one_time,
						   created_at, updated_at, counterparty_name, counterparty_name_normalized,
						   classification_source, user_confirmed, review_status, store_id, public_id)
						VALUES (:b, 'FIXED_OPEX', 'OUT', 100000, 'OBSERVED', now(), 'BANK', true,
						        false, false, now(), now(), :m, :m, 'MERCHANT_RULE', false, 'NONE',
						        :s, :p)
						""")
				.param("b", BUSINESS_ID).param("s", STORE_ID).param("m", merchant).param("p", publicId)
				.update();
	}

	/** {@code acquire} 가 만드는 것과 같은 모양의 ACTIVE 규칙. 거래는 소유하지 않는다. */
	private String insertActiveRule(String merchant, String category) {
		String publicId = "rule_existing";
		jdbc.sql("""
						INSERT INTO financial.classification_rule
						  (business_id, created_by_user_id, rule_type, merchant_name_normalized, direction,
						   category, is_excluded, exclude_reason, apply_scope, rule_status, public_id, store_id,
						   created_at, updated_at)
						VALUES (:b, :actor, 'USER_INPUT', :m, 'OUT', :c, false, NULL, 'SAME_MERCHANT', 'ACTIVE',
						        :p, :s, now(), now())
						""")
				.param("b", BUSINESS_ID).param("actor", ACTOR).param("m", merchant).param("c", category)
				.param("p", publicId).param("s", STORE_ID)
				.update();
		return publicId;
	}

	private String token(String publicId) {
		return scopeQuery.of(BUSINESS_ID, STORE_ID, publicId, ApplyScope.SAME_MERCHANT).scopeToken();
	}

	private TransactionClassificationChange.Result bulk(String category) {
		return change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", "cfe_a",
				ApplyScope.SAME_MERCHANT, new Decision(category, null, null, null), token("cfe_a"));
	}

	private String categoryOf(String publicId) {
		return jdbc.sql("SELECT category FROM financial.cash_flow_event WHERE public_id=:p")
				.param("p", publicId).query(String.class).optional().orElse(null);
	}

	private String statusOf(String rulePublicId) {
		return jdbc.sql("SELECT rule_status FROM financial.classification_rule WHERE public_id=:p")
				.param("p", rulePublicId).query(String.class).single();
	}

	private int activeRuleCount() {
		return jdbc.sql("SELECT count(*) FROM financial.classification_rule WHERE rule_status='ACTIVE'")
				.query(Integer.class).single();
	}
}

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
import com.ssafy.apseogage.financial.transaction.domain.ChangeKind;
import com.ssafy.apseogage.financial.transaction.infrastructure.ClassificationScopeReader;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.Decision;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.State;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.StateOf;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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
 * 동시 트랜잭션 경합 · 검증 직후 삽입 · 감사 실패 롤백을 <b>실제로 실행</b>해 확인한다.
 *
 * <p>제약(유니크·FK) 검증과는 다른 것을 본다. 제약은 "두 행이 생기지 않는다" 만 말하고,
 * <b>두 요청이 섞이지 않는가 · 검증한 것만 바뀌는가 · 실패가 전부 되돌아가는가</b> 는
 * 말하지 않는다.
 *
 * <p>경합은 <b>스레드 둘</b>로 만든다. 서비스가 {@code @Transactional} 이므로 스레드마다
 * 별 트랜잭션이 열린다. 잠금이 실제로 줄을 세우는지, 뒤 요청이 조용히 덮지 않는지를 본다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, TransactionClassificationConcurrencyTest.Hooks.class})
class TransactionClassificationConcurrencyTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final long ACTOR = 9001L;

	/**
	 * 검증 직후 신규 거래를 커밋시키고, 감사 기록을 실패시키는 훅.
	 *
	 * <p>프로덕션 코드에 테스트 분기를 넣지 않는다. 대신 두 빈을 감싸 <b>그 시점</b>에만
	 * 개입한다.
	 */
	@TestConfiguration(proxyBeanMethods = false)
	static class Hooks {

		static final AtomicBoolean INSERT_AFTER_LOCK = new AtomicBoolean(false);
		static final AtomicBoolean FAIL_AUDIT = new AtomicBoolean(false);

		/** 되돌리기의 복원 전 조회 직후, 별 연결로 소유를 끊으려 시도한다. */
		static final AtomicBoolean STEAL_DURING_REVERT = new AtomicBoolean(false);
		/** 그 시도가 실제로 성공했는지 — 잠금이 있으면 실패한다. */
		static volatile String STEAL_RESULT = null;

		/** 대상 행을 잠근 직후 신호한다. 테스트가 그 사이에 경쟁자를 띄운다. */
		static volatile CountDownLatch LOCKED = null;
		/** 신호 뒤 여기서 기다린다. 테스트가 풀어 줄 때까지 잠금을 쥔 채로 멈춘다. */
		static volatile CountDownLatch PROCEED = null;

		@Bean
		@Primary
		ClassificationScopeReader hookedReader(JdbcClient jdbc, DataSource dataSource) {
			return new ClassificationScopeReader(jdbc) {
				@Override
				public List<Target> findTargets(long businessId, long storeId,
						BaseTransaction base, ApplyScope scope, boolean forUpdate) {

					List<Target> targets = super.findTargets(businessId, storeId, base, scope, forUpdate);
					if (forUpdate && INSERT_AFTER_LOCK.compareAndSet(true, false)) {
						// 잠근 뒤·다이제스트 검증 직전에 별 연결로 새 거래를 커밋한다.
						// FOR UPDATE 는 존재하지 않는 행을 잠글 수 없으므로 이것은 막히지 않는다.
						insertCommitted(dataSource, "cfe_injected", "MERCHANT_A");
					}
					if (forUpdate) {
						CountDownLatch locked = LOCKED;
						CountDownLatch proceed = PROCEED;
						if (locked != null) {
							locked.countDown();
						}
						if (proceed != null) {
							try {
								proceed.await(20, TimeUnit.SECONDS);
							} catch (InterruptedException e) {
								Thread.currentThread().interrupt();
							}
						}
					}
					return targets;
				}
			};
		}

		@Bean
		@Primary
		TransactionClassificationWriter hookedWriter(JdbcClient jdbc, DataSource dataSource) {
			final DataSource dataSourceRef = dataSource;
			return new TransactionClassificationWriter(jdbc) {
				@Override
				public long record(long eventId, Long ruleId, ChangeKind kind, State before, State after,
						long actorUserId, String requestId, OffsetDateTime now) {

					if (FAIL_AUDIT.get()) {
						throw new IllegalStateException("감사 기록 실패(테스트)");
					}
					return super.record(eventId, ruleId, kind, before, after, actorUserId, requestId, now);
				}

				@Override
				public List<StateOf> ownedStates(long ruleId) {
					List<StateOf> owned = super.ownedStates(ruleId);
					if (STEAL_DURING_REVERT.compareAndSet(true, false)) {
						// 복원 전 조회와 복원 UPDATE 사이의 창. 여기서 개별 수정이 커밋되면
						// UPDATE 는 소유 조건 때문에 그 거래를 건너뛰는데, 감사를 처음 읽은
						// 목록으로 남기면 되돌리지 않은 거래에 REVERT 가 생긴다.
						STEAL_RESULT = stealOwnership(dataSourceRef);
					}
					return owned;
				}
			};
		}
	}

	/**
	 * 별 연결로 {@code cfe_b} 의 규칙 소유를 끊으려 시도한다.
	 *
	 * <p>{@code ownedStates} 가 대상 행을 잠갔으면 <b>여기서 막힌다.</b> 무한정 기다리면
	 * 교착이므로 {@code lock_timeout} 을 짧게 두고 실패를 그대로 돌려준다.
	 *
	 * @return {@code "committed"} — 잠금이 없어 끼어들었다. {@code "blocked"} — 막혔다
	 */
	private static String stealOwnership(DataSource dataSource) {
		try (var c = dataSource.getConnection()) {
			c.setAutoCommit(true);
			try (var st = c.createStatement()) {
				st.execute("SET lock_timeout = '1s'");
				st.executeUpdate("UPDATE financial.cash_flow_event"
						+ " SET owning_change_id = NULL, category = 'TAX_ETC',"
						+ "     classification_version = classification_version + 1"
						+ " WHERE public_id = 'cfe_b'");
			}
			return "committed";
		} catch (Exception blocked) {
			return "blocked";
		}
	}

	/** 바깥 트랜잭션과 무관하게 <b>커밋</b>한다. 경합을 만들려면 실제로 보여야 한다. */
	private static void insertCommitted(DataSource dataSource, String publicId, String merchant) {
		try (var c = dataSource.getConnection()) {
			c.setAutoCommit(true);
			try (var st = c.prepareStatement("""
					INSERT INTO financial.cash_flow_event
					  (business_id, event_type, direction, amount, flow_status, occurred_at,
					   source_type, affects_cash_balance, is_excluded, is_one_time,
					   created_at, updated_at, counterparty_name, counterparty_name_normalized,
					   classification_source, user_confirmed, review_status, store_id, public_id)
					VALUES (?, 'FIXED_OPEX', 'OUT', 100000, 'OBSERVED', now(), 'BANK', true, false, false,
					        now(), now(), ?, ?, 'MERCHANT_RULE', false, 'NONE', ?, ?)
					""")) {
				st.setLong(1, BUSINESS_ID);
				st.setString(2, merchant);
				st.setString(3, merchant);
				st.setLong(4, STORE_ID);
				st.setString(5, publicId);
				st.executeUpdate();
			}
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	@Autowired
	private ClassificationScopeQuery scopeQuery;

	@Autowired
	private TransactionClassificationChange change;

	@Autowired
	private ClassificationRuleRevert revert;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private DataSource dataSource;

	private ExecutorService pool;

	@BeforeEach
	void seed() {
		Hooks.INSERT_AFTER_LOCK.set(false);
		Hooks.FAIL_AUDIT.set(false);
		Hooks.LOCKED = null;
		Hooks.PROCEED = null;
		Hooks.STEAL_DURING_REVERT.set(false);
		Hooks.STEAL_RESULT = null;
		pool = Executors.newFixedThreadPool(2);

		jdbc.sql("UPDATE financial.cash_flow_event SET owning_change_id = NULL").update();
		jdbc.sql("DELETE FROM financial.transaction_classification_change").update();
		jdbc.sql("DELETE FROM financial.cash_flow_event").update();
		jdbc.sql("DELETE FROM financial.classification_rule").update();

		insertCommitted(dataSource, "cfe_a", "MERCHANT_A");
		insertCommitted(dataSource, "cfe_b", "MERCHANT_A");
	}

	@AfterEach
	void stop() {
		pool.shutdownNow();
	}

	private String tokenFor(String publicId) {
		return scopeQuery.of(BUSINESS_ID, STORE_ID, publicId, ApplyScope.SAME_MERCHANT).scopeToken();
	}

	private String categoryOf(String publicId) {
		return jdbc.sql("SELECT category FROM financial.cash_flow_event WHERE public_id=:p")
				.param("p", publicId).query(String.class).optional().orElse(null);
	}

	private long versionOf(String publicId) {
		return jdbc.sql("SELECT classification_version FROM financial.cash_flow_event WHERE public_id=:p")
				.param("p", publicId).query(Long.class).single();
	}

	/** 두 작업을 동시에 실행하고 각각의 결과·예외를 그대로 돌려준다. */
	private List<Object> runBoth(Callable<Object> a, Callable<Object> b) throws Exception {
		Future<Object> fa = pool.submit(a);
		Future<Object> fb = pool.submit(b);
		List<Object> out = new ArrayList<>();
		for (Future<Object> f : List.of(fa, fb)) {
			try {
				out.add(f.get(30, TimeUnit.SECONDS));
			} catch (java.util.concurrent.ExecutionException e) {
				out.add(e.getCause());
			}
		}
		return out;
	}

	private Callable<Object> applyBulk(String publicId, String category, String token) {
		return () -> change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", publicId,
				ApplyScope.SAME_MERCHANT, new Decision(category, null, null, null), token);
	}

	// ─────────────────────────────────────────────────────────

	@Nested
	@DisplayName("동시 트랜잭션 경합")
	class Concurrency {

		@Test
		@DisplayName("일괄 두 건이 동시에 와도 섞이지 않는다 — 절반씩 갈리지 않는다")
		void twoBulkRequestsDoNotInterleave() throws Exception {
			// 서로 다른 기준 거래에서 서로 다른 분류를 같은 거래처에 건다.
			// 기준 거래 잠금만으로는 다른 행을 잡아 동시에 진행된다 — 거래처 단위
			// 직렬화(규칙 행 잠금)가 없으면 여기서 깨진다.
			String tokenA = tokenFor("cfe_a");
			String tokenB = tokenFor("cfe_b");

			List<Object> results = runBoth(
					applyBulk("cfe_a", "PAYROLL", tokenA),
					applyBulk("cfe_b", "MATERIAL_COST", tokenB));

			long ok = results.stream().filter(r -> r instanceof TransactionClassificationChange.Result).count();
			assertThat(ok).as("하나는 성공하고 하나는 거부된다").isEqualTo(1);

			assertThat(categoryOf("cfe_a"))
					.as("두 거래가 같은 분류여야 한다 — 절반씩 갈리면 사용자가 본 적 없는 상태다")
					.isEqualTo(categoryOf("cfe_b"));

			assertThat(jdbc.sql("SELECT count(*) FROM financial.classification_rule WHERE rule_status='ACTIVE'")
					.query(Integer.class).single())
					.as("같은 거래처에 ACTIVE 규칙은 하나다")
					.isEqualTo(1);
		}

		@Test
		@DisplayName("개별 수정 커밋 → 이전 토큰으로 일괄: 409 이고 개별 값이 살아남는다")
		void individualFirstThenStaleBulk() {
			String staleToken = tokenFor("cfe_a");

			// 개별 수정을 먼저 완전히 커밋한다.
			change.apply(BUSINESS_ID, STORE_ID, ACTOR, "ind", "cfe_b",
					ApplyScope.THIS_ONLY, new Decision("TAX_ETC", null, null, null), null);
			long versionB = versionOf("cfe_b");

			assertThatThrownBy(() -> change.apply(BUSINESS_ID, STORE_ID, ACTOR, "bulk", "cfe_a",
					ApplyScope.SAME_MERCHANT, new Decision("PAYROLL", null, null, null), staleToken))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.CLASSIFICATION_SCOPE_CHANGED));

			assertThat(categoryOf("cfe_b")).as("개별 값 유지").isEqualTo("TAX_ETC");
			assertThat(versionOf("cfe_b")).as("버전도 그대로").isEqualTo(versionB);
			assertThat(categoryOf("cfe_a")).as("일괄은 아무것도 바꾸지 못했다").isNull();
			assertThat(jdbc.sql("SELECT count(*) FROM financial.classification_rule")
					.query(Long.class).single())
					.as("실패한 일괄의 규칙이 남지 않는다")
					.isZero();
			assertThat(jdbc.sql("""
							SELECT count(*) FROM financial.transaction_classification_change
							 WHERE change_kind='RULE_APPLY'
							""").query(Long.class).single())
					.as("실패한 일괄의 이력도 남지 않는다")
					.isZero();
		}

		@Test
		@DisplayName("일괄 잠금·완료 → 대기하던 개별: 개별 값이 최종이고 소유권이 풀린다")
		void bulkFirstThenBlockedIndividual() throws Exception {
			String token = tokenFor("cfe_a");
			Hooks.LOCKED = new CountDownLatch(1);
			Hooks.PROCEED = new CountDownLatch(1);

			Future<Object> bulk = pool.submit(applyBulk("cfe_a", "PAYROLL", token));
			assertThat(Hooks.LOCKED.await(20, TimeUnit.SECONDS)).as("일괄이 대상을 잠갔다").isTrue();

			// 잠긴 행을 개별 수정하려 한다 — 일괄이 커밋할 때까지 막혀야 한다.
			Future<Object> individual = pool.submit(() ->
					change.apply(BUSINESS_ID, STORE_ID, ACTOR, "ind", "cfe_b",
							ApplyScope.THIS_ONLY, new Decision("TAX_ETC", null, null, null), null));
			Thread.sleep(500);
			assertThat(individual.isDone()).as("일괄이 쥔 잠금에서 대기한다").isFalse();

			Hooks.PROCEED.countDown();
			Object bulkResult = bulk.get(30, TimeUnit.SECONDS);
			Object individualResult = individual.get(30, TimeUnit.SECONDS);

			assertThat(bulkResult).isInstanceOf(TransactionClassificationChange.Result.class);
			assertThat(individualResult).isInstanceOf(TransactionClassificationChange.Result.class);

			assertThat(categoryOf("cfe_b")).as("나중 결정이 최종이다 (BR-004)").isEqualTo("TAX_ETC");
			assertThat(categoryOf("cfe_a")).as("다른 거래는 일괄 결과를 유지한다").isEqualTo("PAYROLL");
			assertThat(jdbc.sql("""
							SELECT owning_change_id FROM financial.cash_flow_event WHERE public_id='cfe_b'
							""").query(Long.class).optional())
					.as("개별 수정이 규칙 소유를 끊는다")
					.isEmpty();
			assertThat(jdbc.sql("""
							SELECT owning_change_id FROM financial.cash_flow_event WHERE public_id='cfe_a'
							""").query(Long.class).optional())
					.as("건드리지 않은 거래의 소유는 유지된다")
					.isPresent();

			// 감사 기록의 전후 값이 실제 변화와 맞는다.
			assertThat(jdbc.sql("""
							SELECT c.before_category || '>' || c.after_category
							  FROM financial.transaction_classification_change c
							  JOIN financial.cash_flow_event e ON e.cash_flow_event_id = c.cash_flow_event_id
							 WHERE e.public_id='cfe_b' AND c.change_kind='INDIVIDUAL_EDIT'
							""").query(String.class).single())
					.as("일괄이 만든 PAYROLL 에서 개별 수정 TAX_ETC 로 갔다")
					.isEqualTo("PAYROLL>TAX_ETC");
		}

		@Test
		@DisplayName("일괄 잠금·완료 → 대기하던 되돌리기: 되돌리기가 이기고 감사가 맞는다")
		void bulkFirstThenBlockedRevert() throws Exception {
			change.apply(BUSINESS_ID, STORE_ID, ACTOR, "seed", "cfe_a",
					ApplyScope.SAME_MERCHANT, new Decision("PAYROLL", null, null, null), tokenFor("cfe_a"));
			String ruleId = jdbc.sql("SELECT public_id FROM financial.classification_rule LIMIT 1")
					.query(String.class).single();

			String token = tokenFor("cfe_a");
			Hooks.LOCKED = new CountDownLatch(1);
			Hooks.PROCEED = new CountDownLatch(1);

			Future<Object> bulk = pool.submit(applyBulk("cfe_a", "TAX_ETC", token));
			assertThat(Hooks.LOCKED.await(20, TimeUnit.SECONDS)).isTrue();

			Future<Object> reverting = pool.submit(() ->
					revert.revert(BUSINESS_ID, STORE_ID, ACTOR, "rev", ruleId));
			Thread.sleep(500);
			assertThat(reverting.isDone()).as("되돌리기가 규칙·대상 잠금에서 대기한다").isFalse();

			Hooks.PROCEED.countDown();
			Object bulkResult = bulk.get(30, TimeUnit.SECONDS);
			Object revertResult;
			try {
				revertResult = reverting.get(30, TimeUnit.SECONDS);
			} catch (java.util.concurrent.ExecutionException e) {
				revertResult = e.getCause();
			}

			assertThat(bulkResult).as("일괄이 먼저 커밋된다").isInstanceOf(
					TransactionClassificationChange.Result.class);
			assertThat(revertResult).as("되돌리기는 그 뒤에 실행된다").isInstanceOf(
					ClassificationRuleRevert.Result.class);

			assertThat(jdbc.sql("SELECT rule_status FROM financial.classification_rule WHERE public_id=:p")
					.param("p", ruleId).query(String.class).single())
					.as("규칙은 되돌려졌다")
					.isEqualTo("REVERTED");
			assertThat(jdbc.sql("""
							SELECT count(*) FROM financial.cash_flow_event e
							  JOIN financial.transaction_classification_change c
							    ON c.transaction_classification_change_id = e.owning_change_id
							  JOIN financial.classification_rule r
							    ON r.classification_rule_id = c.classification_rule_id
							 WHERE r.rule_status = 'REVERTED'
							""").query(Long.class).single())
					.as("되돌린 규칙이 거래를 소유한 채 남지 않는다")
					.isZero();

			// REVERT 의 before 는 되돌리기 직전 값 — 일괄이 만든 TAX_ETC 다.
			assertThat(jdbc.sql("""
							SELECT DISTINCT c.before_category
							  FROM financial.transaction_classification_change c
							 WHERE c.change_kind='REVERT'
							""").query(String.class).list())
					.as("최초 적용 값이 아니라 되돌리기 직전 값이 기록된다")
					.containsExactly("TAX_ETC");
		}
	}

	@Nested
	@DisplayName("검증 직후 신규 거래 커밋")
	class InsertAfterVerification {

		@Test
		@DisplayName("잠근 뒤 들어온 거래는 갱신되지 않는다 — 조건 재조회로 대상을 넓히지 않는다")
		void newlyCommittedRowIsNotUpdated() {
			String token = tokenFor("cfe_a");

			// 잠금 직후(다이제스트 검증 전)에 새 거래를 별 연결로 커밋한다.
			Hooks.INSERT_AFTER_LOCK.set(true);
			var result = change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", "cfe_a",
					ApplyScope.SAME_MERCHANT, new Decision("PAYROLL", null, null, null), token);

			assertThat(result.affectedTransactionCount())
					.as("검증한 두 건만 바뀐다")
					.isEqualTo(2);
			assertThat(categoryOf("cfe_a")).isEqualTo("PAYROLL");
			assertThat(categoryOf("cfe_b")).isEqualTo("PAYROLL");
			assertThat(categoryOf("cfe_injected"))
					.as("사용자가 보지 못한 거래다. 조건으로 다시 조회했다면 여기가 PAYROLL 이 된다")
					.isNull();
			assertThat(versionOf("cfe_injected"))
					.as("버전도 그대로다 — 손대지 않았다")
					.isZero();
		}
	}

	@Nested
	@DisplayName("감사 기록 실패 → 전체 롤백")
	class AuditFailureRollback {

		@Test
		@DisplayName("적용 중 감사 INSERT 가 실패하면 거래·버전·소유권·규칙이 모두 원복된다")
		void applyRollsBackEverything() {
			String token = tokenFor("cfe_a");
			Hooks.FAIL_AUDIT.set(true);

			assertThatThrownBy(() -> change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", "cfe_a",
					ApplyScope.SAME_MERCHANT, new Decision("PAYROLL", null, null, null), token))
					.isInstanceOf(IllegalStateException.class);

			Hooks.FAIL_AUDIT.set(false);
			assertThat(categoryOf("cfe_a")).as("거래").isNull();
			assertThat(categoryOf("cfe_b")).isNull();
			assertThat(versionOf("cfe_a")).as("버전").isZero();
			assertThat(jdbc.sql("""
							SELECT count(*) FROM financial.cash_flow_event WHERE owning_change_id IS NOT NULL
							""").query(Long.class).single())
					.as("소유권")
					.isZero();
			assertThat(jdbc.sql("SELECT count(*) FROM financial.classification_rule")
					.query(Long.class).single())
					.as("규칙 — 같은 트랜잭션에서 만들었으므로 함께 사라져야 한다")
					.isZero();
			assertThat(jdbc.sql("SELECT count(*) FROM financial.transaction_classification_change")
					.query(Long.class).single())
					.as("이력")
					.isZero();
		}

		@Test
		@DisplayName("되돌리기 중 감사 INSERT 가 실패하면 복원도 규칙 상태도 되돌아간다")
		void revertRollsBackEverything() {
			change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", "cfe_a",
					ApplyScope.SAME_MERCHANT, new Decision("PAYROLL", null, null, null), tokenFor("cfe_a"));
			String ruleId = jdbc.sql("SELECT public_id FROM financial.classification_rule LIMIT 1")
					.query(String.class).single();
			long versionBefore = versionOf("cfe_a");

			Hooks.FAIL_AUDIT.set(true);
			assertThatThrownBy(() -> revert.revert(BUSINESS_ID, STORE_ID, ACTOR, "req", ruleId))
					.isInstanceOf(IllegalStateException.class);
			Hooks.FAIL_AUDIT.set(false);

			assertThat(categoryOf("cfe_a"))
					.as("복원이 되돌아간다 — 되돌아갔는데 기록이 없는 상태를 만들지 않는다")
					.isEqualTo("PAYROLL");
			assertThat(versionOf("cfe_a")).as("버전").isEqualTo(versionBefore);
			assertThat(jdbc.sql("SELECT rule_status FROM financial.classification_rule WHERE public_id=:p")
					.param("p", ruleId).query(String.class).single())
					.as("규칙 상태")
					.isEqualTo("ACTIVE");
			assertThat(jdbc.sql("""
							SELECT count(*) FROM financial.cash_flow_event WHERE owning_change_id IS NOT NULL
							""").query(Long.class).single())
					.as("소유권이 유지된다")
					.isEqualTo(2);
		}
	}

	@Nested
	@DisplayName("되돌리기 ↔ 개별 수정 경합")
	class RevertVersusIndividualEdit {

		@Test
		@DisplayName("복원 전 조회와 복원 사이에 소유를 뺏겨도 거짓 REVERT 를 남기지 않는다")
		void noFalseRevertAudit() {
			change.apply(BUSINESS_ID, STORE_ID, ACTOR, "seed", "cfe_a",
					ApplyScope.SAME_MERCHANT, new Decision("PAYROLL", null, null, null), tokenFor("cfe_a"));
			String ruleId = jdbc.sql("SELECT public_id FROM financial.classification_rule LIMIT 1")
					.query(String.class).single();

			Hooks.STEAL_DURING_REVERT.set(true);
			var result = revert.revert(BUSINESS_ID, STORE_ID, ACTOR, "rev", ruleId);

			assertThat(Hooks.STEAL_RESULT)
					.as("훅이 실제로 창에서 개입을 시도했다")
					.isNotNull();

			int revertRows = jdbc.sql("""
							SELECT count(*) FROM financial.transaction_classification_change
							 WHERE change_kind='REVERT'
							""").query(Integer.class).single();

			assertThat(revertRows)
					.as("REVERT 행 수 = revertedCount. 되돌리지 않은 거래에 기록을 남기지 않는다")
					.isEqualTo(result.revertedCount());

			// 감사에 남은 거래는 전부 실제로 복원된 것이어야 한다.
			int falseAudit = jdbc.sql("""
							SELECT count(*) FROM financial.transaction_classification_change c
							  JOIN financial.cash_flow_event e
							    ON e.cash_flow_event_id = c.cash_flow_event_id
							 WHERE c.change_kind='REVERT' AND e.category IS NOT NULL
							""").query(Integer.class).single();
			assertThat(falseAudit)
					.as("복원됐다면 분류가 비어 있어야 한다 — 값이 남았는데 REVERT 가 있으면 거짓이다")
					.isZero();
		}
	}

	@Nested
	@DisplayName("한글 거래처")
	class KoreanMerchant {

		@Test
		@DisplayName("한글 거래처가 저장·조회·범위 매칭에서 그대로 유지된다")
		void koreanMerchantRoundTrips() {
			String merchant = "가나상회";
			insertCommitted(dataSource, "cfe_k1", merchant);
			insertCommitted(dataSource, "cfe_k2", merchant);

			// 바이트가 깨지면 글자 수가 달라진다 — 인코딩 문제를 여기서 잡는다.
			assertThat(jdbc.sql("""
							SELECT length(counterparty_name_normalized) FROM financial.cash_flow_event
							 WHERE public_id='cfe_k1'
							""").query(Integer.class).single())
					.as("저장된 글자 수가 Java 리터럴과 같아야 한다")
					.isEqualTo(merchant.length());
			assertThat(jdbc.sql("""
							SELECT counterparty_name_normalized FROM financial.cash_flow_event
							 WHERE public_id='cfe_k1'
							""").query(String.class).single())
					.isEqualTo(merchant);

			var scope = scopeQuery.of(BUSINESS_ID, STORE_ID, "cfe_k1", ApplyScope.SAME_MERCHANT);
			assertThat(scope.affectedTransactionCount())
					.as("한글 거래처로도 범위가 매칭돼야 한다")
					.isEqualTo(2);

			var result = change.apply(BUSINESS_ID, STORE_ID, ACTOR, "req", "cfe_k1",
					ApplyScope.SAME_MERCHANT, new Decision("PAYROLL", null, null, null), scope.scopeToken());

			assertThat(result.affectedTransactionCount()).isEqualTo(2);
			assertThat(categoryOf("cfe_k2")).isEqualTo("PAYROLL");
			assertThat(jdbc.sql("""
							SELECT merchant_name_normalized FROM financial.classification_rule LIMIT 1
							""").query(String.class).single())
					.as("규칙에도 한글이 그대로 저장된다")
					.isEqualTo(merchant);
		}
	}
}

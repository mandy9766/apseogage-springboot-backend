package com.ssafy.apseogage.financial.datasource.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * 사업장 단위 상한 집계 (OI-017) — 값이 맞는가, 그리고 <b>V2 인덱스를 실제로 타는가</b>.
 *
 * <p>인덱스를 만들어 놓고 쿼리가 타지 않으면 마이그레이션을 낸 의미가 없다.
 * 이 집계는 DS-07·DS-08 의 <b>매 요청</b>마다 돌기 때문에, full scan 으로 떨어지면
 * {@code account_verification} 이 쌓일수록 모든 소유 확인이 함께 느려진다.
 *
 * <p>그래서 계획을 눈으로 보지 않고 {@code EXPLAIN} 결과를 단언한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class VerificationQuotaQueryTest {

	private static final long BUSINESS = 9001L;
	private static final long OTHER_BUSINESS = 9002L;
	private static final long USER = 77L;

	private static final Instant NOW = Instant.parse("2026-09-11T08:00:00Z");
	/** 창 = 1시간. 이 시각보다 뒤의 기록만 센다. */
	private static final Instant WINDOW_START = Instant.parse("2026-09-11T07:00:00Z");
	private static final Instant INSIDE = Instant.parse("2026-09-11T07:30:00Z");
	private static final Instant OUTSIDE = Instant.parse("2026-09-11T06:30:00Z");

	private static final String INDEX = "account_verification_quota_idx";

	@Autowired
	private AccountVerificationRepository verifications;

	@Autowired
	private JdbcTemplate jdbc;

	private DataSourceFixtures fixtures;

	@BeforeEach
	void setUp() {
		fixtures = new DataSourceFixtures(jdbc);
		fixtures.clean();
	}

	// ── 집계 값 ─────────────────────────────────────────────────

	@Test
	@DisplayName("시작 수는 상태를 가리지 않는다 — 시작 자체가 1원 입금을 만들었다")
	void startCountIgnoresStatus() {
		fixtures.insertVerificationForQuota(BUSINESS, USER, "PENDING", INSIDE, 0);
		fixtures.insertVerificationForQuota(BUSINESS, USER, "VERIFIED", INSIDE, 1);
		fixtures.insertVerificationForQuota(BUSINESS, USER, "FAILED", INSIDE, 5);
		fixtures.insertVerificationForQuota(BUSINESS, USER, "EXPIRED", INSIDE, 2);

		assertThat(verifications.countStartsSince(BUSINESS, WINDOW_START)).isEqualTo(4);
	}

	@Test
	@DisplayName("창 밖의 기록은 세지 않는다 — 잠금이 창 경과로 풀린다")
	void countsOnlyInsideTheWindow() {
		fixtures.insertVerificationForQuota(BUSINESS, USER, "FAILED", INSIDE, 3);
		fixtures.insertVerificationForQuota(BUSINESS, USER, "FAILED", OUTSIDE, 4);

		assertThat(verifications.countStartsSince(BUSINESS, WINDOW_START)).isEqualTo(1);
		assertThat(verifications.sumAttemptsSince(BUSINESS, WINDOW_START)).isEqualTo(3);
	}

	@Test
	@DisplayName("다른 사업장의 기록은 세지 않는다")
	void isolatedByBusiness() {
		fixtures.insertVerificationForQuota(BUSINESS, USER, "FAILED", INSIDE, 3);
		fixtures.insertVerificationForQuota(OTHER_BUSINESS, USER, "FAILED", INSIDE, 5);

		assertThat(verifications.countStartsSince(BUSINESS, WINDOW_START)).isEqualTo(1);
		assertThat(verifications.sumAttemptsSince(BUSINESS, WINDOW_START)).isEqualTo(3);
	}

	@Test
	@DisplayName("시도 합계는 행 수가 아니라 attempt_count 의 합이다")
	void sumsAttemptsNotRows() {
		// 계좌를 바꿔가며 한 번씩 시도한 경우와 한 계좌에 다섯 번 시도한 경우를
		// 같은 값으로 보면 안 된다. 우리가 막으려는 것은 총 시도 횟수다.
		fixtures.insertVerificationForQuota(BUSINESS, USER, "FAILED", INSIDE, 5);
		fixtures.insertVerificationForQuota(BUSINESS, USER, "FAILED", INSIDE, 5);

		assertThat(verifications.countStartsSince(BUSINESS, WINDOW_START)).isEqualTo(2);
		assertThat(verifications.sumAttemptsSince(BUSINESS, WINDOW_START)).isEqualTo(10);
	}

	@Test
	@DisplayName("기록이 없으면 0이다 — null 이 아니다")
	void emptyBusinessYieldsZero() {
		assertThat(verifications.countStartsSince(BUSINESS, WINDOW_START)).isZero();
		// coalesce 가 없으면 sum 이 null 을 돌려주고 long 언박싱에서 터진다.
		assertThat(verifications.sumAttemptsSince(BUSINESS, WINDOW_START)).isZero();
	}

	@Test
	@DisplayName("제공자 장애로 시작만 실패한 행은 시도 합계를 늘리지 않는다")
	void providerOutageDoesNotLockTheUserOut() {
		// markStartFailed 는 attempt_count 를 건드리지 않는다. 사용자가 틀린 것이 아니다.
		fixtures.insertVerificationForQuota(BUSINESS, USER, "FAILED", INSIDE, 0);

		assertThat(verifications.countStartsSince(BUSINESS, WINDOW_START)).isEqualTo(1);
		assertThat(verifications.sumAttemptsSince(BUSINESS, WINDOW_START)).isZero();
	}

	// ── 실행 계획 ───────────────────────────────────────────────

	@Test
	@DisplayName("두 집계 쿼리 모두 V2 인덱스를 탄다")
	void quotaQueriesUseTheV2Index() {
		seedForPlanner();

		String countPlan = explain("""
				SELECT count(v.account_verification_id) FROM financial.account_verification v
				 WHERE v.business_id = ? AND v.requested_at > ?
				""");
		String sumPlan = explain("""
				SELECT coalesce(sum(v.attempt_count), 0) FROM financial.account_verification v
				 WHERE v.business_id = ? AND v.requested_at > ?
				""");

		writePlanForReview(countPlan, sumPlan);

		assertThat(countPlan)
				.as("계획에 인덱스가 없다 — 이 집계가 매 DS-07/DS-08 요청마다 full scan 이 된다.\n%s", countPlan)
				.contains(INDEX);
		assertThat(sumPlan)
				.as("계획에 인덱스가 없다.\n%s", sumPlan)
				.contains(INDEX);
		assertThat(countPlan)
				.as("Seq Scan 으로 떨어졌다.\n%s", countPlan)
				.doesNotContain("Seq Scan");
	}

	/** 리뷰·보고용으로 계획 원문을 남긴다. 단언과 별개이며 실패해도 테스트를 흔들지 않는다. */
	private static void writePlanForReview(String countPlan, String sumPlan) {
		try {
			java.nio.file.Files.writeString(java.nio.file.Path.of("build", "explain-plan.txt"),
					"[count]%n%s%n%n[sum]%n%s%n".formatted(countPlan, sumPlan));
		}
		catch (Exception ignored) {
			// 계획을 파일로 남기지 못해도 단언은 그대로 돈다.
		}
	}

	/**
	 * 계획을 의미 있게 만들 만큼 행을 넣는다.
	 *
	 * <p>행이 몇 개뿐이면 PostgreSQL 은 인덱스가 있어도 Seq Scan 을 고른다 — 그게 실제로
	 * 더 빠르기 때문이다. 그 상태에서 "인덱스를 안 탄다" 고 단언하면 테스트가 거짓말을
	 * 한다. 사업장을 여러 개로 흩어 선택도를 만들고 {@code ANALYZE} 로 통계를 갱신한다.
	 */
	private void seedForPlanner() {
		Instant base = Instant.parse("2026-09-11T07:30:00Z");
		jdbc.batchUpdate("""
				INSERT INTO financial.account_verification (
				    business_id, public_id, requested_by_user_id, verification_status,
				    verification_method, provider, adapter_mode, account_number_masked,
				    account_identity_hash, attempt_count, max_attempts,
				    requested_at, expires_at, created_at, updated_at)
				VALUES (?, ?, ?, 'FAILED', 'ONE_WON', 'SSAFY_FINANCE', 'REAL', '110-***-****89',
				        ?, 1, 5, ?, ?, ?, ?)
				""", plannerRows(base));
		jdbc.execute("ANALYZE financial.account_verification");
	}

	private static List<Object[]> plannerRows(Instant base) {
		return java.util.stream.IntStream.range(0, 12_000)
				.mapToObj(i -> {
					OffsetDateTime at = base.plusSeconds(i % 600).atOffset(ZoneOffset.UTC);
					return new Object[] {
							// 사업장 60개로 흩는다. 한 사업장이 전체의 1/60 이라 인덱스가 유리해진다.
							9100L + (i % 60),
							"av_plan%07d".formatted(i),
							USER,
							"hash-%d".formatted(i),
							at, at.plusMinutes(10), at, at };
				})
				.toList();
	}

	private String explain(String sql) {
		List<String> lines = jdbc.queryForList("EXPLAIN " + sql, String.class,
				9100L, OffsetDateTime.ofInstant(WINDOW_START, ZoneOffset.UTC));
		return String.join("\n", lines);
	}
}

package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.PostgresTestSupport;
import com.ssafy.apseogage.auth.RedisTestSupport;
import com.ssafy.apseogage.auth.auth.domain.UserIdentity;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.UserIdentityRepository;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * 본인인증이 실제 PostgreSQL·Redis 에 남기는 것 (AUTH-08 · AUTH-09).
 *
 * <p>PortOne 만 가짜다. HTTP 경계는 {@code RestPortOneClientTest} 가 따로 본다.
 * 여기서 보려는 것은 <b>CI 행이 늘어나지 않는가</b>와 <b>같은 CI 의 다른 계정을 찾는가</b>다.
 *
 * <p>Redis 를 실제로 띄운다. 발급 기록은 TTL 로 만료되므로 인메모리 대체품으로는
 * "만료되면 404" 를 검증할 수 없다.
 */
@SpringBootTest(properties = "apseogage.auth.identity.ci-pepper=test-pepper-9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11")
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class,
		IdentityVerificationPersistenceTest.StubPortOne.class})
class IdentityVerificationPersistenceTest {

	private static final String REQUEST_ID = "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11";

	@Autowired
	private IdentityVerificationService identityVerificationService;
	@Autowired
	private LocalAuthService localAuthService;
	@Autowired
	private AppUserRepository userRepository;
	@Autowired
	private UserIdentityRepository userIdentityRepository;
	@Autowired
	private StubPortOneClient portOne;
	@Autowired
	private StringRedisTemplate redis;

	@BeforeEach
	void resetPortOne() {
		portOne.reset();
	}

	@Test
	@DisplayName("검증에 성공하면 CI 행이 하나 생긴다")
	void storesVerifiedCi() {
		long userId = signup();
		portOne.willVerify(unique("ci"));

		identityVerificationService.verify(userId, issue(userId), REQUEST_ID);

		assertThat(userIdentityRepository
				.findFirstByUserUserIdAndIdentityTypeOrderByIdentityIdAsc(
						userId, UserIdentity.TYPE_CI))
				.isPresent();
	}

	@Test
	@DisplayName("같은 사용자가 다시 인증해도 행이 늘지 않는다")
	void reverificationDoesNotAddRows() {
		long userId = signup();
		String ci = unique("ci");
		portOne.willVerify(ci);

		identityVerificationService.verify(userId, issue(userId), REQUEST_ID);
		long after = userIdentityRepository.count();
		identityVerificationService.verify(userId, issue(userId), REQUEST_ID);

		assertThat(userIdentityRepository.count()).isEqualTo(after);
	}

	@Test
	@DisplayName("같은 CI 를 가진 다른 계정을 후보로 알려준다 (BR-025)")
	void findsAnotherAccountWithTheSameCi() {
		String ci = unique("ci");
		long existing = signup();
		portOne.willVerify(ci);
		identityVerificationService.verify(existing, issue(existing), REQUEST_ID);

		long newcomer = signup();
		VerificationOutcome outcome =
				identityVerificationService.verify(newcomer, issue(newcomer), REQUEST_ID);

		assertThat(outcome.linkable()).isTrue();
		assertThat(outcome.linkCandidate().userId())
				.isEqualTo(userRepository.findById(existing).orElseThrow().publicId().value());
		assertThat(outcome.linkCandidate().providers()).containsExactly("LOCAL");
	}

	/**
	 * CI 는 계정 통합 키다 — {@code UNIQUE (identity_type, identity_hash)}.
	 *
	 * <p>후보를 알려주면서 행까지 만들면 같은 CI 가 두 사람에게 붙는다. 그것이 곧
	 * 동의 없는 병합이다 (BR-025).
	 */
	@Test
	@DisplayName("후보를 알려줄 뿐 두 번째 사용자의 CI 행을 만들지 않는다")
	void doesNotClaimCiAlreadyOwnedByAnotherUser() {
		String ci = unique("ci");
		long existing = signup();
		portOne.willVerify(ci);
		identityVerificationService.verify(existing, issue(existing), REQUEST_ID);
		long rowsAfterFirst = userIdentityRepository.count();

		long newcomer = signup();
		identityVerificationService.verify(newcomer, issue(newcomer), REQUEST_ID);

		assertThat(userIdentityRepository.count()).isEqualTo(rowsAfterFirst);
		assertThat(userIdentityRepository
				.findFirstByUserUserIdAndIdentityTypeOrderByIdentityIdAsc(
						newcomer, UserIdentity.TYPE_CI))
				.isEmpty();
	}

	@Test
	@DisplayName("후보의 이메일은 마스킹해서 준다 — 원문을 주면 수집 수단이 된다")
	void masksCandidateEmail() {
		String ci = unique("ci");
		long existing = signup();
		portOne.willVerify(ci);
		identityVerificationService.verify(existing, issue(existing), REQUEST_ID);

		long newcomer = signup();
		VerificationOutcome outcome =
				identityVerificationService.verify(newcomer, issue(newcomer), REQUEST_ID);

		String candidateEmail = userRepository.findById(existing).orElseThrow().email();
		assertThat(outcome.linkCandidate().maskedEmail())
				.isNotEqualTo(candidateEmail)
				.contains("***")
				.endsWith("@example.com");
	}

	@Test
	@DisplayName("CI 가 다르면 후보가 없다 — 이메일·이름이 닮아도 병합하지 않는다 (BR-026)")
	void differentCiHasNoCandidate() {
		long existing = signup();
		portOne.willVerify(unique("ci"));
		identityVerificationService.verify(existing, issue(existing), REQUEST_ID);

		long newcomer = signup();
		portOne.willVerify(unique("ci"));
		VerificationOutcome outcome =
				identityVerificationService.verify(newcomer, issue(newcomer), REQUEST_ID);

		assertThat(outcome.linkable()).isFalse();
		assertThat(outcome.linkCandidate()).isNull();
	}

	@Test
	@DisplayName("자기 CI 는 자기 후보가 되지 않는다")
	void neverSuggestsSelf() {
		long userId = signup();
		portOne.willVerify(unique("ci"));

		VerificationOutcome outcome =
				identityVerificationService.verify(userId, issue(userId), REQUEST_ID);

		assertThat(outcome.linkable()).isFalse();
	}

	@Test
	@DisplayName("발급하지 않은 식별자로는 검증할 수 없다")
	void rejectsUnknownIdentifier() {
		long userId = signup();

		assertThatThrownBy(() -> identityVerificationService.verify(
				userId, "iv_01JT3K9M7XKPZ9WY2RTBCDEF", REQUEST_ID))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VERIFICATION_NOT_FOUND);
	}

	@Test
	@DisplayName("남이 발급한 식별자로는 검증할 수 없다 — 404 다")
	void rejectsAnotherUsersIdentifier() {
		long owner = signup();
		long intruder = signup();
		String identityVerificationId = issue(owner);

		assertThatThrownBy(() -> identityVerificationService.verify(
				intruder, identityVerificationId, REQUEST_ID))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VERIFICATION_NOT_FOUND);
	}

	@Test
	@DisplayName("같은 Idempotency-Key 는 같은 식별자를 돌려준다")
	void sameIdempotencyKeyReusesIdentifier() {
		long userId = signup();
		String key = UUID.randomUUID().toString();

		VerificationStart first = identityVerificationService.start(userId, key, "ACCOUNT_LINK");
		VerificationStart second = identityVerificationService.start(userId, key, "ACCOUNT_LINK");

		assertThat(first.created()).isTrue();
		assertThat(second.created()).isFalse();
		assertThat(second.identityVerificationId())
				.isEqualTo(first.identityVerificationId());
	}

	@Test
	@DisplayName("다른 사용자가 같은 키를 써도 서로의 식별자를 받지 않는다")
	void idempotencyKeyIsScopedToUser() {
		String key = UUID.randomUUID().toString();

		VerificationStart mine =
				identityVerificationService.start(signup(), key, "ACCOUNT_LINK");
		VerificationStart theirs =
				identityVerificationService.start(signup(), key, "ACCOUNT_LINK");

		assertThat(theirs.created()).isTrue();
		assertThat(theirs.identityVerificationId())
				.isNotEqualTo(mine.identityVerificationId());
	}

	@Test
	@DisplayName("같은 Idempotency-Key 에 다른 purpose 는 409 다 (공통규약 §9)")
	void sameKeyWithDifferentPurposeIsRejected() {
		long userId = signup();
		String key = UUID.randomUUID().toString();
		identityVerificationService.start(userId, key, "ACCOUNT_LINK");

		assertThatThrownBy(() -> identityVerificationService.start(userId, key, "IDENTITY_CONFIRM"))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
	}

	// ── Redis TTL ───────────────────────────────────────────────

	/** redis-cache §2 — 모든 키에 TTL. 인메모리 대체품으로는 이걸 볼 수 없어 실제 Redis 다. */
	@Test
	@DisplayName("발급 기록과 멱등성 키 모두 10분 TTL 이 걸린다")
	void everyKeyHasTenMinuteTtl() {
		long userId = signup();
		String key = UUID.randomUUID().toString();

		String id = identityVerificationService.start(userId, key, "ACCOUNT_LINK")
				.identityVerificationId();

		assertThat(redis.getExpire("auth:iv:" + id, TimeUnit.SECONDS)).isBetween(590L, 600L);
		assertThat(redis.getExpire("auth:iv:idem:" + userId + ":" + key, TimeUnit.SECONDS))
				.isBetween(590L, 600L);
	}

	@Test
	@DisplayName("검증에 성공하면 기록이 VERIFIED 로 바뀌고 TTL 이 새로 걸린다")
	void verifiedRecordGetsFreshTtl() throws InterruptedException {
		long userId = signup();
		portOne.willVerify(unique("ci"));
		String id = issue(userId);
		// 발급 TTL 이 조금 줄어든 뒤 검증해야 "새로 걸렸다"가 보인다.
		Thread.sleep(1_500);

		identityVerificationService.verify(userId, id, REQUEST_ID);

		// 발급 후 1.5초 지났으니 재설정이 없었다면 598 이하다. 느린 CI 에서 set→getExpire 사이 지연을 감안해 하한을 넓힌다.
		assertThat(redis.getExpire("auth:iv:" + id, TimeUnit.SECONDS)).isBetween(595L, 600L);
		assertThat(redis.opsForValue().get("auth:iv:" + id))
				.contains("\"status\":\"VERIFIED\"")
				// 파생값은 JSON 에 나가지 않는다 (@JsonIgnore).
				.doesNotContain("\"verified\"");
	}

	@Test
	@DisplayName("이미 VERIFIED 인 식별자를 다시 검증하면 PortOne 을 부르지 않는다")
	void replayDoesNotCallPortOne() {
		long userId = signup();
		portOne.willVerify(unique("ci"));
		String id = issue(userId);
		VerificationOutcome first = identityVerificationService.verify(userId, id, REQUEST_ID);
		portOne.reset();   // 이제 PortOne 을 부르면 failed() → 422 가 난다

		VerificationOutcome second = identityVerificationService.verify(userId, id, REQUEST_ID);

		assertThat(second.status()).isEqualTo("VERIFIED");
		assertThat(second.verifiedAt()).isEqualTo(first.verifiedAt());
		assertThat(second.linkExpiresAt()).isEqualTo(first.linkExpiresAt());
	}

	// ── 같은 사용자, 다른 CI ────────────────────────────────────

	/** 옛 값을 남겨두면 그 값으로 엉뚱한 사람과 묶인다. */
	@Test
	@DisplayName("같은 사용자가 다른 CI 로 인증하면 행을 늘리지 않고 갱신한다")
	void reverificationWithDifferentCiUpdatesInPlace() {
		long userId = signup();
		portOne.willVerify(unique("ci"));
		identityVerificationService.verify(userId, issue(userId), REQUEST_ID);
		long rowsAfterFirst = userIdentityRepository.count();

		String secondCi = unique("ci");
		portOne.willVerify(secondCi);
		identityVerificationService.verify(userId, issue(userId), REQUEST_ID);

		assertThat(userIdentityRepository.count()).isEqualTo(rowsAfterFirst);
		// 두 번째 CI 로 새로 들어온 다른 사용자는 이 사용자를 후보로 본다 → 갱신됐다는 증거.
		long newcomer = signup();
		VerificationOutcome outcome =
				identityVerificationService.verify(newcomer, issue(newcomer), REQUEST_ID);
		assertThat(outcome.linkCandidate().userId())
				.isEqualTo(userRepository.findById(userId).orElseThrow().publicId().value());
	}

	// ── 동시성 ───────────────────────────────────────────────────

	/**
	 * 같은 CI 로 두 사용자가 동시에 검증한다. UNIQUE 가 한쪽을 거절하고, 거절된 쪽은
	 * 500 이 아니라 다시 읽어 상대를 후보로 받는다. 행은 하나만 생긴다.
	 */
	@Test
	@DisplayName("같은 CI 동시 검증 — 행은 하나, 한쪽은 상대를 후보로 받는다")
	void concurrentSameCiNeverCreatesTwoRowsAndNeverFails() throws Exception {
		String ci = unique("ci");
		portOne.willVerify(ci);
		long a = signup();
		long b = signup();
		String ivA = issue(a);
		String ivB = issue(b);
		long rowsBefore = userIdentityRepository.count();

		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch go = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Callable<VerificationOutcome> taskA = () -> raceVerify(ready, go, a, ivA);
			Callable<VerificationOutcome> taskB = () -> raceVerify(ready, go, b, ivB);
			Future<VerificationOutcome> fa = pool.submit(taskA);
			Future<VerificationOutcome> fb = pool.submit(taskB);
			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			go.countDown();

			VerificationOutcome ra = fa.get(30, TimeUnit.SECONDS);
			VerificationOutcome rb = fb.get(30, TimeUnit.SECONDS);

			assertThat(userIdentityRepository.count()).isEqualTo(rowsBefore + 1);
			// 정확히 한쪽만 후보를 받는다 — 먼저 쓴 쪽은 처음 보는 CI, 늦은 쪽은 상대가 주인.
			assertThat(List.of(ra.linkable(), rb.linkable())).containsExactlyInAnyOrder(true, false);
		} finally {
			pool.shutdownNow();
		}
	}

	private VerificationOutcome raceVerify(
			CountDownLatch ready, CountDownLatch go, long userId, String id) throws Exception {
		ready.countDown();
		assertThat(go.await(10, TimeUnit.SECONDS)).isTrue();
		return identityVerificationService.verify(userId, id, REQUEST_ID);
	}

	private long signup() {
		AuthenticatedSession session = localAuthService.signup(
				unique("owner") + "@example.com", "Example!2026", "김사장", true);
		return userRepository.findByPublicId(session.userId().value()).orElseThrow().internalId();
	}

	/** 발급까지 마친 식별자를 준다. 검증 테스트의 준비 단계다. */
	private String issue(long userId) {
		return identityVerificationService
				.start(userId, UUID.randomUUID().toString(), "ACCOUNT_LINK")
				.identityVerificationId();
	}

	private static String unique(String prefix) {
		return prefix + "-" + UUID.randomUUID().toString().replace("-", "");
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class StubPortOne {

		@Bean
		@Primary
		StubPortOneClient stubPortOneClient() {
			return new StubPortOneClient();
		}
	}

	/** 상점 설정은 항상 있다고 본다 — 미설정 분기는 단위 테스트가 본다. */
	static class StubPortOneClient implements PortOneClient {

		private String ci;

		void reset() {
			ci = null;
		}

		void willVerify(String ci) {
			this.ci = ci;
		}

		@Override
		public Verification fetch(String identityVerificationId) {
			return ci == null
					? Verification.failed()
					: Verification.verified(ci, Instant.parse("2026-09-11T03:14:00Z"));
		}

		@Override
		public StoreChannel storeChannel() {
			return new StoreChannel("store-test", "channel-key-test");
		}
	}
}

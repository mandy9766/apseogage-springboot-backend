package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.ssafy.apseogage.auth.PostgresTestSupport;
import com.ssafy.apseogage.auth.auth.domain.SecretToken;
import com.ssafy.apseogage.auth.auth.infrastructure.PasswordResetTokenRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** 실제 PostgreSQL 트랜잭션에서 인증 자격증명의 동시 변경을 검증한다. */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class AuthConcurrencyRegressionTest {

	private static final String OLD_PASSWORD = "Example!2026";
	private static final String NEW_PASSWORD = "Renewed!2026";

	@Autowired
	private LocalAuthService localAuthService;
	@Autowired
	private SessionService sessionService;
	@Autowired
	private PasswordResetService passwordResetService;
	@Autowired
	private PasswordResetTokenRepository passwordResetTokenRepository;
	@Autowired
	private AppUserRepository appUserRepository;
	@Autowired
	private JdbcTemplate jdbcTemplate;
	@Autowired
	private DataSource dataSource;

	@Test
	@DisplayName("같은 Idempotency-Key의 동시 회원가입은 사용자 하나만 만든다")
	void concurrentSignupWithSameKeyCreatesOneUser() throws Exception {
		String email = uniqueEmail("signup-race");
		UUID key = UUID.randomUUID();
		long usersBefore = appUserRepository.count();

		List<Outcome> outcomes = runTogether(
				() -> localAuthService.signupIdempotent(key, email, OLD_PASSWORD, "김사장", true, null),
				() -> localAuthService.signupIdempotent(key, email, OLD_PASSWORD, "김사장", true, null));

		assertThat(outcomes).allMatch(Outcome::succeeded);
		assertThat(appUserRepository.count()).isEqualTo(usersBefore + 1);
		assertThat(outcomes.stream()
				.map(outcome -> (SignupResult) outcome.value())
				.filter(SignupResult::replayed)).hasSize(1);
	}

	@ParameterizedTest(name = "가입 재시도가 잠금을 기다리는 동안 계정 상태가 {0}(으)로 바뀌면 세션을 발급하지 않는다")
	@ValueSource(strings = {"SUSPENDED", "WITHDRAWN"})
	void signupReplayReloadsUserStatusAfterWaitingForLock(String status) throws Exception {
		String email = uniqueEmail("signup-status-race");
		UUID key = UUID.randomUUID();
		SignupResult created = localAuthService.signupIdempotent(
				key, email, OLD_PASSWORD, "김사장", true, null);

		try (var blocker = dataSource.getConnection()) {
			blocker.setAutoCommit(false);
			try (var update = blocker.prepareStatement(
					"update core.app_user set status = ? where public_id = ?")) {
				update.setString(1, status);
				update.setString(2, created.session().userId().value());
				assertThat(update.executeUpdate()).isEqualTo(1);
			}

			try (var executor = Executors.newSingleThreadExecutor()) {
				var replay = executor.submit(() -> capture(() -> localAuthService.signupIdempotent(
						key, email, OLD_PASSWORD, "김사장", true, null)));
				try {
					await().atMost(10, TimeUnit.SECONDS)
							.until(this::hasAuthRequestWaitingForDatabaseLock);
				} finally {
					// 대기 중인 서비스 트랜잭션이 잠금을 얻고 반드시 변경된 상태를 다시 읽게 한다.
					blocker.commit();
				}

				Outcome outcome = replay.get(10, TimeUnit.SECONDS);
				assertThat(outcome.succeeded()).isFalse();
				assertThat(outcome.error())
						.isInstanceOf(BusinessException.class)
						.extracting(error -> ((BusinessException) error).errorCode())
						.isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
			}
		}
	}

	@Test
	@DisplayName("같은 Refresh Token의 동시 Rotation은 한 번만 성공한다")
	void refreshCanBeConsumedOnlyOnceAcrossConcurrentTransactions() throws Exception {
		String email = uniqueEmail("refresh-race");
		AuthenticatedSession opened = localAuthService.signup(email, OLD_PASSWORD, "김사장", true);

		List<Outcome> outcomes = runTogether(
				() -> sessionService.rotate(opened.refreshToken()),
				() -> sessionService.rotate(opened.refreshToken()));

		assertOneSuccessAndOneError(outcomes, ErrorCode.REFRESH_TOKEN_INVALID);
	}

	@Test
	@DisplayName("같은 비밀번호 재설정 Token의 동시 확정은 한 번만 성공한다")
	void passwordResetCanBeConfirmedOnlyOnceAcrossConcurrentTransactions() throws Exception {
		String email = uniqueEmail("confirm-race");
		localAuthService.signup(email, OLD_PASSWORD, "김사장", true);
		PasswordResetIssued issued = passwordResetService.requestReset(email).orElseThrow();

		List<Outcome> outcomes = runTogether(
				() -> passwordResetService.confirmReset(issued.rawToken(), "First!2026"),
				() -> passwordResetService.confirmReset(issued.rawToken(), "Second!2026"));

		assertOneSuccessAndOneError(outcomes, ErrorCode.RESET_TOKEN_ALREADY_USED);
	}

	@Test
	@DisplayName("동시 재설정 요청 뒤에는 사용할 수 있는 링크가 하나만 남는다")
	void concurrentResetRequestsLeaveOnlyOneUsableLink() throws Exception {
		String email = uniqueEmail("request-race");
		localAuthService.signup(email, OLD_PASSWORD, "김사장", true);

		List<Outcome> outcomes = runTogether(
				() -> passwordResetService.requestReset(email).orElseThrow(),
				() -> passwordResetService.requestReset(email).orElseThrow());

		assertThat(outcomes).allMatch(Outcome::succeeded);
		List<String> rawTokens = outcomes.stream()
				.map(outcome -> ((PasswordResetIssued) outcome.value()).rawToken())
				.toList();
		long liveRows = rawTokens.stream()
				.map(SecretToken::hashOf)
				.map(passwordResetTokenRepository::findByTokenHash)
				.map(java.util.Optional::orElseThrow)
				.filter(token -> !token.isConsumed())
				.count();
		assertThat(liveRows).isEqualTo(1);
	}

	@Test
	@DisplayName("재설정 확정과 재발급이 겹쳐도 후속 링크 하나만 유효하다")
	void confirmAndReissueAreSerializedForTheSameUser() throws Exception {
		String email = uniqueEmail("confirm-reissue-race");
		localAuthService.signup(email, OLD_PASSWORD, "김사장", true);
		PasswordResetIssued first = passwordResetService.requestReset(email).orElseThrow();

		List<Outcome> outcomes = runTogether(
				() -> passwordResetService.requestReset(email).orElseThrow(),
				() -> passwordResetService.confirmReset(first.rawToken(), NEW_PASSWORD));

		assertThat(outcomes.get(0).succeeded()).isTrue();
		PasswordResetIssued reissued = (PasswordResetIssued) outcomes.get(0).value();
		assertThat(passwordResetTokenRepository
				.findByTokenHash(SecretToken.hashOf(reissued.rawToken())).orElseThrow()
				.isConsumed()).isFalse();
		if (!outcomes.get(1).succeeded()) {
			assertThat(outcomes.get(1).error())
					.isInstanceOf(BusinessException.class)
					.extracting(error -> ((BusinessException) error).errorCode())
					.isEqualTo(ErrorCode.RESET_TOKEN_ALREADY_USED);
		}
	}

	@Test
	@DisplayName("이전 비밀번호 로그인과 재설정이 겹쳐도 새 비밀번호와 세션 폐기가 유지된다")
	void concurrentOldPasswordLoginMustNotUndoCommittedPasswordReset() throws Exception {
		String email = uniqueEmail("login-reset-race");
		localAuthService.signup(email, OLD_PASSWORD, "김사장", true);
		PasswordResetIssued issued = passwordResetService.requestReset(email).orElseThrow();

		List<Outcome> outcomes = runTogether(
				() -> localAuthService.login(email, OLD_PASSWORD),
				() -> passwordResetService.confirmReset(issued.rawToken(), NEW_PASSWORD));

		assertThat(localAuthService.login(email, NEW_PASSWORD).accessToken()).isNotBlank();
		assertThatThrownBy(() -> localAuthService.login(email, OLD_PASSWORD))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.INVALID_CREDENTIALS);

		Outcome login = outcomes.get(0);
		if (login.succeeded()) {
			AuthenticatedSession oldPasswordSession = (AuthenticatedSession) login.value();
			assertThatThrownBy(() -> sessionService.rotate(oldPasswordSession.refreshToken()))
					.isInstanceOf(BusinessException.class)
					.extracting(error -> ((BusinessException) error).errorCode())
					.isEqualTo(ErrorCode.REFRESH_TOKEN_INVALID);
		}
	}

	@ParameterizedTest(name = "상태가 {0}이면 Refresh Token 재발급을 거절한다")
	@ValueSource(strings = {"SUSPENDED", "WITHDRAWN"})
	void inactiveUserCannotRotateExistingRefreshToken(String status) {
		String email = uniqueEmail("inactive");
		AuthenticatedSession session = localAuthService.signup(email, OLD_PASSWORD, "김사장", true);
		jdbcTemplate.update("update core.app_user set status = ? where public_id = ?",
				status, session.userId().value());

		assertThatThrownBy(() -> sessionService.rotate(session.refreshToken()))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.REFRESH_TOKEN_INVALID);
	}

	private static List<Outcome> runTogether(Callable<?> first, Callable<?> second) throws Exception {
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		try (var executor = Executors.newFixedThreadPool(2)) {
			var firstFuture = executor.submit(() -> runWhenReleased(first, ready, start));
			var secondFuture = executor.submit(() -> runWhenReleased(second, ready, start));
			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			start.countDown();
			return List.of(firstFuture.get(20, TimeUnit.SECONDS),
					secondFuture.get(20, TimeUnit.SECONDS));
		}
	}

	private static Outcome runWhenReleased(
			Callable<?> action, CountDownLatch ready, CountDownLatch start) {
		ready.countDown();
		try {
			if (!start.await(10, TimeUnit.SECONDS)) {
				return new Outcome(null, new IllegalStateException("동시 실행 시작 대기 시간 초과"));
			}
			return new Outcome(action.call(), null);
		} catch (Throwable error) {
			return new Outcome(null, error);
		}
	}

	private static Outcome capture(Callable<?> action) {
		try {
			return new Outcome(action.call(), null);
		} catch (Throwable error) {
			return new Outcome(null, error);
		}
	}

	private boolean hasAuthRequestWaitingForDatabaseLock() {
		Boolean waiting = jdbcTemplate.queryForObject("""
				select exists (
					select 1
					from pg_stat_activity
					where datname = current_database()
					  and wait_event_type = 'Lock'
					  and query ilike '%app_user%'
					  and query not ilike '%pg_stat_activity%'
				)
				""", Boolean.class);
		return Boolean.TRUE.equals(waiting);
	}

	private static void assertOneSuccessAndOneError(
			List<Outcome> outcomes, ErrorCode expectedError) {
		assertThat(outcomes.stream().filter(Outcome::succeeded)).hasSize(1);
		assertThat(outcomes.stream().filter(outcome -> !outcome.succeeded()))
				.singleElement()
				.satisfies(outcome -> assertThat(outcome.error())
						.isInstanceOf(BusinessException.class)
						.extracting(error -> ((BusinessException) error).errorCode())
						.isEqualTo(expectedError));
	}

	private static String uniqueEmail(String prefix) {
		return prefix + "-" + UUID.randomUUID() + "@example.com";
	}

	private record Outcome(Object value, Throwable error) {
		boolean succeeded() {
			return error == null;
		}
	}
}

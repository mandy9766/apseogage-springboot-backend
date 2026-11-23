package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationRepository;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * <b>바깥 트랜잭션이 되돌아가도 시도 카운터는 남는다</b> — OI-017 이 "조용히 새기 쉽다" 고
 * 지목한 바로 그 지점.
 *
 * <h2>왜 이 테스트가 이 티켓에서 가장 중요한가</h2>
 * 인증 실패는 {@code 422} 예외로 나간다. 그 예외가 시도 증가까지 되돌리면
 * <b>제한이 있는 것처럼 보이지만 실제로는 없다.</b> 4자리 숫자 10,000개를 다 돌리는 데
 * 필요한 것은 반복 호출뿐이고, 시도마다 피해자 계좌에 1원이 쌓인다.
 *
 * <p>더 나쁜 것은 이 결함이 <b>아무 증상도 내지 않는다</b>는 점이다. 응답은 정상이고
 * 로그도 깨끗하다. 카운터가 늘지 않는다는 사실은 누가 세어 보기 전까지 드러나지 않는다.
 * 그래서 규율이 아니라 테스트로 고정한다.
 *
 * <h2>mock 으로 확인하지 않는다</h2>
 * {@code verify(recorder).recordAttempt(...)} 로는 "불렀다" 만 확인된다. 우리가 알아야
 * 하는 것은 <b>불린 결과가 롤백을 견디는가</b>이고, 그것은 실제 트랜잭션 경계와
 * Spring 프록시가 함께 만드는 성질이다. 그래서 진짜 DB 에 진짜 예외를 던진다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class VerificationAttemptRollbackTest {

	private static final long BUSINESS = 7007L;
	private static final long USER = 77L;
	private static final Instant REQUESTED = Instant.parse("2026-09-11T07:10:00Z");
	private static final Instant NOW = Instant.parse("2026-09-11T07:15:00Z");
	private static final Instant DEADLINE = Instant.parse("2026-09-11T07:20:00Z");

	/** 실패 주입용. 업무 예외가 아니라 이 테스트가 만든 것임을 이름으로 드러낸다. */
	private static final class InjectedFailure extends RuntimeException {
		InjectedFailure() {
			super("실패 주입 — 바깥 트랜잭션을 되돌린다");
		}
	}

	@Autowired
	private VerificationAttemptRecorder recorder;

	@Autowired
	private AccountVerificationRepository verifications;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	void setUp() {
		jdbc.execute("TRUNCATE financial.account_verification RESTART IDENTITY CASCADE");
	}

	// ── 핵심 ────────────────────────────────────────────────────

	@Test
	@DisplayName("REQUIRES_NEW 로 기록한 시도는 바깥 롤백에서 살아남는다")
	void recordedAttemptSurvivesOuterRollback() {
		String id = pending("av_survives");

		assertThatThrownBy(() -> transactionTemplate.execute(status -> {
			recorder.recordAttempt(BUSINESS, USER, id, NOW);
			// 인증값 불일치 → 422 를 던지는 실제 경로와 같은 모양이다.
			throw new InjectedFailure();
		})).isInstanceOf(InjectedFailure.class);

		assertThat(attemptCountOf(id))
				.as("바깥 롤백이 시도 증가를 지웠다 — 틀린 코드를 무한히 넣을 수 있다는 뜻이다")
				.isEqualTo(1);
	}

	@Test
	@DisplayName("비교군 — 같은 트랜잭션에서 직접 쓰면 롤백과 함께 사라진다")
	void writingInTheSameTransactionIsLostOnRollback() {
		String id = pending("av_lost");

		assertThatThrownBy(() -> transactionTemplate.execute(status -> {
			// Recorder 를 거치지 않고 Repository 를 직접 부른다 = 바깥 트랜잭션에 참여한다.
			verifications.recordAttempt(BUSINESS, USER, id, NOW);
			throw new InjectedFailure();
		})).isInstanceOf(InjectedFailure.class);

		// 이 단언이 실패하면 위 테스트가 아무것도 증명하지 못한다는 뜻이다 —
		// 두 경로가 구분되지 않으면 REQUIRES_NEW 가 있으나 마나이기 때문이다.
		assertThat(attemptCountOf(id))
				.as("비교군이 살아남았다면 롤백 자체가 동작하지 않는 것이다")
				.isZero();
	}

	@Test
	@DisplayName("여러 번 실패해도 그만큼 쌓인다 — 상한에 실제로 도달한다")
	void repeatedFailuresAccumulate() {
		String id = pending("av_accumulates");

		for (int i = 0; i < 5; i++) {
			try {
				transactionTemplate.execute(status -> {
					recorder.recordAttempt(BUSINESS, USER, id, NOW);
					throw new InjectedFailure();
				});
			}
			catch (InjectedFailure ignored) {
				// 매번 되돌아간다. 그래도 카운터는 남아야 한다.
			}
		}

		assertThat(attemptCountOf(id)).isEqualTo(5);
		// 상한에 닿았으므로 다음 시도는 0행이다 — 여기서 429 가 나간다.
		assertThat(recorder.recordAttempt(BUSINESS, USER, id, NOW)).isZero();
	}

	// ── 다른 전이도 같은 성질을 갖는다 ──────────────────────────

	@Test
	@DisplayName("성공 전이도 바깥 롤백에서 살아남는다 — 확인을 다시 하게 만들지 않는다")
	void verificationSurvivesOuterRollback() {
		String id = pending("av_verified");
		Instant usableUntil = Instant.parse("2026-09-11T07:25:00Z");

		assertThatThrownBy(() -> transactionTemplate.execute(status -> {
			recorder.markVerified(BUSINESS, USER, id, NOW, usableUntil);
			// 응답을 만들다 실패하는 상황. 사용자는 이미 1원 인증을 통과했다.
			throw new InjectedFailure();
		})).isInstanceOf(InjectedFailure.class);

		assertThat(statusOf(id)).isEqualTo("VERIFIED");
	}

	// ── 도우미 ──────────────────────────────────────────────────

	private String pending(String publicId) {
		jdbc.update("""
				INSERT INTO financial.account_verification (
				    business_id, public_id, requested_by_user_id, verification_status,
				    verification_method, provider, adapter_mode, account_number_masked,
				    account_identity_hash, attempt_count, max_attempts,
				    requested_at, expires_at, created_at, updated_at)
				VALUES (?, ?, ?, 'PENDING', 'ONE_WON', 'SSAFY_FINANCE', 'REAL', '110-***-****89',
				        'hash-account-A', 0, 5, ?, ?, ?, ?)
				""", BUSINESS, publicId, USER,
				ts(REQUESTED), ts(DEADLINE), ts(REQUESTED), ts(REQUESTED));
		return publicId;
	}

	private int attemptCountOf(String publicId) {
		return jdbc.queryForObject(
				"SELECT attempt_count FROM financial.account_verification WHERE public_id = ?",
				Integer.class, publicId);
	}

	private String statusOf(String publicId) {
		return jdbc.queryForObject(
				"SELECT verification_status FROM financial.account_verification WHERE public_id = ?",
				String.class, publicId);
	}

	private static OffsetDateTime ts(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}
}

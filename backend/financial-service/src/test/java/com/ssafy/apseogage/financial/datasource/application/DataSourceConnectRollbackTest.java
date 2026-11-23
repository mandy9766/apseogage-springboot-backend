package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.application.DataSourceConnectService.ConnectCommand;
import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationRepository;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceRepository;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * DS-02 — <b>검증 소비와 소스 생성이 한 트랜잭션인지</b> 롤백으로 확인한다.
 *
 * <h2>③에서 확인한 것과 다르다</h2>
 * ③의 {@code AccountVerificationConsumeTest} 는 <b>조건부 UPDATE 자체</b>가 동시 요청에서
 * 하나만 통과시키는지 봤다. 여기서 보는 것은 <b>트랜잭션 경계</b>다 — 소비는 성공했는데
 * 소스 저장이 실패하면 {@code used_at} 이 되돌아와야 한다. 되돌아오지 않으면
 * 사용자는 계좌를 연결하지 못했는데 <b>검증만 소진</b>돼 처음부터 1원 인증을 다시 해야 한다.
 *
 * <h2>실패를 어떻게 만드는가</h2>
 * {@code DataSourceRepository#save} 를 감싸 마지막에 예외를 던지는 스텁을 {@code @Primary}
 * 로 끼운다. 저장은 <b>실제로 일어난 뒤</b> 예외가 나므로, 롤백이 소스 행까지 되돌리는지도
 * 함께 확인된다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class,
		DataSourceConnectRollbackTest.FailingSaveConfig.class})
class DataSourceConnectRollbackTest {

	private static final long BUSINESS = 7001L;
	private static final long USER = 42L;
	private static final String HASH = "hash-account-A";
	private static final String VERIFICATION_ID = "av_rollback";

	@Autowired
	private DataSourceConnectService service;

	@Autowired
	private AccountVerificationRepository verifications;

	@Autowired
	private FailingSave failingSave;

	@Autowired
	private JdbcTemplate jdbc;

	private ApplicationFixtures fixtures;

	@BeforeEach
	void setUp() {
		fixtures = new ApplicationFixtures(jdbc);
		fixtures.clean();
		jdbc.update("INSERT INTO financial.provider_business_identity(business_id,business_public_id,created_at) VALUES (?, ?, '2000-01-01T00:00:00Z') ON CONFLICT (business_id) DO UPDATE SET created_at = EXCLUDED.created_at", BUSINESS, "biz_00000000000000000000007001");
		failingSave.disarm();
		fixtures.verification(BUSINESS, USER, VERIFICATION_ID, "SSAFY_FINANCE", HASH,
				Instant.parse("2026-12-31T00:00:00Z"));
	}

	@Test
	@DisplayName("소스 생성이 실패하면 used_at 이 되돌아온다")
	void usedAtIsRolledBackWhenSaveFails() {
		failingSave.arm();

		assertThatThrownBy(() -> service.connect(command(UUID.randomUUID().toString())))
				.isInstanceOf(IllegalStateException.class);

		// 검증은 다시 쓸 수 있는 상태여야 한다.
		assertThat(fixtures.usedAtOf(VERIFICATION_ID))
				.as("소비가 되돌아오지 않으면 사용자가 1원 인증을 처음부터 다시 해야 한다")
				.isNull();
		assertThat(fixtures.countDataSources(BUSINESS))
				.as("소스 행도 함께 되돌아와야 한다")
				.isZero();
	}

	@Test
	@DisplayName("롤백 후 같은 검증으로 다시 연결할 수 있다")
	void verificationIsReusableAfterRollback() {
		failingSave.arm();
		assertThatThrownBy(() -> service.connect(command(UUID.randomUUID().toString())))
				.isInstanceOf(IllegalStateException.class);

		failingSave.disarm();
		DataSourceConnectService.ConnectResult result =
				service.connect(command(UUID.randomUUID().toString()));

		assertThat(result.dataSourceId()).startsWith("ds_");
		assertThat(fixtures.usedAtOf(VERIFICATION_ID)).isNotNull();
		assertThat(fixtures.countDataSources(BUSINESS)).isEqualTo(1);
	}

	@Test
	@DisplayName("성공하면 소비와 생성이 함께 남는다")
	void bothPersistOnSuccess() {
		DataSourceConnectService.ConnectResult result =
				service.connect(command(UUID.randomUUID().toString()));

		assertThat(fixtures.countDataSources(BUSINESS)).isEqualTo(1);
		assertThat(fixtures.usedAtOf(VERIFICATION_ID)).isNotNull();
		assertThat(result.accountNumberMasked()).isEqualTo("110-***-****89");
		// 계좌번호 원문이 응답에 없다.
		assertThat(result.toString()).doesNotContain("110123456789");
	}

	@Test
	@DisplayName("같은 계좌를 다시 연결하면 409 다 — DISCONNECTED 소스도 막는다 (D-9)")
	void duplicateAccountIsRejected() {
		service.connect(command(UUID.randomUUID().toString()));

		fixtures.verification(BUSINESS, USER, "av_second", "SSAFY_FINANCE", HASH,
				Instant.parse("2026-12-31T00:00:00Z"));

		assertThatThrownBy(() -> service.connect(
				new ConnectCommand(BUSINESS, USER, null, SourceKind.BANK_ACCOUNT,
						AdapterExposure.REAL, ProviderCode.SSAFY_FINANCE, "av_second",
						false, null, UUID.randomUUID().toString())))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.DATA_SOURCE_ALREADY_CONNECTED);
	}

	@Test
	@DisplayName("같은 Idempotency-Key 재요청은 자원을 하나만 만든다")
	void sameIdempotencyKeyCreatesOneResource() {
		String key = UUID.randomUUID().toString();

		DataSourceConnectService.ConnectResult first = service.connect(command(key));
		DataSourceConnectService.ConnectResult second = service.connect(command(key));

		assertThat(second).isEqualTo(first);
		assertThat(fixtures.countDataSources(BUSINESS)).isEqualTo(1);
	}

	@Test
	@DisplayName("실패한 요청의 멱등 키는 풀린다 — 같은 키로 다시 시도할 수 있다")
	void idempotencyKeyIsReleasedOnFailure() {
		String key = UUID.randomUUID().toString();

		failingSave.arm();
		assertThatThrownBy(() -> service.connect(command(key)))
				.isInstanceOf(IllegalStateException.class);

		// 풀지 않으면 원인을 고쳐도 TTL 이 끝날 때까지 409 만 돌아온다.
		failingSave.disarm();
		assertThat(service.connect(command(key)).dataSourceId()).startsWith("ds_");
	}

	@Test
	@DisplayName("POS·정산 유형은 400 이다 — 이 API 가 받지 않는 유형이다")
	void unsupportedKindIsValidationError() {
		assertThatThrownBy(() -> service.connect(
				new ConnectCommand(BUSINESS, USER, null, SourceKind.POS, AdapterExposure.REAL,
						ProviderCode.TOSS_PLACE, null, false, null, UUID.randomUUID().toString())))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
	}

	@Test
	@DisplayName("타 사용자의 검증 ID 는 404 다 — 403 이 아니다")
	void otherUsersVerificationIsNotFound() {
		assertThatThrownBy(() -> service.connect(
				new ConnectCommand(BUSINESS, 999L, null, SourceKind.BANK_ACCOUNT,
						AdapterExposure.REAL, ProviderCode.SSAFY_FINANCE, VERIFICATION_ID,
						false, null, UUID.randomUUID().toString())))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.DATA_SOURCE_NOT_FOUND);
	}

	@Test
	void sameKeyWithChangedVerificationIsRejected() {
		String key = UUID.randomUUID().toString();
		service.connect(command(key));
		assertThatThrownBy(() -> service.connect(new ConnectCommand(BUSINESS, USER, null,
				SourceKind.BANK_ACCOUNT, AdapterExposure.REAL, ProviderCode.SSAFY_FINANCE,
				"av_other", false, null, key)))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
	}
	private static ConnectCommand command(String idempotencyKey) {
		return new ConnectCommand(BUSINESS, USER, null, SourceKind.BANK_ACCOUNT,
				AdapterExposure.REAL, ProviderCode.SSAFY_FINANCE, VERIFICATION_ID,
				false, null, idempotencyKey);
	}

	// ── 실패 주입 ────────────────────────────────────────────────

	/**
	 * 저장 <b>직후</b> 예외를 던지는 스텁.
	 *
	 * <p>저장 전에 던지면 "소비가 일어나지 않았다" 를 확인하는 것이 되어 트랜잭션 경계를
	 * 검증하지 못한다. 저장이 실제로 일어난 뒤 던져야 롤백이 되돌리는지 알 수 있다.
	 */
	static class FailingSave {

		private final DataSourceRepository delegate;
		private volatile boolean armed;

		FailingSave(DataSourceRepository delegate) {
			this.delegate = delegate;
		}

		void arm() {
			this.armed = true;
		}

		void disarm() {
			this.armed = false;
		}

		DataSourceEntity save(DataSourceEntity entity) {
			DataSourceEntity saved = delegate.save(entity);
			if (armed) {
				throw new IllegalStateException("테스트가 주입한 저장 실패");
			}
			return saved;
		}
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class FailingSaveConfig {

		@Bean
		FailingSave failingSave(DataSourceRepository real) {
			return new FailingSave(real);
		}

		/**
		 * {@link DataSourceCreator} 만 스텁을 받게 한다.
		 *
		 * <p>{@code @Primary} 로 Repository 전체를 갈아 끼우면 조회 서비스까지 영향을 받아
		 * 무엇이 실패한 것인지 모호해진다. 그래서 트랜잭션 경계 빈만 직접 만들어 준다.
		 *
		 * <p><b>{@code @Transactional} 은 프록시로 붙으므로 여기서 만든 빈에도 적용된다</b> —
		 * {@code @Bean} 메서드가 돌려준 객체도 Spring 이 감싼다. 직접 {@code new} 로 만들어
		 * 서비스에 주입하면 트랜잭션이 열리지 않는다 (그 실수를 이미 한 번 했다).
		 */
		@Bean
		@Primary
		DataSourceCreator creatorWithFailingSave(
				DataSourceRepository real,
				AccountVerificationRepository verifications,
				java.time.Clock clock,
				FailingSave failingSave, com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding bindings) {

			DataSourceRepository stub = new DelegatingDataSourceRepository(real, failingSave);
			return new DataSourceCreator(stub, verifications, clock, bindings);
		}
	}

	/** {@code save} 만 가로채고 나머지는 그대로 위임한다. */
	record DelegatingDataSourceRepository(DataSourceRepository delegate, FailingSave failingSave)
			implements DataSourceRepository {

		@Override
		public DataSourceEntity save(DataSourceEntity entity) {
			return failingSave.save(entity);
		}

		@Override
		public java.util.List<DataSourceEntity> findAllByBusinessIdOrderByCreatedAtAsc(
				long businessId) {
			return delegate.findAllByBusinessIdOrderByCreatedAtAsc(businessId);
		}

		@Override
		public java.util.Optional<DataSourceEntity> findByBusinessIdAndPublicId(
				long businessId, String publicId) {
			return delegate.findByBusinessIdAndPublicId(businessId, publicId);
		}

		@Override
		public java.util.Optional<DataSourceEntity> findByBusinessIdAndPublicIdForUpdate(
				long businessId, String publicId) {
			return delegate.findByBusinessIdAndPublicIdForUpdate(businessId, publicId);
		}

		@Override
		public java.util.List<SourceRecordCount> countRecordsByBusinessId(long businessId) {
			return delegate.countRecordsByBusinessId(businessId);
		}
	}
}

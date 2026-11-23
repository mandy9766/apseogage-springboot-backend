package com.ssafy.apseogage.financial.datasource.infrastructure;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 테스트 행을 <b>SQL 로 직접</b> 넣는다.
 *
 * <h2>왜 엔티티로 넣지 않는가</h2>
 * 이 행들은 실제로 우리가 만드는 것이 아니다 — {@code account_verification} 은
 * {@code DS-07}·{@code DS-08}(BE-004)이, {@code financial_account}·{@code sync_job}·
 * {@code source_record} 는 수집(BE-005)이 만든다. 그 행을 만들자고 엔티티에 생성자와
 * setter 를 열면 <b>테스트만 쓰는 쓰기 경로</b>가 운영 코드에 남고, 나중에 누군가
 * 그것으로 진짜 행을 만든다.
 *
 * <p>SQL 로 넣으면 "이건 남이 만든 행" 이라는 사실이 코드에 그대로 남는다.
 */
final class DataSourceFixtures {

	/** 테스트 안에서 public_id 가 겹치지 않게 한다. 유니크 제약이 걸려 있다. */
	private static final AtomicLong SEQUENCE = new AtomicLong();

	private final JdbcTemplate jdbc;

	DataSourceFixtures(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	static String uniquePublicId(String prefix) {
		return prefix + "%026d".formatted(SEQUENCE.incrementAndGet());
	}

	/**
	 * {@code TIMESTAMPTZ} 바인딩용.
	 *
	 * <p>{@code JdbcTemplate} 에 {@link Instant} 를 그대로 넘기면 PostgreSQL 드라이버가
	 * "SQL 유형을 추론할 수 없다" 로 거부한다. JDBC 가 {@code TIMESTAMPTZ} 에 대응시키는
	 * 타입은 {@link OffsetDateTime} 이다.
	 *
	 * <p>엔티티 쪽은 Hibernate 가 변환해 주므로 {@link Instant} 그대로 둔다.
	 */
	private static OffsetDateTime ts(Instant instant) {
		return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
	}

	/** 모든 테이블을 비운다. 테스트 간 격리. */
	void clean() {
		jdbc.execute("""
				TRUNCATE financial.source_record, financial.account_verification,
				         financial.external_credential, financial.sync_job,
				         financial.financial_account, financial.loan_account,
				         financial.data_source
				RESTART IDENTITY CASCADE
				""");
	}

	long insertDataSource(long businessId, String publicId, String sourceType, String status,
			String provider, boolean mock) {

		Instant now = Instant.parse("2026-09-01T00:00:00Z");
		return jdbc.queryForObject("""
				INSERT INTO financial.data_source (
				    business_id, source_type, connection_status, provider, is_mock,
				    provides_item_level_sales, public_id, created_at, updated_at,
				    collection_start_at, collection_end_at, last_success_at)
				VALUES (?, ?, ?, ?, ?, false, ?, ?, ?, ?, ?, ?)
				RETURNING data_source_id
				""", Long.class, businessId, sourceType, status, provider, mock, publicId,
				ts(now), ts(now), ts(now), ts(now), ts(now));
	}

	/** 실패 소스 — {@code last_error_*} 가 채워져 있고 DS-01 이 그것을 {@code error} 로 낸다. */
	long insertFailedDataSource(long businessId, String publicId, String sourceType, String provider) {
		long id = insertDataSource(businessId, publicId, sourceType, "FAILED", provider, false);
		jdbc.update("""
				UPDATE financial.data_source
				   SET last_error_code = 'POS_UNAUTHORIZED',
				       last_error_message = 'POS 인증이 만료되었습니다.'
				 WHERE data_source_id = ?
				""", id);
		return id;
	}

	void insertFinancialAccount(long businessId, long dataSourceId, String maskedNumber,
			String bankName, String alias, long balance) {

		Instant now = Instant.parse("2026-09-01T00:00:00Z");
		jdbc.update("""
				INSERT INTO financial.financial_account (
				    business_id, data_source_id, external_account_id, bank_code, bank_name,
				    account_number_masked, account_type, current_balance, is_primary,
				    account_alias, verification_status, created_at, updated_at)
				VALUES (?, ?, ?, '088', ?, ?, 'CHECKING', ?, false, ?, 'VERIFIED', ?, ?)
				""", businessId, dataSourceId, "acc-" + dataSourceId, bankName, maskedNumber,
				balance, alias, ts(now), ts(now));
	}

	void insertLoanAccount(long businessId, long dataSourceId, String externalLoanId, String productName) {
		Instant now = Instant.parse("2026-09-01T00:00:00Z");
		jdbc.update("""
				INSERT INTO financial.loan_account (
				    business_id, data_source_id, external_loan_id, product_name,
				    outstanding_balance, created_at, updated_at)
				VALUES (?, ?, ?, ?, 10000000, ?, ?)
				""", businessId, dataSourceId, externalLoanId, productName, ts(now), ts(now));
	}

	void insertSourceRecords(long businessId, long dataSourceId, int count) {
		Instant now = Instant.parse("2026-09-01T00:00:00Z");
		for (int i = 0; i < count; i++) {
			jdbc.update("""
					INSERT INTO financial.source_record (
					    data_source_id, business_id, external_record_id, record_type,
					    received_at, record_status, created_at, updated_at)
					VALUES (?, ?, ?, 'TRANSACTION', ?, 'NORMALIZED', ?, ?)
					""", dataSourceId, businessId, "rec-" + dataSourceId + "-" + i, ts(now), ts(now), ts(now));
		}
	}

	void insertFailedSyncJob(long businessId, long dataSourceId, Instant from, Instant to) {
		Instant now = Instant.parse("2026-09-01T00:00:00Z");
		jdbc.update("""
				INSERT INTO financial.sync_job (
				    business_id, data_source_id, job_type, trigger_type, status, progress_percent,
				    range_start_at, range_end_at, processed_count, created_count, duplicate_count,
				    failed_count, retry_count, max_retries, requested_at, created_at, updated_at,
				    public_id, operation_scope, error_code)
				VALUES (?, ?, 'INCREMENTAL_SYNC', 'USER', 'FAILED', 0, ?, ?, 0, 0, 0, 1, 0, 3,
				        ?, ?, ?, ?, 'INCREMENTAL_SYNC', 'EXTERNAL_PROVIDER_UNAVAILABLE')
				""", businessId, dataSourceId, ts(from), ts(to), ts(now), ts(now), ts(now), uniquePublicId("job_"));
	}

	/**
	 * 소유 확인 행. {@code VERIFIED} 이고 만료 전이며 아직 쓰이지 않은 상태가 기본이다.
	 *
	 * <p>지시대로 <b>행을 직접 넣는다</b> — DS-07·DS-08 을 이번에 만들지 않으므로
	 * 발급 경로가 없다. 검증 로직 자체는 건너뛰지 않는다.
	 */
	long insertVerification(long businessId, long userId, String publicId, String provider,
			String identityHash, Instant expiresAt) {

		Instant now = Instant.parse("2026-09-01T00:00:00Z");
		return jdbc.queryForObject("""
				INSERT INTO financial.account_verification (
				    business_id, public_id, requested_by_user_id, verification_status,
				    verification_method, provider, adapter_mode, account_number_masked,
				    account_identity_hash, attempt_count, max_attempts,
				    requested_at, expires_at, verified_at, created_at, updated_at)
				VALUES (?, ?, ?, 'VERIFIED', 'ONE_WON', ?, 'REAL', '110-***-****89',
				        ?, 1, 5, ?, ?, ?, ?, ?)
				RETURNING account_verification_id
				""", Long.class, businessId, publicId, userId, provider, identityHash,
				ts(now), ts(expiresAt), ts(now), ts(now), ts(now));
	}

	/**
	 * {@code PENDING} 소유 확인 행 — DS-08 이 다루는 상태.
	 *
	 * <p>DS-07 발급 경로가 이번에 생겼지만 여기서는 여전히 SQL 로 넣는다. 저장소 계층
	 * 테스트가 확인하려는 것은 <b>조건부 UPDATE 의 경계</b>이고, 그 앞단 서비스를 끌어오면
	 * 무엇이 실패했는지가 흐려진다.
	 *
	 * @param providerReference {@code null} 이면 "제공자 호출 전 또는 도중에 끊긴" 행이다
	 */
	long insertPendingVerification(long businessId, long userId, String publicId, String provider,
			String identityHash, Instant requestedAt, Instant expiresAt,
			int attemptCount, int maxAttempts, String providerReference) {

		return jdbc.queryForObject("""
				INSERT INTO financial.account_verification (
				    business_id, public_id, requested_by_user_id, verification_status,
				    verification_method, provider, adapter_mode, account_number_masked,
				    account_identity_hash, provider_reference, attempt_count, max_attempts,
				    requested_at, expires_at, created_at, updated_at)
				VALUES (?, ?, ?, 'PENDING', 'ONE_WON', ?, 'REAL', '110-***-****89',
				        ?, ?, ?, ?, ?, ?, ?, ?)
				RETURNING account_verification_id
				""", Long.class, businessId, publicId, userId, provider, identityHash,
				providerReference, attemptCount, maxAttempts,
				ts(requestedAt), ts(expiresAt), ts(requestedAt), ts(requestedAt));
	}

	/** 사업장 집계용 — 상태·시도 횟수를 자유롭게 넣는다. */
	void insertVerificationForQuota(long businessId, long userId, String status,
			Instant requestedAt, int attemptCount) {

		jdbc.update("""
				INSERT INTO financial.account_verification (
				    business_id, public_id, requested_by_user_id, verification_status,
				    verification_method, provider, adapter_mode, account_number_masked,
				    account_identity_hash, attempt_count, max_attempts,
				    requested_at, expires_at, created_at, updated_at)
				VALUES (?, ?, ?, ?, 'ONE_WON', 'SSAFY_FINANCE', 'REAL', '110-***-****89',
				        ?, ?, 5, ?, ?, ?, ?)
				""", businessId, uniquePublicId("av_"), userId, status,
				"hash-" + SEQUENCE.get(), attemptCount,
				ts(requestedAt), ts(requestedAt.plusSeconds(600)), ts(requestedAt), ts(requestedAt));
	}

	String statusOf(String publicId) {
		return jdbc.queryForObject(
				"SELECT verification_status FROM financial.account_verification WHERE public_id = ?",
				String.class, publicId);
	}

	int attemptCountOf(String publicId) {
		return jdbc.queryForObject(
				"SELECT attempt_count FROM financial.account_verification WHERE public_id = ?",
				Integer.class, publicId);
	}

	Instant expiresAtOf(String publicId) {
		OffsetDateTime expiresAt = jdbc.queryForObject(
				"SELECT expires_at FROM financial.account_verification WHERE public_id = ?",
				OffsetDateTime.class, publicId);
		return expiresAt == null ? null : expiresAt.toInstant();
	}

	void insertExternalCredential(long businessId, long dataSourceId, String status) {
		Instant now = Instant.parse("2026-09-01T00:00:00Z");
		jdbc.update("""
				INSERT INTO financial.external_credential (
				    business_id, data_source_id, provider, credential_type, credential_ref,
				    status, issued_at, created_at, updated_at)
				VALUES (?, ?, 'SSAFY_FINANCE', 'OAUTH_REFRESH_TOKEN', 'secretsmanager://ref/1',
				        ?, ?, ?, ?)
				""", businessId, dataSourceId, status, ts(now), ts(now), ts(now));
	}

	Instant usedAtOf(String publicId) {
		OffsetDateTime usedAt = jdbc.queryForObject(
				"SELECT used_at FROM financial.account_verification WHERE public_id = ?",
				OffsetDateTime.class, publicId);
		return usedAt == null ? null : usedAt.toInstant();
	}

	long countConsumed(String publicId) {
		return jdbc.queryForObject("""
				SELECT COUNT(*) FROM financial.account_verification
				 WHERE public_id = ? AND used_at IS NOT NULL
				""", Long.class, publicId);
	}
}

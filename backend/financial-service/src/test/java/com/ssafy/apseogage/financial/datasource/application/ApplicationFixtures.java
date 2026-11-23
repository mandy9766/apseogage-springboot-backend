package com.ssafy.apseogage.financial.datasource.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * application 테스트용 행 삽입.
 *
 * <p>{@code infrastructure} 쪽 {@code DataSourceFixtures} 와 사본 관계다 — 둘 다
 * package-private 이고, 공용으로 빼면 두 계층의 테스트가 같은 픽스처에 묶여 한쪽 요구가
 * 다른 쪽 헬퍼를 흔든다. 여기 필요한 것만 둔다.
 *
 * <p>SQL 로 직접 넣는 이유는 {@code DataSourceFixtures} 와 같다 — 이 행들은
 * BE-004·BE-005 가 만드는 것이라, 넣자고 엔티티에 쓰기 경로를 열면 그것이 운영 코드에 남는다.
 */
final class ApplicationFixtures {

	private static final AtomicLong SEQUENCE = new AtomicLong();

	private static final Instant DEFAULT_NOW = Instant.parse("2026-09-01T00:00:00Z");

	private final JdbcTemplate jdbc;

	ApplicationFixtures(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** {@code TIMESTAMPTZ} 바인딩. {@code JdbcTemplate} 은 {@link Instant} 를 받지 못한다. */
	private static OffsetDateTime ts(Instant instant) {
		return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
	}

	void clean() {
		jdbc.execute("""
				TRUNCATE financial.source_record, financial.account_verification,
				         financial.external_credential, financial.sync_job,
				         financial.financial_account, financial.loan_account,
				         financial.data_source
				RESTART IDENTITY CASCADE
				""");
	}

	long dataSource(long businessId, String publicId, String sourceType, String status,
			String provider) {
		return dataSourceWithSeed(businessId, publicId, sourceType, status, provider, false, null);
	}

	long dataSourceWithSeed(long businessId, String publicId, String sourceType, String status,
			String provider, boolean mock, String seedVersion) {

		return jdbc.queryForObject("""
				INSERT INTO financial.data_source (
				    business_id, source_type, connection_status, provider, is_mock, seed_version,
				    provides_item_level_sales, public_id, created_at, updated_at, connected_at)
				VALUES (?, ?, ?, ?, ?, ?, false, ?, ?, ?, ?)
				RETURNING data_source_id
				""", Long.class, businessId, sourceType, status, provider, mock, seedVersion,
				publicId, ts(DEFAULT_NOW), ts(DEFAULT_NOW), ts(DEFAULT_NOW));
	}

	void collectionRange(long dataSourceId, Instant from, Instant to) {
		jdbc.update("""
				UPDATE financial.data_source
				   SET collection_start_at = ?, collection_end_at = ?, last_success_at = ?
				 WHERE data_source_id = ?
				""", ts(from), ts(to), ts(to), dataSourceId);
	}

	void failure(long dataSourceId, String code, String message) {
		jdbc.update("""
				UPDATE financial.data_source
				   SET last_error_code = ?, last_error_message = ?
				 WHERE data_source_id = ?
				""", code, message, dataSourceId);
	}

	void account(long businessId, long dataSourceId, String maskedNumber, String bankName,
			long balance) {

		jdbc.update("""
				INSERT INTO financial.financial_account (
				    business_id, data_source_id, external_account_id, bank_code, bank_name,
				    account_number_masked, account_type, current_balance, is_primary,
				    verification_status, created_at, updated_at)
				VALUES (?, ?, ?, '088', ?, ?, 'CHECKING', ?, false, 'VERIFIED', ?, ?)
				""", businessId, dataSourceId, "acc-" + dataSourceId, bankName, maskedNumber,
				balance, ts(DEFAULT_NOW), ts(DEFAULT_NOW));
	}

	/**
	 * 개설일을 아는 계좌 (BE-005 · V20).
	 *
	 * <p>{@link #account} 는 {@code opened_at} 을 비워 둔다 — V20 이전에 만들어진 행의
	 * 상태이고 그쪽도 계속 검증해야 한다.
	 */
	void accountOpenedAt(long businessId, long dataSourceId, String maskedNumber, String bankName,
			long balance, LocalDate openedAt) {
		jdbc.update("""
				INSERT INTO financial.financial_account (
				    business_id, data_source_id, external_account_id, bank_code, bank_name,
				    account_number_masked, account_type, current_balance, is_primary,
				    verification_status, opened_at, created_at, updated_at)
				VALUES (?, ?, ?, '088', ?, ?, 'CHECKING', ?, false, 'VERIFIED', ?, ?, ?)
				""", businessId, dataSourceId, "acc-" + dataSourceId, bankName, maskedNumber,
				balance, openedAt, ts(DEFAULT_NOW), ts(DEFAULT_NOW));
	}

	void loan(long businessId, long dataSourceId, String externalLoanId, String productName) {
		jdbc.update("""
				INSERT INTO financial.loan_account (
				    business_id, data_source_id, external_loan_id, product_name,
				    outstanding_balance, created_at, updated_at)
				VALUES (?, ?, ?, ?, 10000000, ?, ?)
				""", businessId, dataSourceId, externalLoanId, productName,
				ts(DEFAULT_NOW), ts(DEFAULT_NOW));
	}

	void sourceRecords(long businessId, long dataSourceId, int count) {
		for (int i = 0; i < count; i++) {
			jdbc.update("""
					INSERT INTO financial.source_record (
					    data_source_id, business_id, external_record_id, record_type,
					    received_at, record_status, created_at, updated_at)
					VALUES (?, ?, ?, 'TRANSACTION', ?, 'NORMALIZED', ?, ?)
					""", dataSourceId, businessId, "rec-" + dataSourceId + "-" + i,
					ts(DEFAULT_NOW), ts(DEFAULT_NOW), ts(DEFAULT_NOW));
		}
	}

	void syncJob(long businessId, long dataSourceId, String jobType, String status) {
		jdbc.update("""
				INSERT INTO financial.sync_job (
				    business_id, data_source_id, job_type, trigger_type, status, progress_percent,
				    processed_count, created_count, duplicate_count, failed_count,
				    retry_count, max_retries, requested_at, completed_at, created_at, updated_at,
				    public_id, operation_scope)
				VALUES (?, ?, ?, 'USER', ?, 100, 24, 24, 0, 0, 0, 3, ?, ?, ?, ?, ?, ?)
				""", businessId, dataSourceId, jobType, status,
				ts(DEFAULT_NOW), ts(DEFAULT_NOW), ts(DEFAULT_NOW), ts(DEFAULT_NOW),
				nextPublicId("job_"), jobType);
	}

	void failedSyncJob(long businessId, long dataSourceId, Instant from, Instant to) {
		jdbc.update("""
				INSERT INTO financial.sync_job (
				    business_id, data_source_id, job_type, trigger_type, status, progress_percent,
				    range_start_at, range_end_at, processed_count, created_count, duplicate_count,
				    failed_count, retry_count, max_retries, requested_at, created_at, updated_at,
				    public_id, operation_scope, error_code)
				VALUES (?, ?, 'INCREMENTAL_SYNC', 'USER', 'FAILED', 0, ?, ?, 0, 0, 0, 1, 0, 3,
				        ?, ?, ?, ?, 'INCREMENTAL_SYNC', 'EXTERNAL_PROVIDER_UNAVAILABLE')
				""", businessId, dataSourceId, ts(from), ts(to),
				ts(DEFAULT_NOW), ts(DEFAULT_NOW), ts(DEFAULT_NOW), nextPublicId("job_"));
	}

	/**
	 * 소유 확인 행. 기본은 {@code VERIFIED} · 만료 전 · 미사용.
	 *
	 * <p>DS-07·DS-08 을 이번에 만들지 않으므로 지시대로 직접 넣는다.
	 * 검증 로직 자체는 건너뛰지 않는다.
	 */
	void verification(long businessId, long userId, String publicId, String provider,
			String identityHash, Instant expiresAt) {

		// requested_at 을 expires_at 에서 거꾸로 잡는다.
		//
		// DDL 의 account_verification_expiry_ck 가 expires_at > requested_at 을 강제한다.
		// 고정된 requested_at 을 쓰면 "이미 만료된 검증" 픽스처가 그 제약에 걸려
		// INSERT 자체가 실패한다 (실제로 한 번 걸렸다). 제약이 제 일을 한 것이므로
		// 제약을 피하지 않고 픽스처를 현실적인 값으로 만든다 — 만료된 검증도
		// 발급 시점에는 유효했다.
		Instant requestedAt = expiresAt.minusSeconds(300);

		jdbc.update("""
				INSERT INTO financial.account_verification (
				    business_id, public_id, requested_by_user_id, verification_status,
				    verification_method, provider, adapter_mode, account_number_masked,
				    account_identity_hash, attempt_count, max_attempts,
				    requested_at, expires_at, verified_at, created_at, updated_at)
				VALUES (?, ?, ?, 'VERIFIED', 'ONE_WON', ?, 'REAL', '110-***-****89',
				        ?, 1, 5, ?, ?, ?, ?, ?)
				""", businessId, publicId, userId, provider, identityHash,
				ts(requestedAt), ts(expiresAt), ts(requestedAt), ts(requestedAt), ts(requestedAt));
	}

	/** 이미 연결에 소비된 검증행. DS-04 의 "같은 계좌인가" 기준이 된다. */
	void consumedVerification(long businessId, long userId, String publicId, String provider,
			String identityHash, long dataSourceId) {

		verification(businessId, userId, publicId, provider, identityHash,
				Instant.parse("2026-12-31T00:00:00Z"));
		jdbc.update("""
				UPDATE financial.account_verification
				   SET used_at = ?, data_source_id = ?
				 WHERE public_id = ?
				""", ts(DEFAULT_NOW), dataSourceId, publicId);
	}

	void externalCredential(long businessId, long dataSourceId, String status) {
		jdbc.update("""
				INSERT INTO financial.external_credential (
				    business_id, data_source_id, provider, credential_type, credential_ref,
				    status, issued_at, created_at, updated_at)
				VALUES (?, ?, 'SSAFY_FINANCE', 'OAUTH_REFRESH_TOKEN', 'secretsmanager://ref/1',
				        ?, ?, ?, ?)
				""", businessId, dataSourceId, status,
				ts(DEFAULT_NOW), ts(DEFAULT_NOW), ts(DEFAULT_NOW));
	}

	String statusOf(String publicId) {
		return jdbc.queryForObject(
				"SELECT connection_status FROM financial.data_source WHERE public_id = ?",
				String.class, publicId);
	}

	Instant collectionStartOf(String publicId) {
		OffsetDateTime value = jdbc.queryForObject(
				"SELECT collection_start_at FROM financial.data_source WHERE public_id = ?",
				OffsetDateTime.class, publicId);
		return value == null ? null : value.toInstant();
	}

	long countDataSources(long businessId) {
		return jdbc.queryForObject(
				"SELECT COUNT(*) FROM financial.data_source WHERE business_id = ?",
				Long.class, businessId);
	}

	long countSourceRecords(long dataSourceId) {
		return jdbc.queryForObject(
				"SELECT COUNT(*) FROM financial.source_record WHERE data_source_id = ?",
				Long.class, dataSourceId);
	}

	Instant usedAtOf(String publicId) {
		OffsetDateTime value = jdbc.queryForObject(
				"SELECT used_at FROM financial.account_verification WHERE public_id = ?",
				OffsetDateTime.class, publicId);
		return value == null ? null : value.toInstant();
	}

	String credentialStatusOf(long dataSourceId) {
		return jdbc.queryForObject(
				"SELECT status FROM financial.external_credential WHERE data_source_id = ?",
				String.class, dataSourceId);
	}

	private static String nextPublicId(String prefix) {
		return prefix + "%026d".formatted(SEQUENCE.incrementAndGet());
	}
}

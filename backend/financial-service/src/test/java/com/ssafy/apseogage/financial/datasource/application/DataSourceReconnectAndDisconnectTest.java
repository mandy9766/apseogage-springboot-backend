package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.application.DataSourceReconnectService.ReconnectCommand;
import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.datasource.domain.ConnectionStatus;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * DS-04 재연결 · DS-05 해제.
 *
 * <p><b>완료 기준 두 개</b>가 여기 있다.
 * <ul>
 *   <li>FAILED 소스 DS-04 → {@code 200} 이고 {@code source_record} 건수·
 *       {@code collection_start_at} 불변</li>
 *   <li>CONNECTED 소스 DS-04 → {@code 409}</li>
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class DataSourceReconnectAndDisconnectTest {

	private static final long BUSINESS = 8001L;
	private static final long OTHER_BUSINESS = 8002L;
	private static final long USER = 55L;
	private static final String HASH = "hash-account-A";
	private static final String OTHER_HASH = "hash-account-B";
	private static final Instant FUTURE = Instant.parse("2026-12-31T00:00:00Z");
	private static final Instant COLLECTED_FROM = Instant.parse("2025-09-01T00:00:00Z");

	@Autowired
	private DataSourceReconnectService reconnectService;

	@Autowired
	private DataSourceDisconnectService disconnectService;

	@Autowired
	private JdbcTemplate jdbc;

	private ApplicationFixtures fixtures;

	@BeforeEach
	void setUp() {
		fixtures = new ApplicationFixtures(jdbc);
		fixtures.clean();
		jdbc.update("INSERT INTO financial.provider_business_identity(business_id,business_public_id,created_at) VALUES (?, ?, '2000-01-01T00:00:00Z') ON CONFLICT (business_id) DO UPDATE SET created_at = EXCLUDED.created_at", BUSINESS, "biz_00000000000000000000008001");
	}

	// ── 완료 기준 ────────────────────────────────────────────────

	@Test
	@DisplayName("완료 기준 — FAILED 소스 재연결은 200 이고 수집 이력이 불변이다")
	void reconnectPreservesCollectionHistory() {
		long id = failedAccountSource("ds_bank");
		fixtures.sourceRecords(BUSINESS, id, 5);
		fixtures.collectionRange(id, COLLECTED_FROM, Instant.parse("2026-09-01T00:00:00Z"));
		fixtures.consumedVerification(BUSINESS, USER, "av_old", "SSAFY_FINANCE", HASH, id);
		fixtures.verification(BUSINESS, USER, "av_new", "SSAFY_FINANCE", HASH, FUTURE);

		DataSourceReconnectService.ReconnectResult result =
				reconnectService.reconnect(command("ds_bank", "av_new"));

		assertThat(result.dataSourceId()).isEqualTo("ds_bank");
		assertThat(fixtures.statusOf("ds_bank")).isEqualTo("CONNECTED");

		// 과거 거래와 수집 시작점을 초기화하지 않는다 (FR-DATA-016).
		assertThat(fixtures.countSourceRecords(id))
				.as("재연결이 과거 거래를 지우면 안 된다").isEqualTo(5);
		assertThat(fixtures.collectionStartOf("ds_bank"))
				.as("수집 시작점을 전진·초기화하면 빠진 구간을 다시 받을 기회가 사라진다")
				.isEqualTo(COLLECTED_FROM);
	}

	@Test
	@DisplayName("완료 기준 — CONNECTED 소스 재연결은 409 다")
	void reconnectingConnectedSourceIsConflict() {
		long id = fixtures.dataSource(BUSINESS, "ds_live", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE");
		fixtures.consumedVerification(BUSINESS, USER, "av_old", "SSAFY_FINANCE", HASH, id);
		fixtures.verification(BUSINESS, USER, "av_new", "SSAFY_FINANCE", HASH, FUTURE);

		assertThatThrownBy(() -> reconnectService.reconnect(command("ds_live", "av_new")))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE);

		// 상태를 바꾸지 않는다.
		assertThat(fixtures.statusOf("ds_live")).isEqualTo("CONNECTED");
	}

	// ── DS-04 판정 ──────────────────────────────────────────────

	@Test
	@DisplayName("DISCONNECTED 소스는 되살릴 수 있다")
	void disconnectedSourceCanBeReconnected() {
		long id = fixtures.dataSource(BUSINESS, "ds_off", "BANK_ACCOUNT", "DISCONNECTED",
				"SSAFY_FINANCE");
		fixtures.consumedVerification(BUSINESS, USER, "av_old", "SSAFY_FINANCE", HASH, id);
		fixtures.verification(BUSINESS, USER, "av_new", "SSAFY_FINANCE", HASH, FUTURE);

		reconnectService.reconnect(command("ds_off", "av_new"));

		assertThat(fixtures.statusOf("ds_off")).isEqualTo("CONNECTED");
	}

	@Test
	@DisplayName("POS 재연결은 409 POS_RECONNECT_REQUIRES_CONFIRMATION 이다")
	void posReconnectRequiresConfirmation() {
		fixtures.dataSource(BUSINESS, "ds_pos", "POS", "FAILED", "TOSS_PLACE");

		assertThatThrownBy(() -> reconnectService.reconnect(command("ds_pos", null)))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.POS_RECONNECT_REQUIRES_CONFIRMATION);
	}

	@Test
	@DisplayName("다른 계좌를 가리키는 검증은 409 다 — ID 와 과거 이력은 유지된다")
	void differentAccountIsConflict() {
		long id = failedAccountSource("ds_bank");
		fixtures.sourceRecords(BUSINESS, id, 3);
		fixtures.consumedVerification(BUSINESS, USER, "av_old", "SSAFY_FINANCE", HASH, id);
		fixtures.verification(BUSINESS, USER, "av_other", "SSAFY_FINANCE", OTHER_HASH, FUTURE);

		assertThatThrownBy(() -> reconnectService.reconnect(command("ds_bank", "av_other")))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE);

		assertThat(fixtures.statusOf("ds_bank")).isEqualTo("FAILED");
		assertThat(fixtures.countSourceRecords(id)).isEqualTo(3);
	}

	@Test
	@DisplayName("adapterMode 전환 시도는 409 다")
	void adapterSwitchIsConflict() {
		long id = failedAccountSource("ds_bank");
		fixtures.consumedVerification(BUSINESS, USER, "av_old", "SSAFY_FINANCE", HASH, id);
		fixtures.verification(BUSINESS, USER, "av_new", "SSAFY_FINANCE", HASH, FUTURE);

		assertThatThrownBy(() -> reconnectService.reconnect(
				new ReconnectCommand(BUSINESS, USER, "ds_bank", "av_new", false,
						AdapterExposure.MOCK, null, UUID.randomUUID().toString())))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE);
	}

	@Test
	@DisplayName("만료된 검증은 410 이고 상태가 바뀌지 않는다")
	void expiredVerificationIsGone() {
		long id = failedAccountSource("ds_bank");
		fixtures.consumedVerification(BUSINESS, USER, "av_old", "SSAFY_FINANCE", HASH, id);
		fixtures.verification(BUSINESS, USER, "av_expired", "SSAFY_FINANCE", HASH,
				Instant.parse("2020-01-01T00:00:00Z"));

		assertThatThrownBy(() -> reconnectService.reconnect(command("ds_bank", "av_expired")))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED);

		assertThat(fixtures.statusOf("ds_bank")).isEqualTo("FAILED");
	}

	@Test
	@DisplayName("소유 확인 ID 를 빼면 400 이다 — 409 가 아니다")
	void missingVerificationIdIsValidationError() {
		long id = failedAccountSource("ds_bank");
		fixtures.consumedVerification(BUSINESS, USER, "av_old", "SSAFY_FINANCE", HASH, id);

		assertThatThrownBy(() -> reconnectService.reconnect(command("ds_bank", null)))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
	}

	@Test
	@DisplayName("타 사업장 소스는 404 다")
	void foreignSourceIsNotFound() {
		fixtures.dataSource(OTHER_BUSINESS, "ds_theirs", "BANK_ACCOUNT", "FAILED", "SSAFY_FINANCE");

		assertThatThrownBy(() -> reconnectService.reconnect(command("ds_theirs", null)))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.DATA_SOURCE_NOT_FOUND);
	}

	@Test
	@DisplayName("재연결에 쓴 검증은 소비된다 — 같은 ID 로 두 번 재연결할 수 없다")
	void verificationIsConsumedByReconnect() {
		long id = failedAccountSource("ds_bank");
		fixtures.consumedVerification(BUSINESS, USER, "av_old", "SSAFY_FINANCE", HASH, id);
		fixtures.verification(BUSINESS, USER, "av_new", "SSAFY_FINANCE", HASH, FUTURE);

		reconnectService.reconnect(command("ds_bank", "av_new"));
		assertThat(fixtures.usedAtOf("av_new")).isNotNull();

		// 다시 FAILED 로 만들고 같은 검증으로 시도하면 소비됨으로 막힌다.
		jdbc.update("UPDATE financial.data_source SET connection_status = 'FAILED' "
				+ "WHERE public_id = 'ds_bank'");

		assertThatThrownBy(() -> reconnectService.reconnect(command("ds_bank", "av_new")))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.BANK_ACCOUNT_VERIFICATION_ALREADY_USED);
	}

	// ── DS-05 ───────────────────────────────────────────────────

	@Test
	@DisplayName("해제하면 DISCONNECTED 가 되고 보존 건수를 안내한다")
	void disconnectKeepsDataAndReportsCount() {
		long id = fixtures.dataSource(BUSINESS, "ds_pos", "POS", "CONNECTED", "TOSS_PLACE");
		fixtures.sourceRecords(BUSINESS, id, 12);

		DataSourceDisconnectService.DisconnectResult result =
				disconnectService.disconnect(BUSINESS, "ds_pos");

		assertThat(result.status()).isEqualTo(ConnectionStatus.DISCONNECTED);
		assertThat(result.keptTransactions()).isEqualTo(12);
		assertThat(result.affectedFeatures()).isNotEmpty();
		// 거래를 지우지 않는다.
		assertThat(fixtures.countSourceRecords(id)).isEqualTo(12);
	}

	@Test
	@DisplayName("보존 정책 문구에 기간을 쓰지 않는다 (D-10 · OI-027)")
	void retentionPolicyStatesNoPeriod() {
		fixtures.dataSource(BUSINESS, "ds_pos", "POS", "CONNECTED", "TOSS_PLACE");

		String policy = disconnectService.disconnect(BUSINESS, "ds_pos").dataRetentionPolicy();

		// "90일" 은 NFR-031 에 근거가 없다. 근거 없는 기간을 약속하지 않는다.
		assertThat(policy).doesNotContain("90").doesNotContain("일간");
		assertThat(policy).isNotBlank();
	}

	@Test
	@DisplayName("자격증명이 있으면 폐기하고 credentialRevoked 가 true 다")
	void credentialIsRevoked() {
		long id = fixtures.dataSource(BUSINESS, "ds_loan", "LOAN", "CONNECTED", "SSAFY_FINANCE");
		fixtures.externalCredential(BUSINESS, id, "ACTIVE");

		assertThat(disconnectService.disconnect(BUSINESS, "ds_loan").credentialRevoked()).isTrue();
		assertThat(fixtures.credentialStatusOf(id)).isEqualTo("REVOKED");
	}

	@Test
	@DisplayName("폐기할 자격증명이 없어도 credentialRevoked 는 true 다 — 계좌 경로가 그렇다")
	void credentialRevokedWhenNothingToRevoke() {
		fixtures.dataSource(BUSINESS, "ds_bank", "BANK_ACCOUNT", "CONNECTED", "SSAFY_FINANCE");

		// OI-005 Q1 = D 라 계좌 경로는 저장하는 자격증명이 없다.
		assertThat(disconnectService.disconnect(BUSINESS, "ds_bank").credentialRevoked()).isTrue();
	}

	@Test
	@DisplayName("이미 해제된 소스에 다시 호출해도 200 이고 시각을 덮어쓰지 않는다")
	void disconnectIsIdempotent() {
		long id = fixtures.dataSource(BUSINESS, "ds_pos", "POS", "CONNECTED", "TOSS_PLACE");
		fixtures.externalCredential(BUSINESS, id, "ACTIVE");

		disconnectService.disconnect(BUSINESS, "ds_pos");
		Instant firstRevokedAt = revokedAtOf(id);

		DataSourceDisconnectService.DisconnectResult second =
				disconnectService.disconnect(BUSINESS, "ds_pos");

		assertThat(second.status()).isEqualTo(ConnectionStatus.DISCONNECTED);
		assertThat(second.credentialRevoked()).isTrue();
		assertThat(revokedAtOf(id))
				.as("덮어쓰면 최초 폐기 시각을 잃는다")
				.isEqualTo(firstRevokedAt);
	}

	@Test
	@DisplayName("타 사업장 소스 해제는 404 다")
	void disconnectingForeignSourceIsNotFound() {
		fixtures.dataSource(OTHER_BUSINESS, "ds_theirs", "POS", "CONNECTED", "TOSS_PLACE");

		assertThatThrownBy(() -> disconnectService.disconnect(BUSINESS, "ds_theirs"))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.DATA_SOURCE_NOT_FOUND);
	}

	@Test
	@DisplayName("정산 소스도 해제된다 — 계좌 전용이 아니다")
	void settlementSourceCanBeDisconnected() {
		fixtures.dataSource(BUSINESS, "ds_card", "CARD_SETTLEMENT", "CONNECTED",
				"CARD_SETTLEMENT_FILE");

		assertThat(disconnectService.disconnect(BUSINESS, "ds_card").affectedFeatures())
				.anySatisfy(feature -> assertThat(feature).contains("정산"));
	}

	// ── fixture ─────────────────────────────────────────────────

	@Test
	void sameKeyCannotReconnectAnotherSource() {
		long id = failedAccountSource("ds_bank");
		failedAccountSource("ds_other");
		fixtures.consumedVerification(BUSINESS, USER, "av_old", "SSAFY_FINANCE", HASH, id);
		fixtures.verification(BUSINESS, USER, "av_new", "SSAFY_FINANCE", HASH, FUTURE);
		String key = UUID.randomUUID().toString();
		var first = new ReconnectCommand(BUSINESS, USER, "ds_bank", "av_new", false, null, null, key);
		reconnectService.reconnect(first);
		assertThatThrownBy(() -> reconnectService.reconnect(new ReconnectCommand(
				BUSINESS, USER, "ds_other", "av_new", false, null, null, key)))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
		assertThat(fixtures.statusOf("ds_other")).isEqualTo("FAILED");
	}
	private long failedAccountSource(String publicId) {
		return fixtures.dataSource(BUSINESS, publicId, "BANK_ACCOUNT", "FAILED", "SSAFY_FINANCE");
	}

	private static ReconnectCommand command(String dataSourceId, String verificationId) {
		return new ReconnectCommand(BUSINESS, USER, dataSourceId, verificationId, false,
				null, null, UUID.randomUUID().toString());
	}

	private Instant revokedAtOf(long dataSourceId) {
		java.time.OffsetDateTime value = jdbc.queryForObject(
				"SELECT revoked_at FROM financial.external_credential WHERE data_source_id = ?",
				java.time.OffsetDateTime.class, dataSourceId);
		return value == null ? null : value.toInstant();
	}
}

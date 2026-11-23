package com.ssafy.apseogage.financial.sync.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.integration.domain.AccountIdentity;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/** A provider list is not ownership proof: these tests exercise the actual guarded SQL. */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class FinancialAccountOwnershipPropagationTest {
    private static final long BUSINESS = 9588L;
    private static final String TOKEN = "synthetic-selected-token";
    private static final String PUBLIC_BUSINESS = "biz_01K00000000000000000000088";
    @Autowired FinancialAccountCollectionRepository repository;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transaction;
    private long source;

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM financial.account_verification WHERE business_id=?", BUSINESS);
        jdbc.update("DELETE FROM financial.financial_account WHERE business_id=?", BUSINESS);
        jdbc.update("DELETE FROM financial.data_source WHERE business_id=?", BUSINESS);
        jdbc.update("DELETE FROM financial.provider_business_identity WHERE business_id=?", BUSINESS);
        jdbc.update("INSERT INTO financial.provider_business_identity VALUES (?,?,now()-interval '1 day')", BUSINESS, PUBLIC_BUSINESS);
        source = jdbc.queryForObject("""
            INSERT INTO financial.data_source
            (business_id,source_type,connection_status,is_mock,public_id,provides_item_level_sales,provider,credential_ref,created_at,updated_at)
            VALUES (?,'BANK_ACCOUNT','CONNECTED',false,?,false,'SSAFY_FINANCE',?,now(),now()) RETURNING data_source_id
            """, Long.class, BUSINESS, PublicId.generate(PublicId.Prefix.DATA_SOURCE).value(), "ssafy-business:" + PUBLIC_BUSINESS);
        transaction.executeWithoutResult(s -> repository.insertMissing(BUSINESS, source, null, TOKEN,
                "004", "test bank", "***1234", "CHECKING", 1000000, null, Instant.now()));
        jdbc.update("""
            INSERT INTO financial.account_verification
            (business_id,data_source_id,public_id,requested_by_user_id,bank_code,account_number_masked,
            verification_method,verification_status,attempt_count,max_attempts,requested_at,expires_at,
            verified_at,used_at,created_at,updated_at,account_identity_hash,provider,adapter_mode)
            VALUES (?,?,?,1,'004','***1234','ONE_WON','VERIFIED',1,3,now()-interval '2 hours',now()-interval '1 hour',
            now()-interval '2 hours',now()-interval '90 minutes',now(),now(),?,'SSAFY_FINANCE','REAL')
            """, BUSINESS, source, PublicId.generate(PublicId.Prefix.ACCOUNT_VERIFICATION).value(), identity(TOKEN));
    }

    @Test void consumedProofRemainsValidAfterItsConnectionDeadlineAndPromotionIsIdempotent() {
        assertThat(promote(BUSINESS, source, TOKEN, "SSAFY_FINANCE")).isEqualTo(1);
        Instant activation = jdbc.queryForObject("SELECT activated_at FROM financial.financial_account WHERE data_source_id=?", Instant.class, source);
        assertThat(activation).isNotNull();
        assertThat(promote(BUSINESS, source, TOKEN, "SSAFY_FINANCE")).isZero();
        assertThat(jdbc.queryForObject("SELECT activated_at FROM financial.financial_account WHERE data_source_id=?", Instant.class, source)).isEqualTo(activation);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "unconsumed", "unverified", "wrong-proof-provider", "wrong-proof-mode",
            "wrong-identity", "wrong-bank", "legacy-proof", "wrong-binding", "disconnected", "mock"})
    void invalidOrUnboundOwnershipNeverActivates(String invalid) {
        switch (invalid) {
            case "missing" -> jdbc.update("DELETE FROM financial.account_verification WHERE business_id=?", BUSINESS);
            case "unconsumed" -> proof("used_at=null");
            case "unverified" -> proof("verification_status='PENDING', verified_at=null, used_at=null");
            case "wrong-proof-provider" -> proof("provider='MOCK'");
            case "wrong-proof-mode" -> proof("adapter_mode='MOCK'");
            case "wrong-identity" -> proof("account_identity_hash='not-selected'");
            case "wrong-bank" -> proof("bank_code='088'");
            case "legacy-proof" -> proof("requested_at=now()-interval '2 days'");
            case "wrong-binding" -> source("credential_ref='ssafy-business:legacy'");
            case "disconnected" -> source("connection_status='DISCONNECTED'");
            case "mock" -> source("is_mock=true");
            default -> throw new AssertionError(invalid);
        }
        assertThat(promote(BUSINESS, source, TOKEN, "SSAFY_FINANCE")).isZero();
        assertUnverified();
    }

    @Test void businessSourceProviderAndExternalTokenAreAllScoped() {
        assertThat(promote(BUSINESS + 1, source, TOKEN, "SSAFY_FINANCE")).isZero();
        assertThat(promote(BUSINESS, source + 1, TOKEN, "SSAFY_FINANCE")).isZero();
        assertThat(promote(BUSINESS, source, TOKEN, "MOCK")).isZero();
        assertThat(promote(BUSINESS, source, "unselected", "SSAFY_FINANCE")).isZero();
        assertUnverified();
    }

    @ParameterizedTest
    @ValueSource(strings = {"FAILED", "CONNECTING"})
    void normallyCollectableRetryStatesRetainValidOwnership(String state) {
        jdbc.update("UPDATE financial.data_source SET connection_status=? WHERE data_source_id=?", state, source);
        assertThat(promote(BUSINESS, source, TOKEN, "SSAFY_FINANCE")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2.0.0", "2.1.20260922", "2.1.0", "2.2.20260923"})
    void explicitlyConnectedSeedAccountUsesConsumedProofWithoutProviderBinding(String version) {
        seedProof();
        source("seed_version='" + version + "'");
        assertThat(promote(BUSINESS, source, TOKEN, "MOCK")).isEqualTo(1);
        assertThat(promote(BUSINESS, source, TOKEN, "MOCK")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "unconsumed", "unverified", "wrong-mode", "wrong-identity",
            "wrong-bank", "wrong-provider", "disconnected", "real", "credential", "legacy"})
    void seedListingAloneNeverActivatesAnAccount(String invalid) {
        seedProof();
        switch (invalid) {
            case "missing" -> jdbc.update("DELETE FROM financial.account_verification WHERE business_id=?", BUSINESS);
            case "unconsumed" -> proof("used_at=null");
            case "unverified" -> proof("verification_status='PENDING', verified_at=null, used_at=null");
            case "wrong-mode" -> proof("adapter_mode='REAL'");
            case "wrong-identity" -> proof("account_identity_hash='not-selected'");
            case "wrong-bank" -> proof("bank_code='088'");
            case "wrong-provider" -> proof("provider='SSAFY_FINANCE'");
            case "disconnected" -> source("connection_status='DISCONNECTED'");
            case "real" -> source("is_mock=false");
            case "credential" -> source("credential_ref='unexpected-binding'");
            case "legacy" -> source("seed_version='1.0.0'");
            default -> throw new AssertionError(invalid);
        }
        assertThat(promote(BUSINESS, source, TOKEN, "MOCK")).isZero();
        assertUnverified();
    }

    @ParameterizedTest
    @ValueSource(strings={"2.2.0","2.2.2026092","2.3.20260923","3.0.0","2.1.1"})
    void unknownSeedFamiliesAndMalformedVersionShapesCannotActivate(String version) {
        seedProof();
        source("seed_version='"+version+"'");
        assertThat(promote(BUSINESS,source,TOKEN,"MOCK")).isZero();
        assertUnverified();
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"2.1.0,unconsumed","2.1.0,wrong-bank","2.1.0,wrong-identity",
        "2.2.20260923,unconsumed","2.2.20260923,wrong-bank","2.2.20260923,wrong-identity"})
    void newSeedVersionsStillRequireValidConsumedOwnership(String version,String invalid) {
        seedProof();
        source("seed_version='"+version+"'");
        switch(invalid) {
            case "unconsumed" -> proof("used_at=null");
            case "wrong-bank" -> proof("bank_code='088'");
            case "wrong-identity" -> proof("account_identity_hash='not-selected'");
            default -> throw new AssertionError(invalid);
        }
        assertThat(promote(BUSINESS,source,TOKEN,"MOCK")).isZero();
        assertUnverified();
    }

    private void seedProof() {
        source("provider='MOCK',is_mock=true,credential_ref=null,seed_version='2.0.0'");
        proof("provider='MOCK',adapter_mode='MOCK'");
        jdbc.update("UPDATE financial.account_verification SET account_identity_hash=? WHERE business_id=?",
                AccountIdentity.of(ProviderCode.MOCK, "004", TOKEN), BUSINESS);
        jdbc.update("DELETE FROM financial.provider_business_identity WHERE business_id=?", BUSINESS);
    }

    private int promote(long business, long dataSource, String token, String provider) {
        return transaction.execute(s -> repository.activateFromConsumedOwnership(business, dataSource, token,
                "004", provider, AccountIdentity.of(ProviderCode.valueOf(provider), "004", token), Instant.now()));
    }
    private static String identity(String token) { return AccountIdentity.of(ProviderCode.SSAFY_FINANCE, "004", token); }
    private void proof(String set) { jdbc.update("UPDATE financial.account_verification SET " + set + " WHERE business_id=?", BUSINESS); }
    private void source(String set) { jdbc.update("UPDATE financial.data_source SET " + set + " WHERE data_source_id=?", source); }
    private void assertUnverified() {
        assertThat(jdbc.queryForObject("SELECT verification_status FROM financial.financial_account WHERE data_source_id=?", String.class, source)).isEqualTo("UNVERIFIED");
        assertThat(jdbc.queryForObject("SELECT activated_at FROM financial.financial_account WHERE data_source_id=?", Instant.class, source)).isNull();
    }
}

package com.ssafy.apseogage.financial.sync.infrastructure;

import com.ssafy.apseogage.financial.datasource.infrastructure.FinancialAccountEntity;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * 수집 결과를 {@code financial_account} 에 반영한다. <b>워커 전용이다.</b>
 *
 * <p>분리 근거는 {@link DataSourceCollectionRepository} 와 같다 — BE-003 의
 * {@code FinancialAccountRepository} 는 DS-06·DS-08 의 사용자 요청 경로이고,
 * 여기는 백그라운드 갱신이라 경합 조건과 실패 처리가 다르다.
 *
 * <h2>{@code last_synced_at} 이 WHERE 에 있는 이유</h2>
 * lease 가 만료돼 복구된 뒤 <b>죽은 줄 알았던 이전 워커가 살아 돌아올 수 있다.</b>
 * {@code sync_job} 쪽은 {@code (worker_id, attempt_no)} 로 그 쓰기를 거부하지만,
 * 잔액은 그 검사 밖이다. {@code last_synced_at} 단조 증가 조건이 그 자리를 대신한다 —
 * 더 최근에 갱신된 잔액을 옛 조회 결과로 덮지 않는다.
 *
 * <p>잔액은 <b>시점 값</b>이라 이 보호가 특히 중요하다. 거래는 유니크가 중복을 막지만
 * 잔액은 그냥 덮어써지고, 틀린 잔액은 Twin 입력으로 들어가 그 위의 분석을 전부 흔든다.
 */
public interface FinancialAccountCollectionRepository
		extends Repository<FinancialAccountEntity, Long> {

	/**
	 * 제공자 목록에 있는데 우리에게 없는 계좌를 만든다.
	 *
	 * <h2>왜 수집이 계좌를 만드는가</h2>
	 * DS-02 는 만들지 않는다 — {@code DataSourceController} javadoc 이 "이 시점에는
	 * {@code financial_account} 행이 없다. 계좌 상세는 수집({@code SYNC-01})이 채운다" 로
	 * 넘겼다. 그래서 이 메서드가 없으면 <b>수집이 영원히 0건이다</b> — 워커가 순회할 행이
	 * 만들어지지 않는다.
	 *
	 * <h2>왜 native 인가</h2>
	 * JPQL 에 INSERT 가 없고, {@code FinancialAccountEntity} 는 BE-003 소유라 거기에
	 * 팩터리를 더하면 소유 경계를 넘는다. BE-007 의 {@code JdbcPosImportRepository} 가
	 * {@code source_record} 에 같은 방식을 쓴다.
	 *
	 * <h2>{@code DO NOTHING} 이지 {@code DO UPDATE} 가 아니다</h2>
	 * 이 메서드는 <b>행을 만들기만 한다.</b> 잔액 갱신은 {@link #recordBalance} 가 따로 하고,
	 * 거기에 {@code last_synced_at} 단조 증가 조건이 있다. 여기서 같이 갱신하면 그 보호를
	 * 두 곳에 두게 되고, 한쪽만 고쳤을 때 늦게 끝난 Job 이 옛 잔액으로 덮어쓴다.
	 *
	 * <p>{@code last_synced_at} 을 {@code NULL} 로 넣는 이유도 그것이다 — 곧이어 도는
	 * {@code recordBalance} 의 단조 조건({@code IS NULL OR <})을 통과시켜 그쪽이 시각을 찍게 한다.
	 *
	 * <h2>건드리지 않는 것</h2>
	 * <ul>
	 *   <li><b>계좌번호 원문</b> — 애초에 파라미터로 받지 않는다. 식별은
	 *       {@code external_account_id}(HMAC 토큰)로 하고 표시는 마스킹 값으로 한다 (NFR-006)</li>
	 *   <li>{@code verification_status} — 목록만으로는 {@code UNVERIFIED} 로 만든다.
	 *       소유 확인은 DS-07·DS-08 의 일이고, 제공자 목록에 있다는 것이 소유 확인은 아니다
	 *       (FR-DATA-024). 이미 소비된 소유 확인의 반영은 {@link #activateFromConsumedOwnership} 에서 별도로 검증한다.</li>
	 *   <li>{@code is_primary} — 언제나 {@code false}. {@code financial_account_primary_uq} 가
	 *       사업장당 하나만 허용하는데, 소스마다 "첫 계좌" 를 주거래로 찍으면 두 번째 소스에서
	 *       제약 위반이 난다. 주거래 지정은 사용자·다른 경로의 일이다</li>
	 *   <li>{@code account_alias} — 사용자가 붙이는 이름이다. 수집이 덮지 않는다</li>
	 * </ul>
	 *
	 * @param externalAccountId {@code AccountTokens} 가 만든 결정적 토큰. 계좌번호가 아니다
	 * @param openedAt 제공자가 준 계좌 개설일 (BE-005 · V20). 주지 않으면 {@code null} 이고
	 *     그 소스는 {@code NO_SOURCE_DATA} gap 을 내지 않는다 — 없는 근거로 사유를 붙이지 않는다
	 * @return 1 이면 새로 만들었고, <b>0 은 이미 있다는 뜻으로 정상이다</b>
	 */
	@Modifying(clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			INSERT INTO financial.financial_account
			  (business_id, data_source_id, store_id, external_account_id, bank_code, bank_name,
			   account_number_masked, account_type, current_balance, is_primary,
			   verification_status, opened_at, last_synced_at, created_at, updated_at)
			VALUES (:businessId, :dataSourceId, :storeId, :externalAccountId, :bankCode, :bankName,
			        :accountNumberMasked, :accountType, :currentBalance, false,
			        'UNVERIFIED', :openedAt, NULL, :now, :now)
			ON CONFLICT (data_source_id, external_account_id) DO NOTHING
			""")
	int insertMissing(@Param("businessId") long businessId,
			@Param("dataSourceId") long dataSourceId, @Param("storeId") Long storeId,
			@Param("externalAccountId") String externalAccountId,
			@Param("bankCode") String bankCode, @Param("bankName") String bankName,
			@Param("accountNumberMasked") String accountNumberMasked,
			@Param("accountType") String accountType, @Param("currentBalance") long currentBalance,
			@Param("openedAt") LocalDate openedAt,
			@Param("now") Instant now);

	/**
	 * DS-08 확인을 DS-02/04에서 정상 소비한 REAL SSAFY 또는 명시적 카페 Seed(2.0.0/2.1.0/2.1.YYYYMMDD/2.2.YYYYMMDD) 계좌를 활성화한다.
	 * 목록 수집 자체는 소유 증거가 아니다. 신규/기존 UNVERIFIED 행 모두 같은 조건을 따른다.
	 * 증거·소스·현재 provider binding을 잠가 확인~반영 사이 재연결/identity 교체를 직렬화한다.
	 * expires_at은 연결 소비 시한이므로 현재 시각이 아닌 used_at을 비교한다.
	 */
	@Modifying(clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			WITH ownership AS (
			  SELECT v.verified_at
			    FROM financial.account_verification v
			    JOIN financial.data_source s ON s.data_source_id=v.data_source_id AND s.business_id=v.business_id
			    JOIN financial.provider_business_identity b ON b.business_id=s.business_id
			   WHERE s.business_id=:businessId AND s.data_source_id=:dataSourceId
			     AND s.source_type='BANK_ACCOUNT' AND s.is_mock=false
			     AND s.connection_status IN ('CONNECTED','PARTIAL','FAILED','CONNECTING')
			     AND s.provider='SSAFY_FINANCE' AND s.provider=:provider
			     AND s.credential_ref='ssafy-business:' || b.business_public_id
			     AND v.provider=s.provider AND v.adapter_mode='REAL'
			     AND v.verification_status='VERIFIED' AND v.verified_at IS NOT NULL
			     AND v.used_at IS NOT NULL AND v.used_at < v.expires_at
			     AND v.requested_at >= b.created_at AND v.verified_at <= v.used_at
			     AND v.account_identity_hash=:accountIdentityHash
			     AND v.bank_code IS NOT DISTINCT FROM :bankCode
			   FOR SHARE OF s, v, b
			), seed_ownership AS (
			  SELECT v.verified_at
			    FROM financial.account_verification v
			    JOIN financial.data_source s ON s.data_source_id=v.data_source_id AND s.business_id=v.business_id
			   WHERE s.business_id=:businessId AND s.data_source_id=:dataSourceId
			     AND s.source_type='BANK_ACCOUNT' AND s.is_mock=true
			     AND s.connection_status IN ('CONNECTED','PARTIAL','FAILED','CONNECTING')
			     AND s.provider='MOCK' AND s.provider=:provider
			     AND (s.seed_version IN ('2.0.0','2.1.0') OR s.seed_version ~ '^2[.][12][.][0-9]{8}$') AND s.credential_ref IS NULL
			     AND v.provider=s.provider AND v.adapter_mode='MOCK'
			     AND v.verification_status='VERIFIED' AND v.verified_at IS NOT NULL
			     AND v.used_at IS NOT NULL AND v.used_at < v.expires_at AND v.verified_at <= v.used_at
			     AND v.account_identity_hash=:accountIdentityHash
			     AND v.bank_code IS NOT DISTINCT FROM :bankCode
			   FOR SHARE OF s, v
			)
			UPDATE financial.financial_account a
			   SET verification_status='VERIFIED', activated_at=COALESCE(a.activated_at,:now), updated_at=:now
			 WHERE a.business_id=:businessId AND a.data_source_id=:dataSourceId
			   AND a.external_account_id=:externalAccountId
			   AND a.bank_code IS NOT DISTINCT FROM :bankCode
			   AND a.verification_status='UNVERIFIED'
			   AND (EXISTS (SELECT 1 FROM ownership) OR EXISTS (SELECT 1 FROM seed_ownership))
			""")
	int activateFromConsumedOwnership(@Param("businessId") long businessId,
			@Param("dataSourceId") long dataSourceId, @Param("externalAccountId") String externalAccountId,
			@Param("bankCode") String bankCode, @Param("provider") String provider,
			@Param("accountIdentityHash") String accountIdentityHash, @Param("now") Instant now);

	/**
	 * 개설일이 비어 있는 계좌를 채운다 (BE-005 · V20 · OI-029).
	 *
	 * <h2>왜 따로 있는가</h2>
	 * {@link #insertMissing} 은 새 행만 만든다 ({@code DO NOTHING}). V20 이전에 만들어진
	 * 계좌는 그 경로로 영영 오지 않으므로, 그 행들의 {@code opened_at} 은 이 메서드가 아니면
	 * 계속 {@code NULL} 이고 {@code NO_SOURCE_DATA} gap 도 계속 나오지 않는다.
	 *
	 * <h2>{@code IS NULL} 인 행에만 쓴다 — 덮어쓰지 않는다</h2>
	 * 개설일은 바뀌지 않는 값이다. 제공자가 다른 값을 주기 시작했다면 그것은 갱신할 사실이
	 * 아니라 조사할 사건이고, 조용히 덮으면 그 사건이 보이지 않는다.
	 *
	 * <p>{@code recordBalance} 와 달리 단조 증가 조건이 필요 없는 이유도 같다 — 늦게 도착한
	 * 옛 조회가 덮을 값이 애초에 없다.
	 *
	 * <p>{@code businessId} 가 조건절에 있다. 파라미터로만 받고 WHERE 에 넣지 않으면
	 * 격리가 호출자의 규율에 달린다 (NFR-007).
	 *
	 * @return 갱신 건수. <b>{@code 0} 은 정상이다</b> — 이미 채워져 있거나 타 사업장 계좌다
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE FinancialAccountEntity a
			   SET a.openedAt = :openedAt,
			       a.updatedAt = :now
			 WHERE a.financialAccountId = :financialAccountId
			   AND a.businessId = :businessId
			   AND a.openedAt IS NULL
			""")
	int recordOpenedAt(@Param("businessId") long businessId,
			@Param("financialAccountId") long financialAccountId,
			@Param("openedAt") LocalDate openedAt, @Param("now") Instant now);

	/**
	 * 현재 잔액과 수집 시각을 반영한다.
	 *
	 * <p>{@code current_balance} 는 원 단위 정수다 (금액 규약).
	 *
	 * @param syncedAt 이 잔액을 <b>조회한</b> 시각. 반영한 시각이 아니다 — 늦게 도착한
	 *     옛 조회를 거르려면 값의 나이가 기준이어야 한다
	 * @return 1 이면 반영됨. <b>0 은 정상이다</b> — 더 최근 값이 이미 기록됐거나
	 *     타 사업장 계좌다. 호출자는 로그만 남기고 Job 을 실패시키지 않는다
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE FinancialAccountEntity a
			   SET a.currentBalance = :balance,
			       a.lastSyncedAt = :syncedAt,
			       a.updatedAt = :now
			 WHERE a.financialAccountId = :financialAccountId
			   AND a.businessId = :businessId
			   AND (a.lastSyncedAt IS NULL OR a.lastSyncedAt < :syncedAt)
			""")
	int recordBalance(@Param("businessId") long businessId,
			@Param("financialAccountId") long financialAccountId, @Param("balance") long balance,
			@Param("syncedAt") Instant syncedAt, @Param("now") Instant now);
}

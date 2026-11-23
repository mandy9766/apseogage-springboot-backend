package com.ssafy.apseogage.financial.sync.infrastructure;

import com.ssafy.apseogage.financial.datasource.infrastructure.LoanAccountEntity;
import java.math.BigDecimal;
import java.time.Instant;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * 수집 결과를 {@code loan_account} 에 반영한다. <b>워커 전용이다</b> (BE-006 · FR-DATA-020).
 *
 * <p>분리 근거는 {@link FinancialAccountCollectionRepository} 와 같다 — BE-003 의
 * {@code LoanAccountRepository} 는 DS-01·DS-03·DS-04 의 <b>조회 전용</b>이고
 * (거기에는 {@code findAll...} 둘뿐이다), 여기는 백그라운드 갱신이라 경합 조건이 다르다.
 *
 * <h2>{@code DO UPDATE} 다 — 계좌 쪽과 갈린다</h2>
 * {@code financial_account} 는 {@code insertMissing}(DO NOTHING)과 {@code recordBalance} 를
 * 나눴다. 그쪽은 <b>사용자가 소유하는 값</b>(별칭·주거래·소유 확인 상태)이 같은 행에 섞여
 * 있어 수집이 덮으면 안 되기 때문이다.
 *
 * <p>{@code loan_account} 에는 그런 값이 없다. 전 컬럼이 제공자에게서 온다. 그래서 한
 * 문장으로 upsert 하고, 늦게 도착한 옛 조회를 거르는 보호는 계좌 잔액과 같은 방식으로
 * {@code last_synced_at} 단조 증가 조건이 맡는다.
 *
 * <h2>왜 native 인가</h2>
 * JPQL 에 INSERT 가 없고 {@link LoanAccountEntity} 는 BE-003 소유라 컬럼을 일부만 매핑한다
 * (그쪽 javadoc: "필요 없는 컬럼까지 매핑하면 BE-006 이 그 필드의 의미를 정할 때 이미 굳어
 * 있는 매핑과 싸우게 된다"). 매핑을 넓히지 않고 native 로 쓴다 —
 * {@code FinancialAccountCollectionRepository.insertMissing} 과 같은 선택이다.
 *
 * <h2>지어내지 않는 값</h2>
 * {@code rate_type}·{@code remaining_months}·{@code prepayment_fee_rate} 는 SET 절에 없다.
 * {@code NormalizedLoanAccount} 에 그 필드가 아예 없어 제공자가 주지 않는다 — NULL 로 둔다.
 * 0 이나 추정으로 채우면 부채 계산이 근거 없는 값 위에 서게 된다 (BR-031 의 취지).
 */
public interface LoanAccountCollectionRepository extends Repository<LoanAccountEntity, Long> {

	/** Serialize whole-list publication, including empty lists and previously unseen stale IDs. */
	@Modifying(clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			UPDATE financial.data_source
			   SET loan_snapshot_fetched_at = :fetchedAt
			 WHERE business_id = :businessId AND data_source_id = :dataSourceId
			   AND source_type = 'LOAN' AND connection_status <> 'DISCONNECTED'
			   AND (loan_snapshot_fetched_at IS NULL OR loan_snapshot_fetched_at < :fetchedAt)
			""")
	int claimSnapshot(@Param("businessId") long businessId, @Param("dataSourceId") long dataSourceId,
			@Param("fetchedAt") Instant fetchedAt);

	/** Preserve historical values and identifiers while excluding absent loans from current totals. */
	@Modifying(clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			UPDATE financial.loan_account SET is_current = false, updated_at = :now
			 WHERE business_id = :businessId AND data_source_id = :dataSourceId AND is_current
			   AND (last_synced_at IS NULL OR last_synced_at < :fetchedAt)
			""")
	int deactivateMissing(@Param("businessId") long businessId, @Param("dataSourceId") long dataSourceId,
			@Param("fetchedAt") Instant fetchedAt, @Param("now") Instant now);

	/**
	 * 부채 계정 한 건을 넣거나 갱신한다.
	 *
	 * <p>충돌 대상은 <b>V1 의 {@code loan_account_external_loan_uq}</b>
	 * ({@code UNIQUE (data_source_id, external_loan_id)}) 다. BE-006 이 만든 것이 아니라
	 * 원래 있던 제약이고, {@code financial_account_external_account_uq} 와 같은 축이다.
	 *
	 * <p>{@code external_loan_id} 가 NULL 인 행은 이 제약에 걸리지 않아 재수집마다 늘어난다.
	 * PostgreSQL 이 NULL 을 서로 다른 값으로 보기 때문이고, 부분 유니크로 바꿔도 같다.
	 * 현재 두 어댑터가 다 값을 채워 드러나지 않는다 (OI-061).
	 *
	 * <p>{@code WHERE loan_account.last_synced_at IS NULL OR ... < :syncedAt} 이 갱신 쪽에
	 * 붙는다. lease 가 만료돼 복구된 뒤 이전 워커가 살아 돌아와도 더 최근 값을 옛 조회로
	 * 덮지 않는다. 잔액과 마찬가지로 <b>시점 값</b>이라 이 보호가 필요하다.
	 *
	 * <p>{@code store_id} 는 <b>NULL(사업자 공용)이 임의 기본값이다.</b> 대출의 매장 귀속을
	 * 정한 문서가 없고 DS-02 가 {@code LOAN} 연결에서 매장을 받지 않는다. 같은 스키마의
	 * {@code financial_account}·{@code data_source} 가 NULL 을 정상 상태로 두는 것과 맞춘다.
	 *
	 * @param syncedAt 이 정보를 <b>조회한</b> 시각. 반영한 시각이 아니다
	 * @return 1 이면 넣거나 갱신했다. <b>0 은 정상이다</b> — 더 최근 값이 이미 있다는 뜻이고
	 *     호출자는 로그만 남기고 Job 을 실패시키지 않는다
	 */
	@Modifying(clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			INSERT INTO financial.loan_account
			  (business_id, data_source_id, store_id, external_loan_id, product_name,
			   outstanding_balance, interest_rate, repayment_amount, repayment_day,
			   next_repayment_at, repayment_type, maturity_at, last_synced_at,
			   created_at, updated_at)
			VALUES (:businessId, :dataSourceId, NULL, :externalLoanId, :productName,
			        :outstandingBalance, :interestRate, :repaymentAmount, :repaymentDay,
			        :nextRepaymentAt, :repaymentType, :maturityAt, :syncedAt,
			        :now, :now)
			ON CONFLICT (data_source_id, external_loan_id) DO UPDATE SET
			    product_name        = EXCLUDED.product_name,
			    outstanding_balance = EXCLUDED.outstanding_balance,
			    interest_rate       = EXCLUDED.interest_rate,
			    repayment_amount    = EXCLUDED.repayment_amount,
			    repayment_day       = EXCLUDED.repayment_day,
			    next_repayment_at   = EXCLUDED.next_repayment_at,
			    repayment_type      = EXCLUDED.repayment_type,
			    maturity_at         = EXCLUDED.maturity_at,
			    is_current          = true,
			    last_synced_at      = EXCLUDED.last_synced_at,
			    updated_at          = EXCLUDED.updated_at
			  WHERE loan_account.last_synced_at IS NULL
			     OR loan_account.last_synced_at < EXCLUDED.last_synced_at
			""")
	int upsert(@Param("businessId") long businessId, @Param("dataSourceId") long dataSourceId,
			@Param("externalLoanId") String externalLoanId,
			@Param("productName") String productName,
			@Param("outstandingBalance") long outstandingBalance,
			@Param("interestRate") BigDecimal interestRate,
			@Param("repaymentAmount") Long repaymentAmount,
			@Param("repaymentDay") Integer repaymentDay,
			@Param("nextRepaymentAt") Instant nextRepaymentAt,
			@Param("repaymentType") String repaymentType,
			@Param("maturityAt") Instant maturityAt,
			@Param("syncedAt") Instant syncedAt, @Param("now") Instant now);
}

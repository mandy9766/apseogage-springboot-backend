package com.ssafy.apseogage.financial.datasource.infrastructure;

import java.util.List;
import org.springframework.data.repository.Repository;

/**
 * {@code financial_account} 조회.
 *
 * <p>DS-01 은 사업장의 계좌를 <b>한 번에</b> 받아 {@code dataSourceId} 로 묶는다.
 * 소스마다 계좌를 찾아오면 소스 수만큼 쿼리가 늘어난다.
 */
public interface FinancialAccountRepository extends Repository<FinancialAccountEntity, Long> {

	/** DS-01 — 사업장 전체 계좌. 호출자가 {@code dataSourceId} 로 묶는다. */
	List<FinancialAccountEntity> findAllByBusinessId(long businessId);

	/** DS-03 — 소스 하나의 계좌. 계좌 소스는 1행이지만 리스트로 받아 위반을 감지한다. */
	List<FinancialAccountEntity> findAllByBusinessIdAndDataSourceId(long businessId, long dataSourceId);
}

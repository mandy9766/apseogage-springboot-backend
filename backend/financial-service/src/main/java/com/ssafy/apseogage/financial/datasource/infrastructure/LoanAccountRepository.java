package com.ssafy.apseogage.financial.datasource.infrastructure;

import java.util.List;
import org.springframework.data.repository.Repository;

/** {@code loan_account} 조회. DS-01 은 사업장 전체를 한 번에 받는다. */
public interface LoanAccountRepository extends Repository<LoanAccountEntity, Long> {

	List<LoanAccountEntity> findAllByBusinessId(long businessId);

	List<LoanAccountEntity> findAllByBusinessIdAndDataSourceId(long businessId, long dataSourceId);
}

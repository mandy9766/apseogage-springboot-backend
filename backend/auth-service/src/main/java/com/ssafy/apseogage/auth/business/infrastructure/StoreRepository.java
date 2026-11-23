package com.ssafy.apseogage.auth.business.infrastructure;

import com.ssafy.apseogage.auth.business.domain.Business;
import com.ssafy.apseogage.auth.business.domain.Store;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StoreRepository extends JpaRepository<Store, Long> {

	boolean existsByBusiness(Business business);
	List<Store> findByBusinessOrderByPrimaryDescStoreIdAsc(Business business);

	/** BIZ-04 의 {@code primaryStoreId}. 매장 미등록이면 비어 있다. */
	Optional<Store> findByBusinessAndPrimaryIsTrue(Business business);

	/** AUTH-I01 의 {@code storeIds}. */
	List<Store> findByBusinessIn(List<Business> businesses);
}

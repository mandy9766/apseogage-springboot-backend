package com.ssafy.apseogage.simulation.ai.explanation.application;

import com.ssafy.apseogage.simulation.ai.explanation.domain.ResultFacts;
import java.util.Optional;

/**
 * 저장된 결과에서 확정 사실을 읽는다.
 *
 * <p><b>범위를 인자로 받는 이유.</b> 조회 조건에 사업장·매장을 넣어 남의 결과가
 * 애초에 결과 집합에 들어오지 않게 한다. 조회한 뒤 비교하는 방식은 비교를 빠뜨릴 수
 * 있고, 빠뜨리면 남의 데이터가 나간다 ({@code NFR-007}).
 *
 * <p>포트로 분리해 서비스가 SQL 없이 테스트된다 — 조립·폐기 판정은 DB 없이 검증할 수
 * 있어야 한다.
 */
public interface ResultFactsPort {

	/**
	 * @return 없거나 다른 사업장의 것이면 {@link Optional#empty()}.
	 *         호출자가 {@code RESULT_NOT_FOUND} 로 바꾼다 — {@code 403} 이 아니다
	 */
	Optional<ResultFacts> find(long businessId, long storeId, String resultPublicId);
}

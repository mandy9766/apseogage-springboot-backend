package com.ssafy.apseogage.simulation.ai.cardrecommendation.application;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationBasis;
import java.util.List;
import java.util.Optional;

/**
 * 요청한 Twin 버전이 이 매장의 접근 가능한 버전인지 확인하고 관찰 라벨을 함께 꺼낸다.
 *
 * <p><b>확인과 사실 추출을 한 번의 조회로 묶는다.</b> 나눠 부르면 두 응답 사이에 Twin 이
 * 갱신돼 "확인한 버전" 과 "사실을 뽑은 버전" 이 달라질 수 있고, 그러면 {@code context} 가
 * 가리키는 시점과 추천 근거가 어긋난다. {@code FIN-I01} 한 번이면 둘 다 나온다.
 *
 * <p><b>숫자를 돌려주지 않는다.</b> {@link Snapshot#facts()} 는 {@code HAS_SETTLEMENT_FLOW}
 * 같은 <b>집합</b>이다. 금액·건수·날짜를 돌려주면 그것이 프롬프트로 흘러가고, 프롬프트에
 * 숫자를 넣지 않는 것이 이 기능의 전제다 (Spec 설계 1·2).
 *
 * <p><b>구현체가 없으면 서비스는 AI 를 부르지 않는다.</b> {@code UNAVAILABLE} 로 응답하고
 * {@code context} 를 {@code null} 로 둔다 (Spec 설계 9). 검증되지 않은 {@code twinVersion}
 * 으로 만든 추천은 "권한이 확인된 매장 맥락"({@code FR-SCN-029})이라는 전제를 깨고,
 * {@code context} 가 근거 없는 시점을 가리키게 된다.
 *
 * <p>2026-09-17 에 {@code RestRecommendationTwinClient} 로 결선했다. Financial 설정이 비어
 * 있으면 빈 자리가 유지되므로 위 미연동 경로는 여전히 살아 있다.
 */
public interface TwinBasisPort {

	/**
	 * Gateway 가 검증해 넘긴 내부 ID.
	 *
	 * <p>임의 사용자로 대체하지 않는다 — {@code FIN-I01} 은 요청자 기준으로 권한을 보고,
	 * 여기서 아무 값이나 채우면 남의 매장 Twin 을 읽을 수 있다.
	 */
	record Scope(long userId, long businessId, long storeId) {
	}

	/**
	 * 확인된 근거 시점과 그 버전에서 뽑은 관찰 사실.
	 *
	 * <p>{@code basis} 가 {@code null} 인 경우가 있다 — Twin 은 있지만 아직 쓸 수 없는
	 * 상태다. 그때는 근거 시점을 지어내지 않고 {@code UNAVAILABLE} 로 간다.
	 */
	record Snapshot(RecommendationBasis basis, List<String> facts) {

		public Snapshot {
			facts = List.copyOf(facts);
		}
	}

	/**
	 * 한 번 조회한다.
	 *
	 * @return 비어 있으면 <b>이 매장의 버전이 아니다</b> — 없는 버전이거나 남의 범위이고,
	 *         둘을 구분해 알려주지 않는다 ({@code 404})
	 * @throws com.ssafy.apseogage.simulation.common.error.BusinessException
	 *         {@code SERVICE_UNAVAILABLE} — 상류 연결·형식 실패. {@code UNAUTHORIZED} —
	 *         범위가 비었다 (fail-closed)
	 */
	Optional<Snapshot> fetch(Scope scope, int twinVersion);
}

package com.ssafy.apseogage.financial.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code scopeToken} 이 무엇을 잡고 무엇을 잡지 않는지 (Spec §핵심 설계 3).
 *
 * <p>순수 함수라 DB 없이 검증한다. 여기서 잡히지 않는 변경은 {@code TX-02} 에서도 잡히지
 * 않는다 — 사용자가 보지 못한 거래가 바뀐다는 뜻이다.
 */
class ScopeTokenTest {

	private static final long STORE = 42L;
	private static final String CONDITION = "counterparty=A,direction=OUT";

	private static ScopeToken.Member member(String publicId, long version) {
		return new ScopeToken.Member(publicId, version, "OUT", "A", "2026-09-05T09:00:00+09:00");
	}

	private static String tokenOf(List<ScopeToken.Member> members) {
		return ScopeToken.of(ApplyScope.SAME_MERCHANT, STORE, CONDITION, members);
	}

	@Test
	@DisplayName("같은 집합은 같은 토큰이다")
	void sameSetSameToken() {
		List<ScopeToken.Member> set = List.of(member("cfe_A", 0), member("cfe_B", 0));

		assertThat(tokenOf(set)).isEqualTo(tokenOf(List.copyOf(set)));
	}

	@Test
	@DisplayName("순서가 달라도 같은 토큰이다 — DB 가 돌려주는 순서에 기대지 않는다")
	void orderDoesNotMatter() {
		assertThat(tokenOf(List.of(member("cfe_A", 0), member("cfe_B", 0))))
				.isEqualTo(tokenOf(List.of(member("cfe_B", 0), member("cfe_A", 0))));
	}

	@Test
	@DisplayName("대상이 늘면 달라진다")
	void detectsAddedTarget() {
		assertThat(tokenOf(List.of(member("cfe_A", 0))))
				.isNotEqualTo(tokenOf(List.of(member("cfe_A", 0), member("cfe_B", 0))));
	}

	@Test
	@DisplayName("대상이 줄면 달라진다")
	void detectsRemovedTarget() {
		assertThat(tokenOf(List.of(member("cfe_A", 0), member("cfe_B", 0))))
				.isNotEqualTo(tokenOf(List.of(member("cfe_A", 0))));
	}

	@Test
	@DisplayName("건수가 같아도 대상이 교체되면 달라진다 — 건수 검증이 놓치던 사례")
	void detectsSwappedTargetAtSameCount() {
		List<ScopeToken.Member> before = List.of(member("cfe_A", 0), member("cfe_B", 0));
		List<ScopeToken.Member> after = List.of(member("cfe_A", 0), member("cfe_C", 0));

		assertThat(before).hasSameSizeAs(after);
		assertThat(tokenOf(before)).isNotEqualTo(tokenOf(after));
	}

	@Test
	@DisplayName("대상은 같고 다른 사용자가 분류를 고쳐도 달라진다 — 건수 검증이 놓치던 사례")
	void detectsConcurrentEditAtSameSet() {
		assertThat(tokenOf(List.of(member("cfe_A", 0), member("cfe_B", 0))))
				.isNotEqualTo(tokenOf(List.of(member("cfe_A", 1), member("cfe_B", 0))));
	}

	@Test
	@DisplayName("조건 필드가 바뀌면 달라진다 — 원천 소유라 버전이 오르지 않는다")
	void detectsConditionFieldChange() {
		String base = tokenOf(List.of(member("cfe_A", 0)));

		assertThat(tokenOf(List.of(new ScopeToken.Member(
				"cfe_A", 0, "IN", "A", "2026-09-05T09:00:00+09:00"))))
				.as("방향")
				.isNotEqualTo(base);
		assertThat(tokenOf(List.of(new ScopeToken.Member(
				"cfe_A", 0, "OUT", "B", "2026-09-05T09:00:00+09:00"))))
				.as("거래처")
				.isNotEqualTo(base);
		assertThat(tokenOf(List.of(new ScopeToken.Member(
				"cfe_A", 0, "OUT", "A", "2026-09-06T09:00:00+09:00"))))
				.as("거래일 — 기간 조건이자 사용자의 판단 근거다")
				.isNotEqualTo(base);
	}

	@Test
	@DisplayName("범위·매장·조건이 다르면 달라진다")
	void detectsScopeChange() {
		List<ScopeToken.Member> set = List.of(member("cfe_A", 0));

		assertThat(ScopeToken.of(ApplyScope.THIS_ONLY, STORE, CONDITION, set))
				.isNotEqualTo(ScopeToken.of(ApplyScope.SAME_MERCHANT, STORE, CONDITION, set));
		assertThat(ScopeToken.of(ApplyScope.SAME_MERCHANT, 43L, CONDITION, set))
				.as("다른 매장의 같은 집합이 같은 토큰이 되면 매장 경계가 샌다")
				.isNotEqualTo(ScopeToken.of(ApplyScope.SAME_MERCHANT, STORE, CONDITION, set));
	}

	@Test
	@DisplayName("구분자를 넣어 필드 경계가 섞이지 않는다")
	void fieldsDoNotRunTogether() {
		// 구분자가 없으면 ("AB", 0) 과 ("A", "B0") 같은 조합이 같은 문자열이 된다.
		assertThat(tokenOf(List.of(new ScopeToken.Member("cfe_AB", 0, "OUT", "A", "t"))))
				.isNotEqualTo(tokenOf(List.of(new ScopeToken.Member("cfe_A", 0, "OUT", "B0", "t"))));
	}

	@Test
	@DisplayName("빈 집합도 토큰을 만든다 — 대상이 0건인 것도 확인된 상태다")
	void emptySetHasToken() {
		assertThat(tokenOf(List.of())).isNotBlank();
		assertThat(tokenOf(List.of())).isNotEqualTo(tokenOf(List.of(member("cfe_A", 0))));
	}

	@Test
	@DisplayName("null 토큰은 일치하지 않는다")
	void nullNeverMatches() {
		assertThat(ScopeToken.matches(null, "x")).isFalse();
		assertThat(ScopeToken.matches("x", null)).isFalse();
		assertThat(ScopeToken.matches("x", "x")).isTrue();
	}
}

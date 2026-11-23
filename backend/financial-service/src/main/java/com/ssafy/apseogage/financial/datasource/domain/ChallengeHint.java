package com.ssafy.apseogage.financial.datasource.domain;

import com.ssafy.apseogage.financial.integration.domain.OwnershipAuthText;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import java.util.Objects;

/**
 * DS-07 {@code challengeHint} — "사용자가 다음에 할 일".
 *
 * <h2>계약 예시의 자릿수가 틀렸다</h2>
 * {@code ds.md} DS-07 의 예시는 "인증 코드 <b>3자리</b>" 지만 SSAFY 는 <b>4자리</b>를
 * {@code "{authText} {code}"} 형식으로 거래내역에 적는다
 * ({@code capability-matrix.md} §2.9.1, 실호출로 확인).
 *
 * <p><b>예시를 따르지 않고 사실을 쓴다.</b> 3자리라고 안내하면 사용자가 4자리 중 3자리만
 * 입력하고 틀린다 — 그리고 그 오입력이 {@code attempt_count} 를 소모한다. 계약의 예시는
 * 형식을 보여주는 자리이고 값의 정본이 아니다.
 *
 * <h2>표시명을 문구에 넣는다</h2>
 * 응답 본문에 {@code authText} 를 따로 담는 필드가 계약에 없다. 그런데 그 이름을 모르면
 * 사용자가 거래내역에서 <b>어느 1원 입금인지 못 찾는다</b> — 특히 소유 확인을 두 번
 * 시도했을 때 그렇다. 그래서 문구 안에 넣는다.
 *
 * <p><b>인증값 자체는 절대 들어가지 않는다.</b> 우리는 그 값을 알지도 못한다 —
 * 제공자가 만들어 사용자 거래내역에만 적는다. 알면 소유 확인의 의미가 사라진다.
 */
public final class ChallengeHint {

	private ChallengeHint() {
	}

	/**
	 * @param provider 인증코드 자릿수가 제공자마다 다르다
	 * @param authText 거래내역에 찍히는 표시명
	 */
	public static String of(ProviderCode provider, OwnershipAuthText authText) {
		Objects.requireNonNull(authText, "authText");
		return "거래내역에서 '%s' 이름으로 입금된 1원을 찾아, 이름 뒤에 적힌 숫자 %d자리를 입력해 주세요."
				.formatted(authText.value(), codeDigits(provider));
	}

	/**
	 * 인증코드 자릿수.
	 *
	 * <p>{@code switch} 를 <b>식</b>으로 쓰고 {@code default} 를 두지 않았다.
	 * {@link ProviderCode} 에 값이 추가되면 <b>여기서 컴파일이 깨진다</b> — 새 제공자의
	 * 자릿수를 확인하지 않은 채 지나갈 수 없다. {@code default} 를 두면 그 순간 모든 새
	 * 제공자가 조용히 4자리로 안내된다.
	 */
	static int codeDigits(ProviderCode provider) {
		return switch (provider) {
			// 실호출 확인 (samples/ssafy-poc-findings.md §4).
			case SSAFY_FINANCE -> 4;
			// MockFinancialAccountAdapter.FIXED_AUTH_CODE 가 "1234" 다. real 과 같은
			// 자릿수로 맞춰 둔다 — 시연에서 화면 문구가 달라지면 그 자체가 버그로 보인다.
			case MOCK -> 4;
			// 1원 인증을 하지 않는 제공자다. 여기까지 오면 Adapter 선택이 틀린 것이므로
			// 문구를 지어내지 않고 터뜨린다.
			case TOSS_PLACE, CARD_SETTLEMENT_FILE, DELIVERY_SETTLEMENT_FILE ->
					throw new IllegalArgumentException(
							"%s 는 계좌 소유 확인을 지원하지 않는다".formatted(provider));
		};
	}
}

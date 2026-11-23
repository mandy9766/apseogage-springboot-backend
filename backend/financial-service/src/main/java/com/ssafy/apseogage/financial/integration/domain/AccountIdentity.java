package com.ssafy.apseogage.financial.integration.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Objects;

/**
 * {@code account_verification.account_identity_hash} — "같은 계좌인가" 판정용 fingerprint.
 *
 * <p>이 값으로 {@code DataSourceCreator.rejectDuplicateAccount} 가 중복 연결을 막고,
 * DS-06 이 목록에 {@code connected} 를 표시하며, DS-07 이 진행 중인 확인을 복원한다.
 * 규칙이 흔들리면 <b>정상 연결이 409 로 막히거나 중복 연결이 통과한다</b> — 둘 다 조용히.
 *
 * <h2>왜 계좌번호 원문이 아니라 {@code externalAccountId} 를 입력으로 쓰는가</h2>
 * 원문을 입력으로 쓰면 {@link AccountTokens} 가 필요하고, 그 객체는
 * {@code ACCOUNT_TOKEN_SECRET} 없이는 만들어지지 않는다. 그런데 그 비밀은
 * <b>real 금융 Adapter 에서만</b> 요구된다 — mock 환경과 테스트는 비워 두고 뜬다
 * ({@code AdapterSelectionConfig}). DS-07 은 mock 에서도 이 해시가 필요하므로,
 * 원문을 입력으로 삼으면 <b>둘 중 하나를 포기해야 한다</b>:
 * mock 기동을 깨거나, mock 전용 폴백 키를 두거나.
 *
 * <p>비밀을 필수로 올리고 {@code application.yml} 에 기본값을 주는 방법도 있었지만
 * 그러면 real 경로의 <b>"키가 없으면 기동 실패"</b> 가드가 무력해진다 —
 * 기본값이 채워진 것을 설정된 것으로 읽기 때문이다. BE-003 이 세운 안전장치라 건드리지 않는다.
 *
 * <h2>보안 수준이 낮아지지 않는 이유 — 키는 이미 입력 안에 있다</h2>
 * <pre>
 *   real: externalAccountId = HMAC_k(provider | 계좌번호)     ← AccountTokens
 *         identityHash      = SHA-256(provider | 은행 | 위 값)
 *   mock: externalAccountId = Seed 픽스처 토큰                 ← 보호할 실계좌가 없다
 * </pre>
 * HMAC 을 SHA-256 이 감싸는 형태라, real 에서 계좌번호를 되찾으려면 <b>여전히 키가
 * 필요하다.</b> 원문이 16자리 숫자라 전수 탐색이 가능하다는 것이 {@link AccountTokens} 가
 * 단순 해시를 쓰지 않은 이유인데, 여기 입력은 이미 Base64URL 32자 토큰이라 그 문제가 없다.
 *
 * <h2>DDL 주석과의 간격 — 알고 둔 것이다</h2>
 * {@code account_identity_hash} 컬럼 주석은 "정규화한 provider/은행/계좌 식별값의
 * <b>서버 HMAC</b>" 이라고 적는다. 이 구현은 바깥 한 겹이 SHA-256 이므로 글자 그대로는
 * 다르다. 그러나 <b>계좌 식별값이 이미 서버 HMAC</b> 이라 주석이 말하는 성질
 * — 원문 계좌번호가 아니고, 키 없이는 되돌릴 수 없다 — 은 그대로 성립한다.
 * 이 판단은 open-issues 에 기록돼 있다 (BE-004, 2026-09-11).
 *
 * <h2>은행 코드를 넣는 이유</h2>
 * <b>같은 계좌번호가 다른 은행에 있을 수 있다.</b> {@code provider} 는 연동 제공자이지
 * 금융기관이 아니라서, 한 제공자 아래 여러 은행이 들어온다. 은행 코드를 빼면 서로 다른 두
 * 은행의 같은 번호가 같은 해시가 되고, 중복 판정이 <b>남의 계좌를 이미 연결된 계좌로</b>
 * 보아 정상 연결을 409 로 막는다.
 */
public final class AccountIdentity {

	private static final String ALGORITHM = "SHA-256";

	/** {@link AccountTokens} 와 같은 길이를 쓴다. {@code VARCHAR(255)} 안에 넉넉히 들어간다. */
	private static final int LENGTH = 32;

	private AccountIdentity() {
	}

	/**
	 * @param bankCode 금융기관 코드. {@code null}·공백이면 빈 문자열로 정규화한다 —
	 *        제공자가 주지 않는 값을 임의로 만들지 않는다 (FR-DATA-006)
	 * @param externalAccountId {@code AccountRef.externalAccountId}. real 에서는
	 *        {@link AccountTokens#tokenOf} 의 결과이고 mock 에서는 Seed 토큰이다.
	 *        <b>계좌번호 원문을 여기 넣지 않는다</b> — 넣으면 위 보안 논증이 무너진다
	 */
	public static String of(ProviderCode provider, String bankCode, String externalAccountId) {
		Objects.requireNonNull(provider, "provider");
		if (externalAccountId == null || externalAccountId.isBlank()) {
			// 빈 값으로 해시를 만들면 서로 다른 계좌가 같은 fingerprint 를 갖는다.
			// 조용히 통과시키면 중복 판정이 무작위로 걸린다.
			throw new IllegalArgumentException(
					"externalAccountId 가 비어 있다 — 계좌 fingerprint 를 만들 수 없다");
		}
		String bank = bankCode == null ? "" : bankCode.trim();
		String material = provider.name() + '|' + bank + '|' + externalAccountId;

		try {
			byte[] digest = MessageDigest.getInstance(ALGORITHM)
					.digest(material.getBytes(StandardCharsets.UTF_8));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(digest).substring(0, LENGTH);
		}
		catch (NoSuchAlgorithmException e) {
			// SHA-256 은 JDK 표준이라 실제로는 일어나지 않는다. 조용히 넘기지 않는다.
			throw new IllegalStateException("계좌 fingerprint 생성 실패", e);
		}
	}
}

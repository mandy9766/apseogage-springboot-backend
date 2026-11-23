package com.ssafy.apseogage.financial.integration.domain;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 계좌번호 원문 → {@code external_account_id} 결정적 토큰.
 *
 * <p>DB 에 계좌번호를 그대로 넣을 수 없는데(NFR-006) {@code UNIQUE(data_source_id,
 * external_account_id)} 로 중복을 막아야 해서, "같은 계좌면 같은 값, 되돌릴 수는 없는" 값이
 * 필요하다.
 *
 * <p><b>단순 해시를 쓰지 않는다.</b> 계좌번호는 16자리 숫자라 전수 탐색이 가능해서
 * SHA-256 만으로는 DB 가 유출되면 원문이 복원된다. auth-service 가 CI 에 대해
 * {@code CI_HASH_SECRET} 로 Keyed Hash 를 쓰는 것(NFR-032)과 같은 이유·같은 방식이다.
 *
 * <p>키를 바꾸면 기존 토큰과 매칭되지 않아 계좌가 새로 생긴 것처럼 보인다.
 * 첫 배포 전에 정하고 이후 바꾸지 않는다 (open-issues OI-015).
 */
public final class AccountTokens {

	private static final String ALGORITHM = "HmacSHA256";
	/** Base64URL 43자 중 앞부분만 쓴다. {@code VARCHAR(255)} 를 낭비하지 않으면서 충돌 확률이 무시할 수준이다. */
	private static final int TOKEN_LENGTH = 32;

	private final byte[] key;

	public AccountTokens(String secret) {
		if (secret == null || secret.isBlank()) {
			throw new IllegalStateException(
					"ACCOUNT_TOKEN_SECRET 이 비어 있다. 계좌 토큰 없이는 계좌번호를 저장할 수 없다 (NFR-006)");
		}
		this.key = secret.getBytes(StandardCharsets.UTF_8);
	}

	/**
	 * <p>이 값을 입력으로 {@link AccountIdentity} 가 소유 확인 fingerprint 를 만든다.
	 * 그쪽이 키를 따로 갖지 않아도 되는 이유가 <b>여기서 이미 키가 들어갔기 때문</b>이다.
	 *
	 * @param provider 제공자마다 네임스페이스를 나눈다. 같은 번호가 다른 은행에 있을 수 있다
	 * @param accountNumber 원문. 이 메서드 밖으로 나가지 않는다
	 */
	public String tokenOf(ProviderCode provider, SecretText accountNumber) {
		String material = provider.name() + '|' + accountNumber.reveal();
		try {
			Mac mac = Mac.getInstance(ALGORITHM);
			mac.init(new SecretKeySpec(key, ALGORITHM));
			byte[] digest = mac.doFinal(material.getBytes(StandardCharsets.UTF_8));
			String encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
			return encoded.substring(0, TOKEN_LENGTH);
		}
		catch (java.security.GeneralSecurityException e) {
			// 알고리즘은 JDK 표준이라 실제로는 일어나지 않는다. 조용히 넘기지 않는다.
			throw new IllegalStateException("계좌 토큰 생성 실패", e);
		}
	}
}

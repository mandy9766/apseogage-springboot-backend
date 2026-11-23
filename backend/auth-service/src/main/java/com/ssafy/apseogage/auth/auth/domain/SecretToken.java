package com.ssafy.apseogage.auth.auth.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 클라이언트에게 건네는 난수 비밀값과 저장용 Hash (NFR-008).
 *
 * <p>비밀번호 재설정 Token 과 Refresh Token 이 같은 규칙을 쓴다. 둘 다
 * <b>원문은 건네주기만 하고 저장·로그하지 않으며</b> DB 에는 {@code token_hash} 만 남는다.
 *
 * <p>Hash 가 BCrypt 가 아니라 SHA-256 인 이유: 원문이 사용자가 고른 비밀번호가 아니라
 * 256bit 난수다. 사전 공격 대상이 아니므로 Work Factor 가 필요 없고, 오히려
 * <b>결정적 Hash 여야 {@code UNIQUE(token_hash)} 로 한 번에 찾을 수 있다.</b>
 * BCrypt 는 Salt 때문에 같은 원문이 매번 다른 값이 되어 조회에 쓸 수 없다.
 *
 * <p>원문에 ULID 를 쓰지 않는 이유: ULID 는 앞 10자가 생성 시각이라 일부를 추측할 수 있다.
 * 공개 식별자({@link com.ssafy.apseogage.auth.common.api.PublicId})와 달리 이건 비밀값이다.
 */
public record SecretToken(String raw, String hash) {

	/** 32 byte = 256bit. Base64URL 로 43자가 되어 메일 링크·JSON 에 그대로 넣을 수 있다. */
	private static final int RAW_BYTES = 32;

	private static final SecureRandom RANDOM = new SecureRandom();

	public static SecretToken generate() {
		byte[] bytes = new byte[RAW_BYTES];
		RANDOM.nextBytes(bytes);
		String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		return new SecretToken(raw, hashOf(raw));
	}

	/** 들어온 원문을 저장된 Hash 와 같은 방식으로 변환한다. {@code null} 은 매칭되지 않는 값이 된다. */
	public static String hashOf(String raw) {
		byte[] digest = sha256(raw == null ? "" : raw);
		return Base64.getEncoder().withoutPadding().encodeToString(digest);
	}

	/**
	 * Hash 두 개를 상수 시간으로 비교한다 (AUTH-14 §5).
	 *
	 * <p>{@code UNIQUE(token_hash)} 조회만으로도 값은 확인되지만, 조회 결과를 그대로 믿지 않고
	 * 한 번 더 비교한다. {@code equals} 는 앞에서부터 다른 바이트를 만나면 즉시 끝나므로 쓰지 않는다.
	 */
	public static boolean matches(String expectedHash, String actualHash) {
		if (expectedHash == null || actualHash == null) {
			return false;
		}
		return MessageDigest.isEqual(
				expectedHash.getBytes(StandardCharsets.UTF_8),
				actualHash.getBytes(StandardCharsets.UTF_8));
	}

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		} catch (NoSuchAlgorithmException e) {
			// SHA-256 은 모든 JVM 이 제공한다 (JCA 표준). 여기 오면 런타임이 깨진 것이다.
			throw new IllegalStateException("SHA-256 을 쓸 수 없다", e);
		}
	}

	/** 로그·예외 메시지에 원문이 섞여 나가지 않게 막는다. */
	@Override
	public String toString() {
		return "SecretToken[raw=***, hash=***]";
	}
}

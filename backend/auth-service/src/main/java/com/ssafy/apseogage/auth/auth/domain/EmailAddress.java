package com.ssafy.apseogage.auth.auth.domain;

import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.ssafy.apseogage.auth.common.error.ErrorResponse;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * LOCAL 계정 이메일의 정규화·형식 규칙.
 *
 * <p>가입·중복 확인·로그인·비밀번호 재설정이 <b>같은 규칙</b>을 써야 한다.
 * 한 곳만 소문자 변환을 빠뜨리면 {@code Owner@x.com} 으로 가입한 계정을
 * {@code owner@x.com} 으로는 못 찾는데, 중복 확인은 통과해 계정이 두 개가 된다.
 */
public final class EmailAddress {

	private static final Pattern PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

	/** DDL 의 {@code auth_identity.provider_user_id VARCHAR(255)} 와 맞춘다. */
	private static final int MAX_LENGTH = 255;

	private EmailAddress() {
	}

	/** 정규화한 값을 준다. 형식이 틀리면 {@code null} — 계정 조회에서 "없음"으로 이어진다. */
	public static String normalizeOrNull(String email) {
		if (email == null) {
			return null;
		}
		String normalized = email.trim().toLowerCase(Locale.ROOT);
		return normalized.length() <= MAX_LENGTH && PATTERN.matcher(normalized).matches()
				? normalized : null;
	}

	/**
	 * 화면에 보여줄 마스킹 이메일 (AUTH-09 의 {@code linkCandidate.maskedEmail}).
	 *
	 * <p>앞 3자만 남긴다: {@code owner@example.com} → {@code own***@example.com}.
	 * 사용자가 "내 계정이 맞는지" 알아볼 만큼만 주고 남의 이메일을 수집하는 데는 쓸 수 없게 한다.
	 *
	 * <p><b>로컬부가 짧아도 최소 1자는 반드시 가린다.</b> {@code kim@x.com} 을
	 * {@code kim***@x.com} 으로 주면 마스킹이 아니라 원문이다 — 이 값은 <b>타인</b>의
	 * 이메일이다 (NFR-008). {@code k***@x.com} 이 된다. 1자짜리는 전부 가린다.
	 */
	public static String mask(String email) {
		if (email == null || email.isBlank()) {
			return null;
		}
		int at = email.indexOf('@');
		if (at <= 0) {
			// 이메일 모양이 아니다. 알아볼 수 있는 조각을 만들 수 없으니 전부 가린다.
			return "***";
		}
		String local = email.substring(0, at);
		int visible = local.length() <= 1 ? 0 : local.length() <= 3 ? 1 : 3;
		return local.substring(0, visible) + "***" + email.substring(at);
	}

	/** 정규화한 값을 주고, 형식이 틀리면 거부한다. 입력 원문은 오류 상세에 넣지 않는다. */
	public static String require(String email) {
		String normalized = normalizeOrNull(email);
		if (normalized == null) {
			throw new BusinessException(
					ErrorCode.VALIDATION_ERROR,
					List.of(ErrorResponse.FieldError.of("email", "이메일 형식이 올바르지 않습니다.")));
		}
		return normalized;
	}
}

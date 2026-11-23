package com.ssafy.apseogage.auth.auth.domain;

import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.ssafy.apseogage.auth.common.error.ErrorResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** LOCAL 계정의 비밀번호 정책. 비밀번호 값 자체는 오류 상세에 넣지 않는다. */
public final class PasswordPolicy {

	private static final int MIN_LENGTH = 8;
	private static final int MAX_LENGTH = 64;
	private static final int BCRYPT_MAX_BYTES = 72;

	private PasswordPolicy() {
	}

	public static void validate(String password) {
		List<ErrorResponse.FieldError> errors = new ArrayList<>();
		if (password == null || password.length() < MIN_LENGTH || password.length() > MAX_LENGTH) {
			errors.add(ErrorResponse.FieldError.of("password", "8~64자로 입력해 주세요."));
		} else {
			int categories = 0;
			categories += password.chars().anyMatch(PasswordPolicy::isAsciiLetter) ? 1 : 0;
			categories += password.chars().anyMatch(PasswordPolicy::isAsciiDigit) ? 1 : 0;
			categories += password.chars().anyMatch(PasswordPolicy::isSpecialCharacter) ? 1 : 0;
			if (categories < 2) {
				errors.add(ErrorResponse.FieldError.of(
						"password", "영문·숫자·특수문자 중 2종 이상을 사용해 주세요."));
			}
			if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
				errors.add(ErrorResponse.FieldError.of(
						"password", "비밀번호가 안전하게 처리할 수 있는 길이를 초과했습니다."));
			}
		}

		if (!errors.isEmpty()) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, errors);
		}
	}

	private static boolean isAsciiLetter(int character) {
		return character >= 'A' && character <= 'Z'
				|| character >= 'a' && character <= 'z';
	}

	private static boolean isAsciiDigit(int character) {
		return character >= '0' && character <= '9';
	}

	private static boolean isSpecialCharacter(int character) {
		return character >= 33 && character <= 126
				&& !isAsciiLetter(character) && !isAsciiDigit(character);
	}
}

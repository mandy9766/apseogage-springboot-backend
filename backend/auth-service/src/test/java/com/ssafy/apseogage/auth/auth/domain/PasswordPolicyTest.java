package com.ssafy.apseogage.auth.auth.domain;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PasswordPolicyTest {

	@Test
	@DisplayName("8~64자이고 문자 종류가 둘 이상이면 허용한다")
	void acceptsValidPassword() {
		assertThatCode(() -> PasswordPolicy.validate("password2026"))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("8자보다 짧으면 비밀번호 원문 없이 거절한다")
	void rejectsShortPasswordWithoutEchoingValue() {
		String rawPassword = "a1!";

		assertThatThrownBy(() -> PasswordPolicy.validate(rawPassword))
				.isInstanceOf(BusinessException.class)
				.satisfies(error -> {
					BusinessException exception = (BusinessException) error;
					org.assertj.core.api.Assertions.assertThat(exception.errorCode())
							.isEqualTo(ErrorCode.VALIDATION_ERROR);
					org.assertj.core.api.Assertions.assertThat(exception.details())
							.allSatisfy(detail ->
									org.assertj.core.api.Assertions.assertThat(detail.value()).isNull());
				})
				.hasMessageNotContaining(rawPassword);
	}

	@Test
	@DisplayName("문자 종류가 하나뿐이면 거절한다")
	void rejectsSingleCategory() {
		assertThatThrownBy(() -> PasswordPolicy.validate("onlyletters"))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
	}

	@Test
	@DisplayName("영문이 없는 비밀번호는 한글을 영문으로 간주하지 않는다")
	void rejectsPasswordWithoutAsciiLetter() {
		assertThatThrownBy(() -> PasswordPolicy.validate("가나다라마바사1"))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
	}
}

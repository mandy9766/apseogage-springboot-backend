package com.ssafy.apseogage.auth.auth.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

/** 이메일 마스킹 (AUTH-09 {@code linkCandidate.maskedEmail} · NFR-008). */
class EmailAddressTest {

	@ParameterizedTest(name = "{0} → {1}")
	@DisplayName("앞 3자만 남기되 최소 1자는 반드시 가린다 — 타인의 이메일이다")
	@CsvSource({
			"owner@example.com, own***@example.com",
			"abcd@example.com,  abc***@example.com",
			"kim@naver.com,     k***@naver.com",
			"jy@gmail.com,      j***@gmail.com",
			"a@x.com,           ***@x.com"})
	void masksLocalPart(String email, String expected) {
		assertThat(EmailAddress.mask(email)).isEqualTo(expected);
	}

	@ParameterizedTest
	@DisplayName("로컬부가 3자 이하면 원문이 통째로 나가지 않는다")
	@CsvSource({"kim@naver.com", "jy@gmail.com", "abc@x.com"})
	void neverExposesWholeShortLocalPart(String email) {
		String local = email.substring(0, email.indexOf('@'));

		assertThat(EmailAddress.mask(email)).doesNotStartWith(local + "***");
	}

	@ParameterizedTest
	@NullAndEmptySource
	@DisplayName("없는 이메일은 null 이다 — 후보에 이메일이 없을 수 있다")
	void nullForMissing(String email) {
		assertThat(EmailAddress.mask(email)).isNull();
	}

	@ParameterizedTest
	@CsvSource({"not-an-email", "@nolocal.com"})
	@DisplayName("이메일 모양이 아니면 전부 가린다")
	void hidesEverythingWhenNotEmailShaped(String value) {
		assertThat(EmailAddress.mask(value)).isEqualTo("***");
	}
}

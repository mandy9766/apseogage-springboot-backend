package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.integration.domain.MaskingRules;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 마스킹 규칙 (NFR-006, CLAUDE.md §9).
 *
 * <p>규칙은 문서에도 있지만 문서는 코드를 막지 못한다. 여기서 막는다.
 */
class MaskingRulesTest {

	@Nested
	@DisplayName("계좌번호")
	class AccountNumber {

		@Test
		@DisplayName("앞 4자리와 뒤 4자리만 남긴다")
		void keepsHeadAndTail() {
			assertThat(MaskingRules.accountNumber("0016174648358792")).isEqualTo("0016********8792");
		}

		@Test
		@DisplayName("가운데가 전부 가려져 원문이 남지 않는다")
		void hidesMiddle() {
			String raw = "0016174648358792";
			String masked = MaskingRules.accountNumber(raw);

			assertThat(masked).doesNotContain(raw);
			assertThat(masked).hasSameSizeAs(raw);
			// 원문의 가운데 조각이 그대로 들어 있지 않아야 한다
			assertThat(masked).doesNotContain(raw.substring(4, 12));
		}

		@Test
		@DisplayName("8자 이하면 전부 가린다 — 앞뒤 4자씩 남기면 원문이 그대로 드러난다")
		void masksShortNumbersEntirely() {
			assertThat(MaskingRules.accountNumber("12345678")).isEqualTo("****");
			assertThat(MaskingRules.accountNumber("1234")).isEqualTo("****");
		}

		@Test
		@DisplayName("null·빈 값은 null 이다 — '****' 를 만들어 값이 있는 것처럼 보이게 하지 않는다")
		void returnsNullForBlank() {
			assertThat(MaskingRules.accountNumber(null)).isNull();
			assertThat(MaskingRules.accountNumber("  ")).isNull();
		}
	}

	@Nested
	@DisplayName("사람 이름")
	class PersonName {

		@Test
		@DisplayName("첫 글자만 남기고 나머지는 글자 수만큼 ○ 다 — REC-01 계약의 김○○")
		void keepsFirstCharacterOnly() {
			assertThat(MaskingRules.personName("김철수")).isEqualTo("김○○");
			assertThat(MaskingRules.personName("남궁민수")).isEqualTo("남○○○");
		}

		@Test
		@DisplayName("원문의 나머지 글자가 어디에도 남지 않는다")
		void leaksNothingBeyondFirstCharacter() {
			assertThat(MaskingRules.personName("김철수")).doesNotContain("철").doesNotContain("수");
		}

		@Test
		@DisplayName("한 글자 이름은 ○ 하나다 — 첫 글자를 남기면 원문이 그대로 드러난다")
		void singleCharacterIsFullyMasked() {
			assertThat(MaskingRules.personName("김")).isEqualTo("○");
		}

		@Test
		@DisplayName("앞뒤 공백은 이름의 일부가 아니다")
		void trimsBeforeMasking() {
			assertThat(MaskingRules.personName("  김철수 ")).isEqualTo("김○○");
		}

		@Test
		@DisplayName("null·빈 값은 null 이다 — 값이 있는 것처럼 보이게 하지 않는다")
		void nullAndBlankStayNull() {
			assertThat(MaskingRules.personName(null)).isNull();
			assertThat(MaskingRules.personName("   ")).isNull();
		}
	}

	@Nested
	@DisplayName("키·토큰")
	class Secrets {

		@Test
		@DisplayName("apiKey·userKey 는 앞뒤 어느 부분도 남기지 않는다")
		void masksEntirely() {
			String apiKey = "8644e48ee75740469ef8b5214499e5f7";

			String masked = MaskingRules.secret(apiKey);

			assertThat(masked).isEqualTo("****");
			assertThat(masked).doesNotContain(apiKey.substring(0, 4));
		}
	}

	@Nested
	@DisplayName("SecretText")
	class SecretTextBehaviour {

		@Test
		@DisplayName("toString() 이 원문을 내지 않는다 — log.info(\"{}\", value) 를 막는다")
		void toStringIsMasked() {
			SecretText secret = SecretText.of("0016174648358792");

			assertThat(secret.toString()).isEqualTo("****");
			assertThat(String.valueOf(secret)).doesNotContain("0016174648358792");
		}

		@Test
		@DisplayName("record 안에 들어가도 자동 toString() 이 원문을 펼치지 않는다")
		void survivesRecordToString() {
			record Holder(String label, SecretText value) {
			}

			Holder holder = new Holder("계좌", SecretText.of("0016174648358792"));

			assertThat(holder.toString()).doesNotContain("0016174648358792");
		}

		@Test
		@DisplayName("reveal() 로만 원문을 꺼낸다")
		void revealsOnDemand() {
			assertThat(SecretText.of("plain").reveal()).isEqualTo("plain");
		}
	}

	@Nested
	@DisplayName("사업자번호·연락처 (FR-DATA-023 사업장 확인 표기)")
	class OtherIdentifiers {

		@Test
		void businessRegistrationNumber() {
			assertThat(MaskingRules.businessRegistrationNumber("123-45-67890")).isEqualTo("123-**-67890");
			assertThat(MaskingRules.businessRegistrationNumber("1234567890")).isEqualTo("123-**-67890");
		}

		@Test
		@DisplayName("자릿수가 맞지 않으면 전부 가린다 — 형식을 모르면 일부를 남길 근거가 없다")
		void masksMalformedBusinessNumber() {
			assertThat(MaskingRules.businessRegistrationNumber("12345")).isEqualTo("****");
		}

		@Test
		void contact() {
			assertThat(MaskingRules.contact("010-1234-5678")).isEqualTo("010-****-5678");
		}
	}
}

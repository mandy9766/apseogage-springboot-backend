package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 실호출 PoC 실행 조건의 진리표를 고정한다 (MR 리뷰 P1-3).
 *
 * <p>고치기 전에는 조건이 "{@code .env} 에 키가 있는가" 하나였다. 앱 연동을 위해 키를
 * 설정한 개발자가 {@code :financial-service:test} 를 돌리면 교육용 금융망에
 * 사용자·상품·계좌 생성과 입출금, 1원 인증이 실행됐다.
 *
 * <p>여기서 고정하는 규칙은 하나다 — <b>자격증명 존재는 실행 의사가 아니다.</b>
 */
class PoCExecutionPolicyTest {

	@Nested
	@DisplayName("자격증명만으로는 실행하지 않는다")
	class CredentialsAreNotIntent {

		@Test
		@DisplayName("리뷰 재현 — 키가 있어도 opt-in 이 없으면 실행하지 않는다")
		void credentialsWithoutOptIn() {
			assertThat(PoCExecutionPolicy.enabled(null, true)).isFalse();
		}

		@Test
		@DisplayName("opt-in 이 false 면 키가 있어도 실행하지 않는다")
		void explicitlyDisabled() {
			assertThat(PoCExecutionPolicy.enabled("false", true)).isFalse();
		}

		@Test
		@DisplayName("opt-in 이 빈 문자열이어도 실행하지 않는다 — 프로퍼티만 선언한 경우")
		void blankOptIn() {
			assertThat(PoCExecutionPolicy.enabled("", true)).isFalse();
			assertThat(PoCExecutionPolicy.enabled("   ", true)).isFalse();
		}

		@Test
		@DisplayName("true 가 아닌 아무 값도 실행 의사가 아니다")
		void arbitraryValueIsNotIntent() {
			assertThat(PoCExecutionPolicy.enabled("yes", true)).isFalse();
			assertThat(PoCExecutionPolicy.enabled("1", true)).isFalse();
			assertThat(PoCExecutionPolicy.enabled("on", true)).isFalse();
		}
	}

	@Nested
	@DisplayName("의사만으로도 실행하지 않는다 — 수단이 없으면 건너뛴다")
	class IntentWithoutMeans {

		@Test
		@DisplayName("opt-in 이 있어도 자격증명이 없으면 실행하지 않는다")
		void optInWithoutCredentials() {
			assertThat(PoCExecutionPolicy.enabled("true", false)).isFalse();
		}

		@Test
		@DisplayName("자격증명이 없으면 실패가 아니라 건너뛴다 — CI 를 깨지 않는다")
		void skipReasonExplainsMissingCredentials() {
			assertThat(PoCExecutionPolicy.skipReason("true", false))
					.contains("자격증명이 없다")
					.contains("SSAFY_FINANCE_API_KEY");
		}
	}

	@Nested
	@DisplayName("의사와 수단이 모두 있을 때만 실행한다")
	class BothPresent {

		@Test
		@DisplayName("opt-in true + 자격증명 있음")
		void enabled() {
			assertThat(PoCExecutionPolicy.enabled("true", true)).isTrue();
		}

		@Test
		@DisplayName("대소문자와 앞뒤 공백은 허용한다 — CI 설정에서 흔히 섞인다")
		void lenientAboutFormatting() {
			assertThat(PoCExecutionPolicy.enabled("TRUE", true)).isTrue();
			assertThat(PoCExecutionPolicy.enabled(" true ", true)).isTrue();
		}
	}

	@Nested
	@DisplayName("건너뛰는 이유는 무엇을 해야 하는지까지 알려준다")
	class SkipReason {

		@Test
		@DisplayName("opt-in 이 없으면 실행 명령을 알려준다")
		void tellsHowToRun() {
			assertThat(PoCExecutionPolicy.skipReason(null, true))
					.contains("ssafyPoc")
					.contains("교육용 금융망에 계좌·거래를 실제로 만든다");
		}
	}
}

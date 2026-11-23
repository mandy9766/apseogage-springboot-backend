package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * {@link VerificationExceptionTranslator} — DS-07·DS-08 문맥의 제공자 실패 번역.
 *
 * <p>{@code IntegrationExceptionTranslator}(DS-02·DS-04)와 <b>같은 입력에 다른 코드</b>를
 * 내는 지점이 이 클래스의 존재 이유다. 그 차이가 사라지면 화면이 "확인 화면으로 이동" 과
 * "남은 횟수 안내" 를 구분할 수 없으므로, 차이 자체를 테스트로 고정한다.
 */
class VerificationExceptionTranslatorTest {

	// ── 두 문맥이 갈리는 지점 ───────────────────────────────────

	@Test
	@DisplayName("인증값 불일치 — DS-08 은 VERIFICATION_FAILED, DS-02/04 는 NOT_VERIFIED")
	void mismatchDiffersFromTheConnectContext() {
		assertThat(VerificationExceptionTranslator.codeOf(IntegrationErrorType.VERIFICATION_MISMATCH))
				.isEqualTo(ErrorCode.BANK_ACCOUNT_VERIFICATION_FAILED);
		assertThat(IntegrationExceptionTranslator.codeOf(IntegrationErrorType.VERIFICATION_MISMATCH))
				.isEqualTo(ErrorCode.BANK_ACCOUNT_NOT_VERIFIED);
	}

	@Test
	@DisplayName("발급 기록 없음 — DS-08 은 RESOURCE_NOT_FOUND, DS-02/04 는 DATA_SOURCE_NOT_FOUND")
	void notFoundDiffersFromTheConnectContext() {
		assertThat(VerificationExceptionTranslator.codeOf(IntegrationErrorType.VERIFICATION_NOT_FOUND))
				.isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
		assertThat(IntegrationExceptionTranslator.codeOf(IntegrationErrorType.VERIFICATION_NOT_FOUND))
				.isEqualTo(ErrorCode.DATA_SOURCE_NOT_FOUND);
	}

	@Test
	@DisplayName("두 문맥이 갈리는 유형은 정확히 둘이다 — 나머지는 같은 답이어야 한다")
	void exactlyTwoTypesDiverge() {
		long diverging = java.util.Arrays.stream(IntegrationErrorType.values())
				.filter(type -> VerificationExceptionTranslator.codeOf(type)
						!= IntegrationExceptionTranslator.codeOf(type))
				.count();

		// 늘어났다면 그 차이가 의도된 것인지 확인하고 이 숫자를 고친다.
		// 줄었다면 위 두 테스트 중 하나가 이미 깨져 있다.
		assertThat(diverging).isEqualTo(2);
	}

	// ── 계약 매핑 ───────────────────────────────────────────────

	@Test
	@DisplayName("ds.md DS-08 의 상태 코드와 맞는다")
	void matchesTheContractStatuses() {
		assertThat(VerificationExceptionTranslator.codeOf(IntegrationErrorType.VERIFICATION_EXPIRED)
				.status().value()).isEqualTo(410);
		assertThat(VerificationExceptionTranslator.codeOf(IntegrationErrorType.VERIFICATION_MISMATCH)
				.status().value()).isEqualTo(422);
		assertThat(VerificationExceptionTranslator.codeOf(IntegrationErrorType.VERIFICATION_NOT_FOUND)
				.status().value()).isEqualTo(404);
		assertThat(VerificationExceptionTranslator.codeOf(IntegrationErrorType.TRANSPORT)
				.status().value()).isEqualTo(502);
	}

	// ── 빠짐 없음 ───────────────────────────────────────────────

	@ParameterizedTest
	@EnumSource(IntegrationErrorType.class)
	@DisplayName("모든 유형이 번역된다 — 새 유형이 조용히 500 으로 떨어지지 않는다")
	void everyTypeIsTranslated(IntegrationErrorType type) {
		// switch 식에 default 가 없어 새 상수가 생기면 컴파일이 깨지지만,
		// 그 장치가 빠졌을 때를 대비해 한 겹 더 둔다.
		assertThat(VerificationExceptionTranslator.codeOf(type)).isNotNull();
	}

	@Test
	@DisplayName("사용자가 고칠 수 없는 실패를 400 으로 주지 않는다")
	void ourOwnBugsAreNotBlamedOnTheUser() {
		assertThat(VerificationExceptionTranslator.codeOf(IntegrationErrorType.REQUEST_INVALID))
				.isEqualTo(ErrorCode.INTERNAL_ERROR);
		assertThat(VerificationExceptionTranslator.codeOf(IntegrationErrorType.MEMBER_NOT_FOUND))
				.isEqualTo(ErrorCode.INTERNAL_ERROR);
	}
}

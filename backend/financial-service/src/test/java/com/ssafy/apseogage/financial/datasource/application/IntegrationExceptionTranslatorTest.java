package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * §6-2 변환표 고정 — <b>enum 전수 커버</b>.
 *
 * <p>새 {@link IntegrationErrorType} 이 추가되면 두 곳에서 막힌다.
 * <ol>
 *   <li>{@code IntegrationExceptionTranslator} 의 {@code switch} 식에 {@code default} 가
 *       없어 <b>컴파일이 깨진다</b></li>
 *   <li>여기 {@link #EXPECTED} 에 없어 {@link #expectationsCoverEveryType()} 가
 *       <b>실패한다</b></li>
 * </ol>
 * 컴파일만으로 충분해 보이지만, 누군가 급할 때 {@code default -> INTERNAL_ERROR} 를
 * 한 줄 넣으면 그 방어가 사라진다. 그때 이 테스트가 남는다.
 */
class IntegrationExceptionTranslatorTest {

	/** 표 전체를 여기 한 번 더 적는다. 구현과 기대가 같은 곳에 있으면 검증이 아니다. */
	private static final Map<IntegrationErrorType, ErrorCode> EXPECTED =
			new EnumMap<>(IntegrationErrorType.class);

	static {
		EXPECTED.put(IntegrationErrorType.CREDENTIAL_INVALID, ErrorCode.EXTERNAL_AUTH_FAILED);
		EXPECTED.put(IntegrationErrorType.VERIFICATION_EXPIRED,
				ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED);
		EXPECTED.put(IntegrationErrorType.VERIFICATION_MISMATCH, ErrorCode.BANK_ACCOUNT_NOT_VERIFIED);
		EXPECTED.put(IntegrationErrorType.VERIFICATION_NOT_FOUND, ErrorCode.DATA_SOURCE_NOT_FOUND);
		EXPECTED.put(IntegrationErrorType.RATE_LIMITED, ErrorCode.EXTERNAL_PROVIDER_UNAVAILABLE);
		EXPECTED.put(IntegrationErrorType.TRANSPORT, ErrorCode.EXTERNAL_PROVIDER_UNAVAILABLE);
		EXPECTED.put(IntegrationErrorType.UNKNOWN, ErrorCode.EXTERNAL_PROVIDER_UNAVAILABLE);
		EXPECTED.put(IntegrationErrorType.DUPLICATE_TRANSACTION_NO,
				ErrorCode.EXTERNAL_PROVIDER_UNAVAILABLE);
		EXPECTED.put(IntegrationErrorType.REQUEST_INVALID, ErrorCode.INTERNAL_ERROR);
		EXPECTED.put(IntegrationErrorType.MEMBER_NOT_FOUND, ErrorCode.INTERNAL_ERROR);
		EXPECTED.put(IntegrationErrorType.MEMBER_ALREADY_EXISTS, ErrorCode.INTERNAL_ERROR);
	}

	@Test
	@DisplayName("IntegrationErrorType 의 모든 값에 기대 매핑이 있다 — 새 타입이 추가되면 실패한다")
	void expectationsCoverEveryType() {
		assertThat(EXPECTED.keySet())
				.as("새 IntegrationErrorType 이 추가됐다. §6-2 표와 이 테스트에 매핑을 더해라 — "
						+ "그러지 않으면 그 실패가 어떤 HTTP 코드로 나갈지 아무도 정하지 않은 상태다")
				.containsExactlyInAnyOrderElementsOf(EnumSet.allOf(IntegrationErrorType.class));
	}

	@ParameterizedTest
	@EnumSource(IntegrationErrorType.class)
	@DisplayName("모든 타입이 표대로 번역된다")
	void everyTypeTranslatesAsTabled(IntegrationErrorType type) {
		BusinessException translated = IntegrationExceptionTranslator.translate(
				new IntegrationException(type, ProviderCode.SSAFY_FINANCE, "H9999", "테스트"));

		assertThat(translated.errorCode()).isEqualTo(EXPECTED.get(type));
	}

	@ParameterizedTest
	@EnumSource(IntegrationErrorType.class)
	@DisplayName("어떤 타입도 번역되지 않고 지나가지 않는다 — null 이 나오지 않는다")
	void noTypeFallsThrough(IntegrationErrorType type) {
		assertThat(IntegrationExceptionTranslator.codeOf(type)).isNotNull();
	}

	@Test
	@DisplayName("제공자 원본 코드를 응답 메시지에 담지 않는다")
	void providerCodeIsNotExposed() {
		BusinessException translated = IntegrationExceptionTranslator.translate(
				new IntegrationException(IntegrationErrorType.TRANSPORT, ProviderCode.SSAFY_FINANCE,
						"H1007", "기관거래고유번호 중복 accountNo=110123456789"));

		// 제공자 코드도, 원본 메시지(계좌번호가 섞일 수 있다)도 나가지 않는다.
		assertThat(translated.getMessage())
				.doesNotContain("H1007")
				.doesNotContain("110123456789")
				.isEqualTo(ErrorCode.EXTERNAL_PROVIDER_UNAVAILABLE.message());
	}

	@Test
	@DisplayName("자격증명 실패는 401, 제공자 장애는 502 다")
	void statusCodesMatchContract() {
		assertThat(IntegrationExceptionTranslator.codeOf(IntegrationErrorType.CREDENTIAL_INVALID)
				.status().value()).isEqualTo(401);
		assertThat(IntegrationExceptionTranslator.codeOf(IntegrationErrorType.TRANSPORT)
				.status().value()).isEqualTo(502);
		assertThat(IntegrationExceptionTranslator.codeOf(IntegrationErrorType.VERIFICATION_EXPIRED)
				.status().value()).isEqualTo(410);
	}
}

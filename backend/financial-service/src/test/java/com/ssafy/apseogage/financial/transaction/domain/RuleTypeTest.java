package com.ssafy.apseogage.financial.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RuleTypeTest {

	@ParameterizedTest
	@ValueSource(strings = {"MERCHANT", "DESCRIPTION", "AMOUNT_RANGE"})
	void legacyMatchingTargetsKeepTheirUserOrigin(String storedType) {
		assertThat(RuleType.fromColumn(storedType))
				.as("기존 사용자 규칙의 적용 대상이 시스템 생성 주체로 바뀌면 안 된다")
				.isEqualTo(RuleType.USER_INPUT);
	}
}

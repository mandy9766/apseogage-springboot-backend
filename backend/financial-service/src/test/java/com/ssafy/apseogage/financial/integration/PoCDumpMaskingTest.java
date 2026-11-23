package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 덤프 적요 마스킹 — <b>1원 인증 코드가 커밋되지 않게 한다</b>.
 *
 * <p>제공자는 입금자명을 {@code "{표시명} {4자리}"} 로 적는다 (§2.9.1). 그 코드는
 * 만료 전이면 실제로 쓸 수 있는 값이라, 덤프 파일에 남으면 저장소를 읽을 수 있는
 * 누구나 남의 계좌 소유 확인을 통과시킬 수 있다.
 *
 * <p>외부 호출이 없으므로 일반 {@code test} 에서 돈다 — 마스킹 규칙 자체는
 * PoC 를 돌리지 않고도 검증돼야 한다.
 */
class PoCDumpMaskingTest {

	@Test
	@DisplayName("적요 끝의 인증 코드를 가린다")
	void masksTheTrailingAuthCode() {
		assertThat(PoCDumpWriter.maskTrailingCode("앞서가게 1234")).isEqualTo("앞서가게 ****");
		assertThat(PoCDumpWriter.maskTrailingCode("APSEOGAGE 8821")).isEqualTo("APSEOGAGE ****");
	}

	@Test
	@DisplayName("적요의 나머지는 살린다 — 가리면 증거가 사라진다")
	void keepsTheRestOfTheSummary() {
		// 거래 식별과 정규화 검증에 쓰는 값이다.
		assertThat(PoCDumpWriter.maskTrailingCode("앞서가게 1234")).startsWith("앞서가게");
	}

	@Test
	@DisplayName("숫자로 끝나지 않는 적요는 건드리지 않는다")
	void leavesNonCodeSummariesAlone() {
		assertThat(PoCDumpWriter.maskTrailingCode("PoC B입금")).isEqualTo("PoC B입금");
		assertThat(PoCDumpWriter.maskTrailingCode("급여이체")).isEqualTo("급여이체");
	}

	@Test
	@DisplayName("숫자가 붙어 있으면 코드로 보지 않는다 — 앞에 공백이 있어야 한다")
	void requiresASeparator() {
		// "PoC B입금3" 의 3 은 일련번호이지 인증 코드가 아니다.
		assertThat(PoCDumpWriter.maskTrailingCode("PoC B입금3")).isEqualTo("PoC B입금3");
	}

	@Test
	@DisplayName("일련번호가 붙은 적요는 끝자리를 가린다 — 구분할 수 없으면 가리는 쪽이다")
	void masksWhenIndistinguishable() {
		// "PoC B입금 3" 은 일련번호지만 "앞서가게 1234" 와 형태가 같다.
		// 세 자리 미만은 남기고 세 자리부터 가린다 — 코드는 언제나 4자리다.
		assertThat(PoCDumpWriter.maskTrailingCode("PoC B입금 3")).isEqualTo("PoC B입금 3");
		assertThat(PoCDumpWriter.maskTrailingCode("PoC B입금 123")).isEqualTo("PoC B입금 ****");
	}

	@Test
	@DisplayName("빈 값과 null 을 그대로 돌려준다")
	void handlesEmptyInput() {
		assertThat(PoCDumpWriter.maskTrailingCode(null)).isNull();
		assertThat(PoCDumpWriter.maskTrailingCode("")).isEmpty();
	}
}

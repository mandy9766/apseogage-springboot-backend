package com.ssafy.apseogage.simulation.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.chat.domain.ChatSafeContext;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ExplanationSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.domain.SafeContext;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 재생성 여부는 어긋난 지표 코드 목록과 별개로 보존된다 (FR-AI-010).
 *
 * <p>세 Safe Context 가 같은 규칙을 쓴다. 어댑터는 {@code isRetry()} 로 <b>짧은 읽기
 * 상한</b>과 <b>수정 지시</b>를 고르는데, 이를 {@code mismatched.isEmpty()} 로 판정하면
 * 검증이 불일치를 잡았지만 지표 코드를 특정하지 못한 재생성이 1차 시도로 취급된다 —
 * 20초 상한을 두 번 쓰게 되어 생성 단계 25초 계약({@code AI-11} §3)을 넘긴다.
 *
 * <p>Docker 가 필요하지 않다.
 */
class SafeContextRetryFlagTest {

	@Test
	@DisplayName("월간 요약 — 코드 없는 재생성도 재생성이다")
	void summaryContext() {
		SafeContext first =
				new SafeContext(YearMonth.of(2026, 9), List.of(), 0, 0, null, "HIGH");

		assertThat(first.isRetry()).isFalse();
		assertThat(first.retryWith(List.of()).isRetry()).isTrue();
		assertThat(first.retryWith(List.of()).mismatched()).isEmpty();
		assertThat(first.retryWith(List.of("NET_CASHFLOW")).isRetry()).isTrue();
	}

	@Test
	@DisplayName("챗봇 답변 — 코드 없는 재생성도 재생성이다")
	void chatContext() {
		ChatSafeContext first = ChatSafeContext.of("질문", List.of(), List.of(), List.of(), List.of());

		assertThat(first.isRetry()).isFalse();
		assertThat(first.retryWith(List.of()).isRetry()).isTrue();
		assertThat(first.retryWith(List.of()).mismatched()).isEmpty();
	}

	@Test
	@DisplayName("결과 설명 — 코드 없는 재생성도 재생성이다")
	void explanationContext() {
		ExplanationSafeContext first =
				new ExplanationSafeContext("SAFE", List.of(), List.of(), List.of(), null);

		assertThat(first.isRetry()).isFalse();
		assertThat(first.retryWith(List.of()).isRetry()).isTrue();
		assertThat(first.retryWith(List.of()).mismatched()).isEmpty();
	}
}

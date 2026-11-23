package com.ssafy.apseogage.simulation.backtest.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** QA-009 Spec §구현범위 6 — 학습 입력에 검증 구간 값이 섞이면 실행을 실패로 끝낸다. */
class LeakageGuardTest {

	private static final LocalDate CUTOFF = LocalDate.of(2026, 5, 31);

	@Test
	@DisplayName("cutoff 이전·당일 항목만 있으면 통과한다")
	void passesWhenAllEntriesAreOnOrBeforeCutoff() {
		List<CashflowEntry> entries = List.of(
				new CashflowEntry(LocalDate.of(2026, 5, 30), Money.of(1_000L), CashflowEntry.Origin.OBSERVED),
				new CashflowEntry(CUTOFF, Money.of(-1_000L), CashflowEntry.Origin.OBSERVED));

		assertThatCode(() -> LeakageGuard.assertNoLeakage(entries, CUTOFF)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("cutoff 다음날 항목이 하나라도 있으면 FutureDataLeakageException 을 던진다")
	void throwsWhenAnyEntryIsAfterCutoff() {
		List<CashflowEntry> entries = List.of(
				new CashflowEntry(LocalDate.of(2026, 5, 30), Money.of(1_000L), CashflowEntry.Origin.OBSERVED),
				new CashflowEntry(CUTOFF.plusDays(1), Money.of(2_000L), CashflowEntry.Origin.OBSERVED));

		assertThatThrownBy(() -> LeakageGuard.assertNoLeakage(entries, CUTOFF))
				.isInstanceOf(LeakageGuard.FutureDataLeakageException.class);
	}

	@Test
	@DisplayName("예외 메시지에 금액·label 을 싣지 않는다 — 날짜만 밝힌다 (NFR-006, NFR-032)")
	void exceptionMessageDoesNotLeakAmountOrLabel() {
		List<CashflowEntry> entries = List.of(new CashflowEntry(
				CUTOFF.plusDays(1), Money.of(-9_999_999L), CashflowEntry.Origin.OBSERVED,
				null, null, "계좌이체 홍길동"));

		// 금액 문자열을 개별로 금지하면 형식이 바뀔 때(-9,999,999 / ₩9 999 999) 빠져나간다.
		// 무엇이 들어가면 안 되는지가 아니라 무엇만 들어가도 되는지를 고정한다 —
		// 날짜 2개와 고정 문구뿐이고, 숫자는 날짜의 숫자 외에 나오지 않는다.
		assertThatThrownBy(() -> LeakageGuard.assertNoLeakage(entries, CUTOFF))
				.isInstanceOf(LeakageGuard.FutureDataLeakageException.class)
				.hasMessageContaining(CUTOFF.plusDays(1).toString())
				.satisfies(thrown -> assertThat(thrown.getMessage().replace(CUTOFF.toString(), "")
						.replace(CUTOFF.plusDays(1).toString(), ""))
						.as("날짜를 걷어낸 나머지에는 숫자가 남지 않는다 (NFR-006, NFR-032)")
						.doesNotContainPattern("[0-9]"));
	}
}

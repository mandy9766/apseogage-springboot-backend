package com.ssafy.apseogage.simulation.card.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator.ResolvedCard;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * "이 카드를 계산에 넣는가" 판정 — {@link CardSnapshot#executableInCalculation()}.
 *
 * <p>이 판정이 <b>한 곳에만</b> 있어야 하는 이유가 이 클래스의 존재 이유다. 예전에는 최종 실행
 * 경로에만 {@code enabled} 필터가 있고 편집기 미리보기에는 없어서, 사장님이 꺼 둔 카드가
 * 미리보기 그래프에만 반영됐다 (BE-025-1 REVIEW HIGH-1). 두 경로가 같은 판정을 쓰는지는
 * {@code ScenarioPreviewServiceTest}·{@code SimulationJobWorkerTest} 가 각각 확인하고,
 * 이 클래스는 판정 자체의 경계를 고정한다.
 */
class CardSnapshotExecutableTest {

	private static final YearMonth SEP = YearMonth.of(2026, 9);
	private static final YearMonth OCT = YearMonth.of(2026, 10);

	@Nested
	@DisplayName("executableInCalculation()")
	class Executable {

		@Test
		@DisplayName("켜져 있고 실행 월이 확정됐으면 계산에 넣는다")
		void enabledWithMonthIsExecutable() {
			assertThat(card(true, SEP).executableInCalculation()).isTrue();
		}

		@Test
		@DisplayName("사용자가 꺼 둔 카드는 실행 월이 있어도 뺀다 (FR-SCN-009 — 값 보존·계산 제외)")
		void disabledIsExcludedEvenWithMonth() {
			assertThat(card(false, SEP).executableInCalculation()).isFalse();
		}

		@Test
		@DisplayName("실행 월이 하나도 확정되지 않았으면 뺀다 — 월을 임의로 고르지 않는다 (BR-047)")
		void enabledWithoutMonthIsExcluded() {
			assertThat(card(true).executableInCalculation()).isFalse();
		}

		@Test
		@DisplayName("꺼져 있고 실행 월도 없으면 뺀다")
		void disabledWithoutMonthIsExcluded() {
			assertThat(card(false).executableInCalculation()).isFalse();
		}
	}

	@Nested
	@DisplayName("distinctExecutionMonths()")
	class Months {

		@Test
		@DisplayName("중복을 없애고 오름차순으로 정렬한다 — 순서가 갈리면 결정론이 깨진다 (NFR-001)")
		void deduplicatesAndSorts() {
			CardSnapshot card = card(true, OCT, SEP, OCT);

			assertThat(card.distinctExecutionMonths()).containsExactly(SEP, OCT);
		}

		@Test
		@DisplayName("실행 월이 없으면 빈 목록이다 — null 이 아니다")
		void emptyWhenNoMonths() {
			assertThat(card(true).distinctExecutionMonths()).isEmpty();
		}
	}

	@Nested
	@DisplayName("ResolvedCard.executableFrom() — 미리보기·최종 실행이 공유하는 변환")
	class ExecutableFrom {

		@Test
		@DisplayName("계산에 넣을 카드만 남기고 저장된 실행 월을 그대로 옮긴다")
		void keepsOnlyExecutableCards() {
			List<ResolvedCard> resolved = ResolvedCard.executableFrom(List.of(
					card("keep-1", true, SEP),
					card("drop-disabled", false, SEP),
					card("drop-unscheduled", true),
					card("keep-2", true, OCT, SEP)));

			assertThat(resolved).extracting(ResolvedCard::cardId)
					.as("꺼 둔 카드와 실행 월 없는 카드는 빠진다")
					.containsExactly("keep-1", "keep-2");
			assertThat(resolved.get(1).executionMonths())
					.as("실행 월은 정렬·중복 제거된 채로 넘어간다")
					.containsExactly(SEP, OCT);
		}

		@Test
		@DisplayName("넣을 카드가 하나도 없으면 빈 목록이다")
		void emptyWhenNothingExecutable() {
			assertThat(ResolvedCard.executableFrom(List.of(card("d", false, SEP), card("u", true))))
					.isEmpty();
		}

		@Test
		@DisplayName("저장된 카드가 없으면 빈 목록이다")
		void emptyWhenNoCards() {
			assertThat(ResolvedCard.executableFrom(List.of())).isEmpty();
		}
	}

	// ────────────────────────────────────────────────────────────

	private static CardSnapshot card(boolean enabled, YearMonth... months) {
		return card("card_1", enabled, months);
	}

	private static CardSnapshot card(String cardId, boolean enabled, YearMonth... months) {
		List<CardSnapshot.ExecutionMonth> executionMonths = new java.util.ArrayList<>();
		for (int i = 0; i < months.length; i++) {
			executionMonths.add(new CardSnapshot.ExecutionMonth(
					months[i], "USER_SELECTED", true, OffsetDateTime.now(), null, i, OffsetDateTime.now()));
		}
		return CardSnapshot.builder()
				.cardId(cardId)
				.title("테스트 카드")
				.enabled(enabled)
				.scheduleMode("USER_SELECTED")
				.effects(List.of())
				.executionMonths(executionMonths)
				.build();
	}
}

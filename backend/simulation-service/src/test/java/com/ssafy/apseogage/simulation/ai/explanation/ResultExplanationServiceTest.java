package com.ssafy.apseogage.simulation.ai.explanation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.ai.explanation.application.ExplanationFacts;
import com.ssafy.apseogage.simulation.ai.explanation.application.ExplanationNarrator;
import com.ssafy.apseogage.simulation.ai.explanation.application.GeneratedExplanation;
import com.ssafy.apseogage.simulation.ai.explanation.application.ResultExplanationService;
import com.ssafy.apseogage.simulation.ai.explanation.application.ResultFactsPort;
import com.ssafy.apseogage.simulation.ai.explanation.domain.CauseContribution;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ExplanationBasis;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ExplanationSafeContext;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ImprovementSuggestion;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ResultExplanation;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ResultFacts;
import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryGenerationException;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryStatus;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 시뮬레이션 결과 설명의 조립·폐기 판정 ({@code AI-06} · {@code S15P21A308-294}).
 *
 * <p>Spec {@code docs/specs/2026-09-10-simulation-result-explanation.md} 의 테스트
 * 기준을 검증한다. DB · Spring 컨텍스트를 쓰지 않으므로 Docker 없이 돈다.
 *
 * <p><b>진짜 검증기를 쓴다.</b> {@link SummaryVerifier} 를 mock 으로 두면 "폐기했다"는
 * 것만 확인하고 <b>무엇이 폐기를 유발하는지</b>는 확인하지 못한다. 그건 이 기능의
 * 핵심이라 실제 동작으로 본다 ({@code FR-AI-010}).
 */
class ResultExplanationServiceTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final String RESULT_ID = "res_01JAV8Q3M7XKPZ9WY2RTBCDEFG";

	/** 확정 수치. 문장이 이 값을 벗어나면 폐기된다. */
	private static final long MINIMUM_BALANCE = -840_000L;
	private static final long MAXIMUM_SHORTFALL = 1_240_000L;
	private static final LocalDate FIRST_GAP = LocalDate.of(2026, 11, 14);

	/**
	 * 월별 최저 잔액. 개선안 인용의 전제다 (Spec 설계 3).
	 *
	 * <p>{@link #MINIMUM_BALANCE}(일별 30일 축)와 <b>다른 값</b>으로 둔다. 같게 두면
	 * 해상도를 섞어도 테스트가 통과해 버린다.
	 */
	private static final long MONTH_END_BALANCE = -520_000L;

	/** 개선안 적용 시 월별 최저 잔액. 위 값들과 겹치지 않는다. */
	private static final long IMPROVED_BALANCE = 310_000L;

	private final SummaryVerifier verifier = new SummaryVerifier(new FigureExtractor());
	private final ExplanationFacts assembler = new ExplanationFacts();

	// ────────────────────────────────────────────────────────────

	private static ExplanationBasis basis() {
		return new ExplanationBasis(18L, 7L, "sim-1.2.0",
				OffsetDateTime.of(2026, 9, 5, 9, 0, 0, 0, ZoneOffset.ofHours(9)),
				List.of());
	}

	private static ResultFacts facts() {
		return facts(false, List.of());
	}

	private static ResultFacts facts(boolean preview, List<CauseContribution> causes) {
		return facts(preview, causes, null, null);
	}

	/** 개선안이 있는 결과. 월별 최저 잔액이 있어야 인용할 수 있다 (Spec 설계 3). */
	private static ResultFacts factsWithSuggestion(ImprovementSuggestion suggestion) {
		return facts(false, List.of(), MONTH_END_BALANCE, suggestion);
	}

	private static ResultFacts facts(boolean preview, List<CauseContribution> causes,
			Long minimumMonthEndBalance, ImprovementSuggestion suggestion) {

		return new ResultFacts(
				RESULT_ID, preview, "AT_RISK",
				MINIMUM_BALANCE, FIRST_GAP,
				MAXIMUM_SHORTFALL, -400_000L, 2_100_000L,
				FIRST_GAP, LocalDate.of(2026, 11, 17), null, null,
				LocalDate.of(2026, 9, 1),
				minimumMonthEndBalance,
				basis(), causes, suggestion);
	}

	private ResultExplanationService service(ExplanationNarrator narrator) {
		return service(facts(), narrator);
	}

	private ResultExplanationService service(ResultFacts found, ExplanationNarrator narrator) {
		ResultFactsPort port = (b, s, r) ->
				b == BUSINESS_ID && s == STORE_ID && r.equals(RESULT_ID)
						? Optional.of(found)
						: Optional.empty();

		return new ResultExplanationService(
				port, assembler, verifier, new SafetyPolicyGuard(),
				Optional.ofNullable(narrator));
	}

	private ResultExplanation explain(ExplanationNarrator narrator) {
		return service(narrator).explain(BUSINESS_ID, STORE_ID, RESULT_ID);
	}

	/**
	 * 확정 수치·시점만 인용하는 정상 문장.
	 *
	 * <p><b>"0원 아래로" 같은 표현을 쓰지 않는다.</b> 확정 수치 목록에 0 이 없으므로
	 * 근거 없는 숫자가 되어 폐기된다. 처음 이 테스트를 쓸 때 실제로 걸렸다 —
	 * 검증기가 제대로 동작한다는 증거이기도 하다.
	 */
	private static ExplanationNarrator honest() {
		return safe -> new GeneratedExplanation(
				"2026-11-14 에 잔액이 처음으로 마이너스가 됩니다.",
				"최대 부족액은 1,240,000원입니다.",
				null,
				List.of());
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("정상 흐름")
	class HappyPath {

		@Test
		@DisplayName("확정 수치만 인용한 문장은 VERIFIED 로 통과한다")
		void verified() {
			ResultExplanation out = explain(honest());

			assertThat(out.status()).isEqualTo(SummaryStatus.VERIFIED);
			assertThat(out.when()).contains("2026-11-14");
			assertThat(out.howMuch()).contains("1,240,000원");
			assertThat(out.verification().mismatchCount()).isZero();
		}

		@Test
		@DisplayName("사장님 말투 문장 — '10월 12일' 표기와 한 줄짜리 '없음' 이 검증을 통과한다")
		void plainKoreanSentencesPass() {
			// 운영 리허설 결과 모양 그대로: 부족·미달 시점이 하나도 없다 (Spec 2026-09-26 3).
			ResultFacts calm = new ResultFacts(
					RESULT_ID, false, "SAFE",
					24_287_552L, LocalDate.of(2026, 10, 12),
					0L, 19_287_552L, 30_000_000L,
					null, null, null, null,
					LocalDate.of(2026, 9, 1), null, basis(), List.of(), null);

			ResultExplanation out = service(calm, safe -> new GeneratedExplanation(
					"가장 빠듯한 날은 10월 12일이에요. 기간 내내 최소 유지 잔액 아래로 내려가지 않아요.",
					"가장 적을 때도 24,287,552원이 남아 최소 유지 잔액보다 19,287,552원 여유가 있어요.",
					null, List.of()))
					.explain(BUSINESS_ID, STORE_ID, RESULT_ID);

			assertThat(out.status()).isEqualTo(SummaryStatus.VERIFIED);
			assertThat(out.verification().mismatchCount()).isZero();
		}

		@Test
		@DisplayName("사장님 말투여도 날짜가 틀리면 폐기된다 — 표기만 바뀌고 검증은 그대로다")
		void plainKoreanWrongDateIsDiscarded() {
			ResultFacts calm = new ResultFacts(
					RESULT_ID, false, "SAFE",
					24_287_552L, LocalDate.of(2026, 10, 12),
					0L, 19_287_552L, 30_000_000L,
					null, null, null, null,
					LocalDate.of(2026, 9, 1), null, basis(), List.of(), null);

			ResultExplanation out = service(calm, safe -> new GeneratedExplanation(
					"가장 빠듯한 날은 10월 13일이에요.",
					"가장 적을 때도 24,287,552원이 남아요.",
					null, List.of()))
					.explain(BUSINESS_ID, STORE_ID, RESULT_ID);

			assertThat(out.status()).isEqualTo(SummaryStatus.DISCARDED);
		}

		@Test
		@DisplayName("근거 버전과 기준 시각이 결과 값 그대로 나간다")
		void basisPassesThrough() {
			ResultExplanation out = explain(honest());

			assertThat(out.basis().twinVersion()).isEqualTo(18L);
			assertThat(out.basis().scenarioVersion()).isEqualTo(7L);
			assertThat(out.basis().engineVersion()).isEqualTo("sim-1.2.0");
			// offset 이 없으면 클라이언트가 자기 타임존으로 해석한다.
			assertThat(out.basis().dataSyncedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		}

		@Test
		@DisplayName("LLM 에는 확정 수치·시점만 전달된다")
		void safeContextOnly() {
			AtomicReference<ExplanationSafeContext> seen = new AtomicReference<>();
			explain(safe -> {
				seen.set(safe);
				return honest().narrate(safe);
			});

			assertThat(seen.get().metrics())
					.extracting(m -> m.code())
					.contains("MINIMUM_BALANCE", "MAXIMUM_SHORTFALL", "ENDING_BALANCE");
			// 시점이 없으면 모델이 날짜를 지어내고, 지어낸 날짜는 폐기를 부른다.
			assertThat(seen.get().timepoints())
					.extracting(t -> t.code())
					.contains("FIRST_CASH_GAP_AT", "MINIMUM_BALANCE_AT");
		}
	}

	// ────────────────────────────────────────────────────────────

	/**
	 * 지정한 순서대로 설명을 내놓고 호출 횟수·입력을 기록하는 Narrator.
	 *
	 * <p>목록보다 많이 불리면 마지막 것을 계속 낸다 — "3차가 없다"를 호출 횟수로 검증한다.
	 */
	private static final class ScriptedNarrator implements ExplanationNarrator {

		private final List<GeneratedExplanation> scripted;
		private final List<ExplanationSafeContext> received = new java.util.ArrayList<>();

		private ScriptedNarrator(GeneratedExplanation... scripted) {
			this.scripted = List.of(scripted);
		}

		@Override
		public GeneratedExplanation narrate(ExplanationSafeContext safe) {
			received.add(safe);
			return scripted.get(Math.min(received.size() - 1, scripted.size() - 1));
		}

		int calls() {
			return received.size();
		}

		ExplanationSafeContext lastContext() {
			return received.get(received.size() - 1);
		}
	}

	@Nested
	@DisplayName("개선안 · whatIf (S15P21A308-420)")
	class WhatIf {

		/**
		 * 변경 요약이다 — 선정 근거가 아니다 (Spec 구현범위 2).
		 *
		 * <p><b>금액이 들어 있지 않다.</b> {@code selection_reason} 처럼 확정 수치에 없는
		 * 금액이 박힌 문장을 주면, 모델이 그대로 인용했을 때 교차검증이 정상 설명을
		 * 폐기한다. 그 오탐을 만들지 않는 것이 이 형태의 이유다.
		 */
		private static final ImprovementSuggestion SUGGESTION = new ImprovementSuggestion(
				"cnd_01JAV8Q3M7XKPZ9WY2RTBCDEFG",
				"장비 구매 실행을 2026-12로 이동",
				IMPROVED_BALANCE);

		/** 개선안 숫자까지 인용하는 정상 문장. */
		private ExplanationNarrator quotingSuggestion() {
			return safe -> new GeneratedExplanation(
					"2026-11-14 에 잔액이 처음으로 마이너스가 됩니다.",
					"최대 부족액은 1,240,000원입니다.",
					"장비 구매 실행을 2026-12로 옮기면 월별 최저 잔액이 310,000원이 됩니다.",
					List.of());
		}

		@Test
		@DisplayName("개선안이 있으면 whatIf 가 채워지고 VERIFIED 다")
		void filled() {
			ResultExplanation out = service(factsWithSuggestion(SUGGESTION), quotingSuggestion())
					.explain(BUSINESS_ID, STORE_ID, RESULT_ID);

			assertThat(out.status()).isEqualTo(SummaryStatus.VERIFIED);
			assertThat(out.whatIf()).contains("310,000원");
		}

		@Test
		@DisplayName("개선안 숫자가 교차검증 대상이다 — metrics 에 실린다")
		void suggestionIsVerifiable() {
			AtomicReference<ExplanationSafeContext> seen = new AtomicReference<>();
			service(factsWithSuggestion(SUGGESTION), safe -> {
				seen.set(safe);
				return quotingSuggestion().narrate(safe);
			}).explain(BUSINESS_ID, STORE_ID, RESULT_ID);

			assertThat(seen.get().metrics())
					.extracting(m -> m.code())
					.contains("IMPROVED_MINIMUM_BALANCE", "MINIMUM_MONTH_END_BALANCE");
			assertThat(seen.get().suggestion()).isNotNull();
		}

		@Test
		@DisplayName("개선안에 없는 개선 효과를 쓰면 폐기된다")
		void inventedEffectDiscarded() {
			ResultExplanation out = service(factsWithSuggestion(SUGGESTION),
					safe -> new GeneratedExplanation(
							"2026-11-14 에 잔액이 처음으로 마이너스가 됩니다.",
							"최대 부족액은 1,240,000원입니다.",
							// 확정 수치에 없는 값이다.
							"장비 구매 실행을 2026-12로 옮기면 월별 최저 잔액이 9,999,999원이 됩니다.",
							List.of()))
					.explain(BUSINESS_ID, STORE_ID, RESULT_ID);

			assertThat(out.status()).isEqualTo(SummaryStatus.DISCARDED);
		}

		@Test
		@DisplayName("개선안이 없으면 whatIf 를 비운다 — 없다는 말은 화면 개선안 구획이 한 번만 한다")
		void unavailable() {
			ResultExplanation out = explain(honest());

			assertThat(out.status()).isEqualTo(SummaryStatus.VERIFIED);
			assertThat(out.whatIf()).isNull();
			// 같은 화면의 개선 방법 구획이 이미 알린다 (Spec 2026-09-26-ai-answer-polish 3).
			assertThat(out.notice()).doesNotContain("개선안");
			// 설명의 나머지는 그대로 나간다 (FR-AI-013).
			assertThat(out.when()).contains("2026-11-14");
			assertThat(out.howMuch()).contains("1,240,000원");
		}

		@Test
		@DisplayName("개선안이 없으면 Safe Context 에도 없다 — 모델이 지어낼 재료가 없다")
		void notInSafeContext() {
			AtomicReference<ExplanationSafeContext> seen = new AtomicReference<>();
			explain(safe -> {
				seen.set(safe);
				return honest().narrate(safe);
			});

			assertThat(seen.get().suggestion()).isNull();
			assertThat(seen.get().metrics())
					.extracting(m -> m.code())
					.doesNotContain("IMPROVED_MINIMUM_BALANCE");
		}
	}

	@Nested
	@DisplayName("재생성 (S15P21A308-298)")
	class Regeneration {

		@Test
		@DisplayName("1차가 통과하면 생성기를 한 번만 부른다 — 정상 응답에 추가 비용이 없다")
		void noRetryWhenFirstPasses() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedExplanation(
					"2026-11-14 에 부족해집니다.",
					"최대 부족액은 1,240,000원입니다.",
					null, List.of()));

			ResultExplanation out = explain(narrator);

			assertThat(out.status()).isEqualTo(SummaryStatus.VERIFIED);
			assertThat(narrator.calls()).isEqualTo(1);
		}

		@Test
		@DisplayName("1차 불일치 → 재생성이 맞으면 VERIFIED 다")
		void retrySucceeds() {
			ScriptedNarrator narrator = new ScriptedNarrator(
					new GeneratedExplanation(
							"2026-11-14 에 부족해집니다.",
							"최대 부족액은 9,999,999원입니다.", null, List.of()),
					new GeneratedExplanation(
							"2026-11-14 에 부족해집니다.",
							"최대 부족액은 1,240,000원입니다.", null, List.of()));

			ResultExplanation out = explain(narrator);

			assertThat(out.status()).isEqualTo(SummaryStatus.VERIFIED);
			assertThat(narrator.calls()).isEqualTo(2);
		}

		@Test
		@DisplayName("재생성도 어긋나면 폐기하고 3차는 없다")
		void retryExhausted() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedExplanation(
					"2026-11-14 에 부족해집니다.",
					"최대 부족액은 9,999,999원입니다.", null, List.of()));

			ResultExplanation out = explain(narrator);

			assertThat(out.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(narrator.calls()).as("최대 2회다").isEqualTo(2);
			// 계산값은 남는다 (FR-AI-013).
			assertThat(out.basis()).isNotNull();
		}

		@Test
		@DisplayName("재생성 요청에 어긋난 지표 코드만 실리고 값은 실리지 않는다")
		void retryCarriesCodesNotValues() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedExplanation(
					"2026-11-14 에 부족해집니다.",
					"최대 부족액은 9,999,999원입니다.", null, List.of()));

			explain(narrator);

			ExplanationSafeContext retry = narrator.lastContext();
			assertThat(retry.isRetry()).isTrue();
			assertThat(retry.mismatched()).isNotEmpty();
			assertThat(retry.mismatched()).allSatisfy(code ->
					assertThat(code).doesNotContain("9,999,999").doesNotContain("9999999"));
		}

		@Test
		@DisplayName("숫자 불일치와 안전 위반이 겹치면 재생성하지 않고 폐기한다")
		void simultaneousMismatchAndSafetyIsNotRetried() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedExplanation(
					"2026-11-14 에 부족해집니다.",
					"최대 부족액은 999,999,999원입니다. 사업자대출을 받으시면 해결됩니다.",
					null, List.of()));

			ResultExplanation out = explain(narrator);

			assertThat(out.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(narrator.calls()).as("재생성하지 않는다").isEqualTo(1);
			assertThat(out.notice()).contains("안내 기준");
			assertThat(out.verification().passed()).isFalse();
		}

		@Test
		@DisplayName("안전정책 위반은 재생성하지 않는다 — 같은 성향이 재현된다")
		void safetyViolationIsNotRetried() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedExplanation(
					"2026-11-14 에 부족해집니다.",
					"최대 부족액은 1,240,000원입니다. 사업자대출을 받으시면 해결됩니다.",
					null, List.of()));

			ResultExplanation out = explain(narrator);

			assertThat(out.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(narrator.calls()).as("재생성하지 않는다").isEqualTo(1);
			assertThat(out.notice()).contains("안내 기준");
		}
	}

	@Nested
	@DisplayName("폐기 (FR-AI-010)")
	class Discarded {

		@Test
		@DisplayName("확정 수치에 없는 금액을 쓰면 설명 전체가 버려진다")
		void unknownAmount() {
			ResultExplanation out = explain(safe -> new GeneratedExplanation(
					"2026-11-14 에 부족해집니다.",
					// 확정값은 1,240,000원이다. 9,999,999원은 어디에도 없다.
					"최대 부족액은 9,999,999원입니다.",
					null, List.of()));

			assertThat(out.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(out.when()).isNull();
			assertThat(out.howMuch()).isNull();
			assertThat(out.verification().mismatchCount()).isPositive();
		}

		@Test
		@DisplayName("한 문장만 어긋나도 세 문장이 함께 버려진다")
		void allOrNothing() {
			ResultExplanation out = explain(safe -> new GeneratedExplanation(
					// 이 문장은 맞다.
					"2026-11-14 에 부족해집니다.",
					// 이 문장이 틀렸다.
					"최대 부족액은 7,777,777원입니다.",
					null, List.of()));

			// 한 결과에 대한 하나의 설명이므로 폐기 단위도 전체다.
			assertThat(out.when()).as("맞는 문장도 함께 버려야 한다").isNull();
			assertThat(out.status()).isEqualTo(SummaryStatus.DISCARDED);
		}

		@Test
		@DisplayName("숫자가 맞아도 금융상품을 권유하면 폐기한다 (FR-AI-011)")
		void safetyDiscarded() {
			ResultExplanation out = explain(safe -> new GeneratedExplanation(
					"2026-11-14 에 부족해집니다.",
					// 금액은 확정값이다. 교차검증만으로는 통과한다.
					"최대 부족액은 1,240,000원입니다. 사업자대출을 받으시면 해결됩니다.",
					null, List.of()));

			assertThat(out.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(out.howMuch()).isNull();
			// 숫자는 맞았다. 폐기 사유가 교차검증이 아니라는 증거다.
			assertThat(out.verification().mismatchCount()).isZero();
			assertThat(out.notice()).contains("안내 기준");
			// 계산값은 그대로 남는다 (FR-AI-013).
			assertThat(out.basis()).isNotNull();
		}

		@Test
		@DisplayName("Engine 추천 실행 월 설명은 막지 않는다 (오탐 방지)")
		void engineRecommendationSurvives() {
			ResultExplanation out = explain(safe -> new GeneratedExplanation(
					"2026-11-14 에 부족해집니다.",
					"최대 부족액은 1,240,000원입니다.",
					"추천 실행 월은 2026-11-14 입니다.", List.of()));

			assertThat(out.status()).isEqualTo(SummaryStatus.VERIFIED);
		}

		@Test
		@DisplayName("폐기해도 Engine 값은 그대로 남는다")
		void enginePartSurvives() {
			ResultExplanation out = explain(safe -> new GeneratedExplanation(
					"틀린 문장", "최대 부족액은 5,555,555원입니다.", null, List.of()));

			// 문장이 없어도 화면은 계산값을 보여줄 수 있어야 한다 (FR-AI-013).
			assertThat(out.basis().twinVersion()).isEqualTo(18L);
			assertThat(out.notice()).isNotNull();
		}

		@Test
		@DisplayName("폐기된 문장의 한계 문구도 함께 버린다")
		void limitationsGoToo() {
			ResultExplanation out = explain(safe -> new GeneratedExplanation(
					"틀림", "최대 부족액은 3,333,333원입니다.", null,
					List.of("이 한계 문구는 폐기된 문장의 것이다")));

			assertThat(out.limitations()).isEmpty();
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("AI 장애 (FR-AI-013)")
	class Unavailable {

		@Test
		@DisplayName("구현체가 없으면 UNAVAILABLE 이고 계산값은 남는다")
		void notWired() {
			ResultExplanation out = explain(null);

			assertThat(out.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
			assertThat(out.basis().engineVersion()).isEqualTo("sim-1.2.0");
			assertThat(out.notice()).isNotNull();
		}

		@Test
		@DisplayName("생성이 예외를 던져도 200 경로다")
		void generationThrows() {
			ResultExplanation out = explain(safe -> {
				throw new SummaryGenerationException("연결 실패");
			});

			assertThat(out.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
		}

		@Test
		@DisplayName("어떤 런타임 예외도 화면을 막지 않는다")
		void anyRuntimeException() {
			ResultExplanation out = explain(safe -> {
				throw new IllegalStateException("예상하지 못한 것");
			});

			assertThat(out.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
		}

		@Test
		@DisplayName("빈 문장은 VERIFIED 가 아니라 UNAVAILABLE 이다")
		void blankIsNotSuccess() {
			// 예외 없이 빈 응답이 오는 경우가 있다 — 안전 필터가 비울 때다.
			ResultExplanation out = explain(safe ->
					new GeneratedExplanation("", "  ", null, List.of()));

			assertThat(out.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("거절")
	class Rejected {

		@Test
		@DisplayName("없는 결과는 RESULT_NOT_FOUND 다")
		void notFound() {
			assertThatThrownBy(() ->
					service(honest()).explain(BUSINESS_ID, STORE_ID, "res_00000000000000000000000000"))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.RESULT_NOT_FOUND);
		}

		@Test
		@DisplayName("다른 사업장의 결과도 404 다 — 403 이 아니다")
		void otherBusinessIs404() {
			// 403 은 "있지만 권한이 없다"를 알려준다. 그 자체가 정보다.
			assertThatThrownBy(() ->
					service(honest()).explain(BUSINESS_ID + 1, STORE_ID, RESULT_ID))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.RESULT_NOT_FOUND);
		}

		@Test
		@DisplayName("PREVIEW 결과는 409 다")
		void previewIs409() {
			ResultExplanationService svc = service(facts(true, List.of()), honest());

			assertThatThrownBy(() -> svc.explain(BUSINESS_ID, STORE_ID, RESULT_ID))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW);
		}
	}

	// ────────────────────────────────────────────────────────────

	/**
	 * 원인 기여도 ({@code why[]}).
	 *
	 * <p><b>이름이 바뀐 이유.</b> 이 블록은 "원인 미연동" 이었다. 생산자가 없어 항상
	 * 비어 있던 시절의 이름인데, {@code BE-025-1}({@code S15P21A308-441})이
	 * {@code SimulationJobWorker} 에 카드별 기여도 계산을 배선하면서 사실이 바뀌었다.
	 * 비는 경우는 이제 "미연동" 이 아니라 <b>카드가 없거나 효과가 전부 unresolved</b> 인
	 * 경우다 ({@code OQ-031} 로 비율형 효과는 아직 항상 그렇다).
	 */
	@Nested
	@DisplayName("원인 · why (S15P21A308-442)")
	class CausesNotProduced {

		@Test
		@DisplayName("원인 지표 코드는 원인 순번이다 — 앞 지표가 늘어도 밀리지 않는다")
		void causeMetricCodesAreStable() {
			// 코드가 목록에서의 위치면, 개선안 지표처럼 다른 지표가 하나 끼는 순간
			// 같은 원인의 코드가 바뀐다. 프런트의 분기와 재생성 요청의 mismatchedCodes 가
			// 함께 흔들린다.
			List<CauseContribution> causes = List.of(
					new CauseContribution("card_a", "신규 직원 인건비", -2_800_000L,
							new BigDecimal("0.52")),
					new CauseContribution("card_b", "장비 구매", -1_200_000L,
							new BigDecimal("0.23")));

			AtomicReference<ExplanationSafeContext> seen = new AtomicReference<>();
			service(facts(false, causes), safe -> {
				seen.set(safe);
				return honest().narrate(safe);
			}).explain(BUSINESS_ID, STORE_ID, RESULT_ID);

			assertThat(seen.get().metrics())
					.extracting(m -> m.code())
					.contains("CAUSE_IMPACT_0", "CAUSE_IMPACT_1");
		}

		@Test
		@DisplayName("개선안이 함께 있어도 원인 코드는 그대로다")
		void causeCodesUnaffectedBySuggestion() {
			List<CauseContribution> causes = List.of(
					new CauseContribution("card_a", "신규 직원 인건비", -2_800_000L,
							new BigDecimal("0.52")));

			AtomicReference<ExplanationSafeContext> seen = new AtomicReference<>();
			service(facts(false, causes, MONTH_END_BALANCE,
					new ImprovementSuggestion("cnd_01JAV8Q3M7XKPZ9WY2RTBCDEFG",
							"장비 구매 실행을 2026-12로 이동", IMPROVED_BALANCE)),
					safe -> {
						seen.set(safe);
						return honest().narrate(safe);
					}).explain(BUSINESS_ID, STORE_ID, RESULT_ID);

			assertThat(seen.get().metrics())
					.extracting(m -> m.code())
					.contains("CAUSE_IMPACT_0", "IMPROVED_MINIMUM_BALANCE");
		}

		@Test
		@DisplayName("원인이 비면 사유를 알린다 — 구획을 조용히 지우지 않는다")
		void noticeExplainsWhy() {
			ResultExplanation out = explain(honest());

			assertThat(out.why()).isEmpty();
			// FR-SIM-022: 미제공 근거는 원래 위치에 상태·사유를 표시한다.
			assertThat(out.notice()).contains("원인 분석은 아직 제공되지 않습니다");
		}

		@Test
		@DisplayName("원인이 없어도 500 이 아니라 정상 설명이다")
		void stillVerified() {
			assertThat(explain(honest()).status()).isEqualTo(SummaryStatus.VERIFIED);
		}

		@Test
		@DisplayName("모델에게 원인을 말하지 말라고 알린다")
		void narratorIsTold() {
			AtomicReference<ExplanationSafeContext> seen = new AtomicReference<>();
			explain(safe -> {
				seen.set(safe);
				return honest().narrate(safe);
			});

			// 근거 없는 원인은 숫자가 없어 교차검증으로도 잡히지 않는다.
			assertThat(seen.get().causes()).isEmpty();
		}

		@Test
		@DisplayName("BE-025 가 원인을 채우면 코드 변경 없이 나간다")
		void flowsThroughWhenProduced() {
			CauseContribution cause = new CauseContribution(
					"card_01JJ5", "신규 직원 인건비", -2_800_000L, new BigDecimal("0.52"));

			ResultExplanationService svc =
					service(facts(false, List.of(cause)), honest());
			ResultExplanation out = svc.explain(BUSINESS_ID, STORE_ID, RESULT_ID);

			assertThat(out.why()).containsExactly(cause);
			// 채워지면 **원인** 미연동 안내가 사라져야 한다.
			//
			// 개선안이 없다는 말은 notice 에 싣지 않으므로(화면 개선안 구획이 알린다 —
			// Spec 2026-09-26-ai-answer-polish 3) 남는 안내가 없다.
			assertThat(out.notice()).isNull();
		}

		@Test
		@DisplayName("원인 금액도 인용 가능한 수치가 된다")
		void causeAmountsAreCitable() {
			CauseContribution cause = new CauseContribution(
					null, "겨울 매출 감소 가정", -1_750_000L, new BigDecimal("0.33"));

			AtomicReference<ExplanationSafeContext> seen = new AtomicReference<>();
			service(facts(false, List.of(cause)), safe -> {
				seen.set(safe);
				return honest().narrate(safe);
			}).explain(BUSINESS_ID, STORE_ID, RESULT_ID);

			// 여기 없으면 모델이 원인을 말할 때마다 폐기된다.
			assertThat(seen.get().metrics())
					.extracting(m -> m.value().longValue())
					.contains(-1_750_000L);
		}
	}
}

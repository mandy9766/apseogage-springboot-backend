package com.ssafy.apseogage.simulation.ai.cardrecommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.CardRecommendationAssembler;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.CardRecommendationService;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.RecommendationNarrator;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.RecommendationSourceKeys;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.RecommendationTextGuard;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.TwinBasisPort;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardEffectMeaning;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendation;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendationInput;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendationSafeContext;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationBasis;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationSuggestion;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryGenerationException;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@code CARD-10} 정성 추천 서비스.
 *
 * <p>이 클래스가 고정하는 것은 <b>경계를 넘는 판정</b>이다 — AI 계층의 실패가 밖으로 어떤
 * 모양으로 나가는지, Twin 을 확인하지 못했을 때 무엇을 <b>하지 않는지</b>.
 */
class CardRecommendationServiceTest {

	private static final long STORE_ID = 77L;
	private static final int TWIN_VERSION = 14;
	private static final TwinBasisPort.Scope SCOPE = new TwinBasisPort.Scope(10L, 20L, STORE_ID);
	/** 이 요청은 `customTitle` 이라 허용 목록에 `PRESET` 이 없다 (Spec 설계 3). */
	private static final String GENERAL = RecommendationSourceKeys.GENERAL_HYPOTHESIS;

	private static final Instant AS_OF = Instant.parse("2026-09-08T01:00:00Z");

	/** 정해진 결과나 예외를 돌려준다. 호출 횟수를 센다. */
	private static final class FakeNarrator implements RecommendationNarrator {

		private final List<RecommendationSuggestion> result;
		private final RuntimeException error;
		final AtomicInteger calls = new AtomicInteger();

		private FakeNarrator(List<RecommendationSuggestion> result, RuntimeException error) {
			this.result = result;
			this.error = error;
		}

		static FakeNarrator returning(RecommendationSuggestion... suggestions) {
			return new FakeNarrator(List.of(suggestions), null);
		}

		static FakeNarrator failing(RuntimeException error) {
			return new FakeNarrator(List.of(), error);
		}

		@Override
		public List<RecommendationSuggestion> narrate(CardRecommendationSafeContext safe) {
			calls.incrementAndGet();
			if (error != null) {
				throw error;
			}
			return result;
		}
	}

	/** 확인된 Twin 을 돌려준다. */
	private static final class FakeTwin implements TwinBasisPort {

		private final boolean known;
		private final List<String> facts;

		private FakeTwin(boolean known, List<String> facts) {
			this.known = known;
			this.facts = facts;
		}

		static FakeTwin verified(String... facts) {
			return new FakeTwin(true, List.of(facts));
		}

		static FakeTwin unknown() {
			return new FakeTwin(false, List.of());
		}

        @Override
        public Optional<Snapshot> fetch(Scope scope, int twinVersion) {
            return known ? Optional.of(new Snapshot(new RecommendationBasis(twinVersion, AS_OF), facts)) : Optional.empty();
        }

	}

	private static RecommendationSuggestion suggestion(String title, String sourceKey) {
		return new RecommendationSuggestion(
			title, "광고 노출이 늘면 주문이 함께 늘어나는 경우가 있어요.",
			"REVENUE_RATE_CHANGE", "INCREASE", "BASELINE_REVENUE", sourceKey,
			List.of("늘어나는 폭은 직접 입력해 주세요."));
	}

	private static CardRecommendationInput input() {
		return new CardRecommendationInput(
			null, "광고 늘리기",
			List.of(new CardEffectMeaning("ONE_TIME_EXPENSE", "INCREASE", null)),
			TWIN_VERSION, false);
	}

	private static CardRecommendationService service(TwinBasisPort twin, RecommendationNarrator narrator) {
		return new CardRecommendationService(
			new CardRecommendationAssembler(new StaticCardPresetCatalog()),
			new RecommendationTextGuard(),
			new SafetyPolicyGuard(),
			Optional.ofNullable(twin),
			Optional.ofNullable(narrator));
	}

	@Nested
	@DisplayName("입력 검증은 Twin 미연동보다 앞이다")
	class ValidationFirst {

		/**
		 * 2026-09-16 리뷰.
		 *
		 * <p>미연동 분기가 검증보다 앞에 있으면, 포트 구현체가 없는 동안 계약의
		 * {@code 400}·{@code 422} 가 통째로 죽는다. 지금이 바로 그 상태라 이 순서는
		 * "언젠가 문제" 가 아니라 <b>현재 모든 요청</b>에 적용된다.
		 */
		@Test
		@DisplayName("포트가 없어도 형식 위반은 400 이다 — 200 UNAVAILABLE 로 덮지 않는다")
		void validationRunsWithoutPort() {
			CardRecommendationInput broken = new CardRecommendationInput(
				null, null, List.of(), TWIN_VERSION, false);

			assertThatThrownBy(() -> service(null, null).recommend(SCOPE, broken))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
		}

		@Test
		@DisplayName("포트가 없어도 외부 문맥 요청은 422 다")
		void externalContextRejectedWithoutPort() {
			CardRecommendationInput external = new CardRecommendationInput(
				null, "광고 늘리기", List.of(), TWIN_VERSION, true);

			assertThatThrownBy(() -> service(null, null).recommend(SCOPE, external))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.EXTERNAL_CONTEXT_CONSENT_REQUIRED);
		}

		@Test
		@DisplayName("포트가 없어도 twinVersion 누락은 400 이다")
		void missingTwinVersionRejectedWithoutPort() {
			CardRecommendationInput noVersion = new CardRecommendationInput(
				null, "광고 늘리기", List.of(), null, false);

			assertThatThrownBy(() -> service(null, null).recommend(SCOPE, noVersion))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
		}
	}

	@Nested
	@DisplayName("Twin 을 확인하지 못하면 AI 를 부르지 않는다")
	class TwinGate {

		/**
		 * 미연동은 구현 완료가 아니다.
		 *
		 * <p>검증되지 않은 {@code twinVersion} 으로 만든 추천은 "권한이 확인된 매장 맥락"
		 * ({@code FR-SCN-029})이라는 전제를 깨고 {@code context} 가 근거 없는 시점을 가리킨다.
		 */
		@Test
		@DisplayName("포트 미연동이면 AI 호출 없이 UNAVAILABLE 이고 근거 시점이 없다")
		void unwiredPortSkipsTheAi() {
			FakeNarrator narrator = FakeNarrator.returning(suggestion("매출이 늘 수 있어요", GENERAL));

			CardRecommendation result = service(null, narrator).recommend(SCOPE, input());

			assertThat(result.available()).isFalse();
			assertThat(result.basis()).isNull();
			assertThat(narrator.calls.get()).isZero();
		}

		@Test
		@DisplayName("다른 매장의 Twin 버전은 404 이고 AI 를 부르지 않는다")
		void unknownTwinVersionIsNotFound() {
			FakeNarrator narrator = FakeNarrator.returning(suggestion("매출이 늘 수 있어요", GENERAL));

			assertThatThrownBy(() -> service(FakeTwin.unknown(), narrator).recommend(SCOPE, input()))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

			assertThat(narrator.calls.get()).isZero();
		}
	}

	@Nested
	@DisplayName("AI 계층의 실패는 UNAVAILABLE 이다")
	class AiFailure {

		/**
		 * {@code AI-I05} 의 {@code 422}(빈 추천·미지원 유형)를 그대로 올리지 않는다.
		 *
		 * <p>공개 계약의 {@code 422} 는 {@code useExternalContext} 전용이다. 같은 코드로
		 * 내보내면 클라이언트가 "동의가 필요하다" 와 "AI 가 실패했다" 를 구분할 수 없다.
		 */
		@Test
		@DisplayName("AI 의 422 가 UNAVAILABLE 이 된다 — 그대로 올리지 않는다")
		void aiSchemaErrorBecomesUnavailable() {
			FakeNarrator narrator = FakeNarrator.failing(
				new SummaryGenerationException("카드 추천 생성 호출 실패: HttpClientErrorException"));

			CardRecommendation result = service(FakeTwin.verified(), narrator).recommend(SCOPE, input());

			assertThat(result.available()).isFalse();
			// 기준은 확인됐다 — 근거 시점이 채워져 "AI 만 실패" 임이 구분된다.
			assertThat(result.basis()).isNotNull();
		}

		@Test
		@DisplayName("빈 추천도 UNAVAILABLE 이다")
		void emptyDraftIsUnavailable() {
			CardRecommendation result =
				service(FakeTwin.verified(), FakeNarrator.returning()).recommend(SCOPE, input());

			assertThat(result.available()).isFalse();
			assertThat(result.basis()).isNotNull();
		}

		@Test
		@DisplayName("AI 미연동도 UNAVAILABLE 이다 — 기동 실패가 아니다")
		void unwiredNarratorIsUnavailable() {
			assertThat(service(FakeTwin.verified(), null).recommend(SCOPE, input()).available())
				.isFalse();
		}
	}

	@Nested
	@DisplayName("정량 표현이 있으면 응답 전체를 폐기한다")
	class Quantities {

		@Test
		@DisplayName("정성 추천은 통과하고 서버가 가설 문구를 붙인다")
		void qualitativeSuggestionPasses() {
			CardRecommendation result = service(FakeTwin.verified(),
				FakeNarrator.returning(suggestion("매출이 크게 늘 수 있어요", GENERAL)))
				.recommend(SCOPE, input());

			assertThat(result.available()).isTrue();
			assertThat(result.suggestions()).hasSize(1);
			assertThat(result.limitations()).isNotEmpty();
		}

		@Test
		@DisplayName("제목의 숫자는 응답 전체를 폐기한다")
		void digitInTitleDiscardsEverything() {
			assertThat(service(FakeTwin.verified(),
				FakeNarrator.returning(suggestion("매출이 10% 늘 수 있어요", GENERAL)))
				.recommend(SCOPE, input()).available()).isFalse();
		}

		/** 숫자 필드가 없어도 자유 텍스트에는 정량 표현이 들어간다. */
		@Test
		@DisplayName("추천별 한계 문구의 정량 표현도 잡는다")
		void quantityInLimitationsIsCaught() {
			RecommendationSuggestion withQuantity = new RecommendationSuggestion(
				"매출이 늘 수 있어요", "광고가 늘면 그럴 수 있어요.",
				"REVENUE_RATE_CHANGE", "INCREASE", "BASELINE_REVENUE", GENERAL,
				List.of("두 달 안에 효과가 나타나요."));

			assertThat(service(FakeTwin.verified(), FakeNarrator.returning(withQuantity))
				.recommend(SCOPE, input()).available()).isFalse();
		}

		@Test
		@DisplayName("이유 문장의 한국어 수량도 잡는다")
		void koreanQuantityInReasonIsCaught() {
			RecommendationSuggestion doubled = new RecommendationSuggestion(
				"매출이 늘 수 있어요", "주문이 두 배로 늘어날 수 있어요.",
				"REVENUE_RATE_CHANGE", "INCREASE", "BASELINE_REVENUE", GENERAL, List.of());

			assertThat(service(FakeTwin.verified(), FakeNarrator.returning(doubled))
				.recommend(SCOPE, input()).available()).isFalse();
		}

		@Test
		@DisplayName("정도 부사는 통과한다 — 과잉 폐기가 아닌지 함께 고정한다")
		void degreeAdverbsPass() {
			assertThat(service(FakeTwin.verified(),
				FakeNarrator.returning(suggestion("매출이 조금씩 자주 늘 수 있어요", GENERAL)))
				.recommend(SCOPE, input()).available()).isTrue();
		}
	}

	@Nested
	@DisplayName("출처는 고를 수만 있다")
	class Sources {

		@Test
		@DisplayName("전달하지 않은 관찰 사실 키를 고르면 폐기한다")
		void unsentFactKeyIsRejected() {
			// Twin 이 아무 사실도 주지 않았다 — STORE_TWIN 키가 허용 목록에 없다.
			CardRecommendation result = service(FakeTwin.verified(),
				FakeNarrator.returning(suggestion("매출이 늘 수 있어요",
					RecommendationSourceKeys.storeTwin("HAS_SETTLEMENT_FLOW"))))
				.recommend(SCOPE, input());

			assertThat(result.available()).isFalse();
		}

		@Test
		@DisplayName("전달한 사실의 키는 통과한다")
		void sentFactKeyPasses() {
			CardRecommendation result = service(FakeTwin.verified("HAS_SETTLEMENT_FLOW"),
				FakeNarrator.returning(suggestion("정산 흐름이 달라질 수 있어요",
					RecommendationSourceKeys.storeTwin("HAS_SETTLEMENT_FLOW"))))
				.recommend(SCOPE, input());

			assertThat(result.available()).isTrue();
		}

		@Test
		@DisplayName("출처를 빠뜨리면 폐기한다 — 내부 오류가 아니다")
		void missingSourceKeyIsDiscarded() {
			// allowedSourceKeys 는 List.copyOf 라 contains(null) 에서 던지고, 이 판정은
			// narrate 의 try 밖이라 그대로 500 이 된다. AI 실패가 화면을 막으면 안 된다
			// (FR-AI-013, 2026-09-16 리뷰).
			CardRecommendation result = service(FakeTwin.verified(),
				FakeNarrator.returning(suggestion("광고 노출이 늘어요", null)))
				.recommend(SCOPE, input());

			assertThat(result.available()).isFalse();
			assertThat(result.basis()).isNotNull();
		}

		@Test
		@DisplayName("지어낸 출처 키는 폐기한다")
		void inventedSourceKeyIsRejected() {
			assertThat(service(FakeTwin.verified(),
				FakeNarrator.returning(suggestion("매출이 늘 수 있어요", "서울시 통계")))
				.recommend(SCOPE, input()).available()).isFalse();
		}
	}

	@Nested
	@DisplayName("지원 유형만 내보낸다")
	class EffectTypes {

		@Test
		@DisplayName("지원 목록 밖 유형은 응답 전체를 폐기한다 — 유형 없이 내보내지 않는다")
		void unsupportedTypeDiscardsEverything() {
			RecommendationSuggestion unsupported = new RecommendationSuggestion(
				"원가율이 오를 수 있어요", "재료비가 오르면 그럴 수 있어요.",
				"COST_RATE_CHANGE", "INCREASE", "BASELINE_COST_ITEM", GENERAL, List.of());

			assertThat(service(FakeTwin.verified(), FakeNarrator.returning(unsupported))
				.recommend(SCOPE, input()).available()).isFalse();
		}

		@Test
		@DisplayName("지출 비율 변화에 매출 분모를 붙이면 폐기한다")
		void expenseWithRevenueBasisIsRejected() {
			RecommendationSuggestion crossed = new RecommendationSuggestion(
				"운영비가 오를 수 있어요", "광고비가 늘면 그럴 수 있어요.",
				"EXPENSE_RATE_CHANGE", "INCREASE", "BASELINE_REVENUE", GENERAL, List.of());

			assertThat(service(FakeTwin.verified(), FakeNarrator.returning(crossed))
				.recommend(SCOPE, input()).available()).isFalse();
		}
	}

	@Nested
	@DisplayName("외부 문맥은 422 다")
	class ExternalContext {

		@Test
		@DisplayName("useExternalContext=true 는 AI 를 부르지 않고 422 다")
		void externalContextIsRejected() {
			CardRecommendationInput external = new CardRecommendationInput(
				null, "광고 늘리기", List.of(), TWIN_VERSION, true);
			FakeNarrator narrator = FakeNarrator.returning(suggestion("매출이 늘 수 있어요", GENERAL));

			assertThatThrownBy(() -> service(FakeTwin.verified(), narrator).recommend(SCOPE, external))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.EXTERNAL_CONTEXT_CONSENT_REQUIRED);

			assertThat(narrator.calls.get()).isZero();
		}
	}
}

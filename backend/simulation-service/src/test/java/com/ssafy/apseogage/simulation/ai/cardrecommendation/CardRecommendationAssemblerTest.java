package com.ssafy.apseogage.simulation.ai.cardrecommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.CardRecommendationAssembler;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.RecommendationSourceKeys;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardEffectMeaning;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendationInput;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendationSafeContext;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.util.ArrayList;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@code CARD-10} 요청 조립 (`FR-AI-010`, `BR-042`, `NFR-034`).
 *
 * <p>이 클래스가 고정하는 것은 셋이다 — <b>무엇을 거절하는가</b>, <b>출처 키를 어떻게
 * 만드는가</b>, <b>거절할 때 입력값을 흘리지 않는가</b>.
 *
 * <p>여기서 나가는 실패는 전부 <b>AI 를 부르기 전</b>이라 {@code 400} 이다. AI 장애로
 * 인한 {@code 200 UNAVAILABLE} 과 원인이 다르고, 그 구분은
 * {@link CardRecommendationServiceTest} 가 덮는다.
 */
class CardRecommendationAssemblerTest {

	/** 실제 카탈로그를 쓴다 — 프리셋 ID 와 라벨의 대응까지 함께 고정한다. */
	private final CardRecommendationAssembler assembler =
		new CardRecommendationAssembler(new StaticCardPresetCatalog());

	private static final String PRESET_ID = "hire-staff";
	private static final String PRESET_LABEL = "직원 채용";
	private static final int TWIN_VERSION = 14;

	private static CardRecommendationInput preset(CardEffectMeaning... effects) {
		return new CardRecommendationInput(
			PRESET_ID, null, List.of(effects), TWIN_VERSION, null);
	}

	private static CardRecommendationInput custom(String title) {
		return new CardRecommendationInput(null, title, List.of(), TWIN_VERSION, null);
	}

	private static void assertValidationFails(ThrowingCallable call, String field) {
		assertThatThrownBy(call)
			.isInstanceOf(BusinessException.class)
			.extracting(e -> (BusinessException) e)
			.satisfies(e -> {
				assertThat(e.errorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
				assertThat(e.details()).singleElement()
					.satisfies(detail -> assertThat(detail.field()).isEqualTo(field));
			});
	}

	@Nested
	@DisplayName("제목 — 프리셋과 직접 입력 중 하나다")
	class Title {

		@Test
		@DisplayName("프리셋은 ID 가 아니라 한국어 라벨로 옮긴다 — 원문을 프롬프트에 싣지 않는다")
		void presetBecomesLabel() {
			CardRecommendationSafeContext context = assembler.assemble(preset(), List.of());

			assertThat(context.presetLabel()).isEqualTo(PRESET_LABEL);
			assertThat(context.customTitle()).isNull();
		}

		@Test
		@DisplayName("직접 입력은 앞뒤 공백을 떼고 그대로 쓴다")
		void customTitleIsStripped() {
			CardRecommendationSafeContext context =
				assembler.assemble(custom("  키오스크 도입  "), List.of());

			assertThat(context.customTitle()).isEqualTo("키오스크 도입");
			assertThat(context.presetLabel()).isNull();
		}

		@Test
		@DisplayName("둘 다 오면 400 이다 — 무엇에 대한 추천인지 정해지지 않는다")
		void bothIsRejected() {
			CardRecommendationInput input = new CardRecommendationInput(
				PRESET_ID, "키오스크 도입", List.of(), TWIN_VERSION, null);

			assertValidationFails(() -> assembler.assemble(input, List.of()), "presetId");
		}

		@Test
		@DisplayName("둘 다 없으면 400 이다")
		void neitherIsRejected() {
			assertValidationFails(() -> assembler.assemble(custom(null), List.of()), "presetId");
		}

		@Test
		@DisplayName("공백뿐인 제목은 없는 것으로 본다 — 400")
		void blankTitleIsRejected() {
			assertValidationFails(() -> assembler.assemble(custom("   "), List.of()), "presetId");
		}

		@Test
		@DisplayName("모르는 프리셋은 400 이다 — 라벨 없이 보내면 모델이 일반론을 지어낸다")
		void unknownPresetIsRejected() {
			CardRecommendationInput input = new CardRecommendationInput(
				"없는-프리셋", null, List.of(), TWIN_VERSION, null);

			assertValidationFails(() -> assembler.assemble(input, List.of()), "presetId");
		}

		@Test
		@DisplayName("제목이 100 자를 넘으면 400 이다")
		void tooLongTitleIsRejected() {
			assertValidationFails(
				() -> assembler.assemble(custom("가".repeat(101)), List.of()), "customTitle");
		}

		@Test
		@DisplayName("정확히 100 자는 통과한다 — 경계를 막지 않는다")
		void boundaryTitlePasses() {
			CardRecommendationSafeContext context =
				assembler.assemble(custom("가".repeat(100)), List.of());

			assertThat(context.customTitle()).hasSize(100);
		}
	}

	@Nested
	@DisplayName("Twin 버전")
	class TwinVersion {

		@Test
		@DisplayName("없으면 400 이다")
		void nullIsRejected() {
			CardRecommendationInput input =
				new CardRecommendationInput(PRESET_ID, null, List.of(), null, null);

			assertValidationFails(() -> assembler.assemble(input, List.of()), "twinVersion");
		}

		@Test
		@DisplayName("0 이하는 400 이다")
		void nonPositiveIsRejected() {
			CardRecommendationInput input =
				new CardRecommendationInput(PRESET_ID, null, List.of(), 0, null);

			assertValidationFails(() -> assembler.assemble(input, List.of()), "twinVersion");
		}
	}

	@Nested
	@DisplayName("외부 문맥")
	class ExternalContext {

		@Test
		@DisplayName("요청하면 422 다 — 조용히 false 로 처리하면 반영된 줄 안다")
		void requestingExternalContextIsRejected() {
			CardRecommendationInput input = new CardRecommendationInput(
				PRESET_ID, null, List.of(), TWIN_VERSION, true);

			assertThatThrownBy(() -> assembler.assemble(input, List.of()))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.EXTERNAL_CONTEXT_CONSENT_REQUIRED);
		}

		@Test
		@DisplayName("false 와 미지정은 통과한다")
		void falseAndAbsentPass() {
			assertThat(assembler.assemble(
				new CardRecommendationInput(PRESET_ID, null, List.of(), TWIN_VERSION, false),
				List.of())).isNotNull();
			assertThat(assembler.assemble(preset(), List.of())).isNotNull();
		}
	}

	@Nested
	@DisplayName("직접 효과")
	class DirectEffects {

		@Test
		@DisplayName("미입력이 기본이다 — CARD-10 은 입력 전 후보 안내다")
		void emptyIsDefault() {
			assertThat(assembler.assemble(preset(), List.of()).effects()).isEmpty();
		}

		@Test
		@DisplayName("지원하지 않는 유형은 400 이다 — 생략하면 열 효과 폼이 없다")
		void unsupportedTypeIsRejected() {
			assertValidationFails(
				() -> assembler.assemble(
					preset(new CardEffectMeaning("LOAN_DRAWDOWN", "INCREASE", null)), List.of()),
				"directEffects[0].effectType");
		}

		@Test
		@DisplayName("허용되지 않은 증감은 400 이다")
		void unknownDirectionIsRejected() {
			assertValidationFails(
				() -> assembler.assemble(
					preset(new CardEffectMeaning("ONE_TIME_EXPENSE", "UP", null)), List.of()),
				"directEffects[0].direction");
		}

		@Test
		@DisplayName("증감이 없으면 400 이다 — NullPointerException 이 아니다")
		void nullDirectionIsRejected() {
			// Set.of 는 contains(null) 에서 던진다. 500 이 되면 계약의 400 이 죽는다
			// (2026-09-16 리뷰).
			assertValidationFails(
				() -> assembler.assemble(
					preset(new CardEffectMeaning("ONE_TIME_EXPENSE", null, null)), List.of()),
				"directEffects[0].direction");
		}

		@Test
		@DisplayName("목록 안의 null 은 400 이다")
		void nullElementIsRejected() {
			List<CardEffectMeaning> effects = new ArrayList<>();
			effects.add(null);
			CardRecommendationInput input = new CardRecommendationInput(
				PRESET_ID, null, effects, TWIN_VERSION, null);

			assertValidationFails(() -> assembler.assemble(input, List.of()), "directEffects[0]");
		}

		@Test
		@DisplayName("어긋난 자리를 색인으로 가리킨다 — 두 번째 효과면 [1] 이다")
		void indexPointsAtTheOffendingElement() {
			assertValidationFails(
				() -> assembler.assemble(preset(
					new CardEffectMeaning("ONE_TIME_EXPENSE", "INCREASE", null),
					new CardEffectMeaning("ONE_TIME_EXPENSE", "SIDEWAYS", null)), List.of()),
				"directEffects[1].direction");
		}
	}

	@Nested
	@DisplayName("비율 효과의 분모")
	class RateBasis {

		@Test
		@DisplayName("비율 효과는 분모가 필요하다")
		void rateEffectNeedsBasis() {
			assertValidationFails(
				() -> assembler.assemble(
					preset(new CardEffectMeaning("REVENUE_RATE_CHANGE", "INCREASE", null)),
					List.of()),
				"directEffects[0].rateBasis");
		}

		@Test
		@DisplayName("계약 밖의 분모는 400 이다")
		void unknownBasisIsRejected() {
			assertValidationFails(
				() -> assembler.assemble(
					preset(new CardEffectMeaning(
						"REVENUE_RATE_CHANGE", "INCREASE", "BASELINE_FOOTFALL")),
					List.of()),
				"directEffects[0].rateBasis");
		}

		@Test
		@DisplayName("지출 비율 변화의 분모는 매출이 될 수 없다 — 효과 공통 계약의 교차 규칙")
		void expenseRateCannotUseRevenueBasis() {
			assertValidationFails(
				() -> assembler.assemble(
					preset(new CardEffectMeaning(
						"EXPENSE_RATE_CHANGE", "INCREASE", "BASELINE_REVENUE")),
					List.of()),
				"directEffects[0].rateBasis");
		}

		@Test
		@DisplayName("지출 비율 변화는 운영비·비용 항목을 분모로 쓴다")
		void expenseRateAcceptsExpenseBasis() {
			CardRecommendationSafeContext context = assembler.assemble(
				preset(new CardEffectMeaning(
					"EXPENSE_RATE_CHANGE", "DECREASE", "BASELINE_OPERATING_EXPENSE")),
				List.of());

			assertThat(context.effects()).hasSize(1);
		}

		@Test
		@DisplayName("비율이 아닌 효과가 분모를 가지면 400 이다")
		void nonRateEffectCannotHaveBasis() {
			assertValidationFails(
				() -> assembler.assemble(
					preset(new CardEffectMeaning(
						"ONE_TIME_EXPENSE", "INCREASE", "BASELINE_REVENUE")),
					List.of()),
				"directEffects[0].rateBasis");
		}
	}

	@Nested
	@DisplayName("출처 키 — 전달한 사실마다 만든다")
	class SourceKeys {

		@Test
		@DisplayName("프리셋 요청은 PRESET 을 고를 수 있다")
		void presetRequestAllowsPresetKey() {
			CardRecommendationSafeContext context = assembler.assemble(preset(), List.of());

			assertThat(context.allowedSourceKeys())
				.containsExactly(
					RecommendationSourceKeys.PRESET,
					RecommendationSourceKeys.GENERAL_HYPOTHESIS);
		}

		@Test
		@DisplayName("직접 입력 요청에는 PRESET 이 없다")
		void customRequestHasNoPresetKey() {
			CardRecommendationSafeContext context =
				assembler.assemble(custom("키오스크 도입"), List.of());

			assertThat(context.allowedSourceKeys())
				.containsExactly(RecommendationSourceKeys.GENERAL_HYPOTHESIS);
		}

		@Test
		@DisplayName("관찰 사실마다 키를 하나씩 만든다 — 하나로 묶으면 일반 가설에 매장 근거가 붙는다")
		void eachFactBecomesItsOwnKey() {
			CardRecommendationSafeContext context =
				assembler.assemble(preset(), List.of("카드 정산 흐름이 있음", "주말 매출 비중이 큼"));

			assertThat(context.allowedSourceKeys()).containsExactly(
				RecommendationSourceKeys.PRESET,
				RecommendationSourceKeys.storeTwin("카드 정산 흐름이 있음"),
				RecommendationSourceKeys.storeTwin("주말 매출 비중이 큼"),
				RecommendationSourceKeys.GENERAL_HYPOTHESIS);
		}

		@Test
		@DisplayName("Twin 미연동이어도 일반 가설로 추천은 만들 수 있다")
		void generalHypothesisAlwaysRemains() {
			CardRecommendationSafeContext context = assembler.assemble(preset(), List.of());

			assertThat(context.allowedSourceKeys())
				.contains(RecommendationSourceKeys.GENERAL_HYPOTHESIS);
			assertThat(context.twinFacts()).isEmpty();
		}
	}

	@Nested
	@DisplayName("입력값을 흘리지 않는다 (NFR-034)")
	class NoLeak {

		@Test
		@DisplayName("거절 사유에 어긋난 값을 담지 않는다 — 오류 응답은 로그로도 남는다")
		void fieldErrorCarriesNoValue() {
			assertThatThrownBy(() -> assembler.assemble(custom("가".repeat(101)), List.of()))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).details())
				.satisfies(details -> assertThat(details)
					.allSatisfy(detail -> assertThat(detail.value()).isNull()));
		}

		@Test
		@DisplayName("모르는 프리셋 ID 도 사유에 담기지 않는다")
		void unknownPresetIdIsNotEchoed() {
			String secret = "사용자가-넣은-원문";
			CardRecommendationInput input =
				new CardRecommendationInput(secret, null, List.of(), TWIN_VERSION, null);

			assertThatThrownBy(() -> assembler.assemble(input, List.of()))
				.isInstanceOf(BusinessException.class)
				.satisfies(e -> {
					BusinessException business = (BusinessException) e;
					assertThat(business.details())
						.allSatisfy(detail -> assertThat(detail.value()).isNull());
					assertThat(business.details())
						.noneSatisfy(detail -> assertThat(detail.reason()).contains(secret));
				});
		}
	}

	@Nested
	@DisplayName("요청 자체가 없을 때")
	class MissingBody {

		@Test
		@DisplayName("본문이 null 이면 400 이다")
		void nullInputIsRejected() {
			assertValidationFails(() -> assembler.assemble(null, List.of()), "body");
		}

		@Test
		@DisplayName("효과 목록이 null 이면 미입력으로 본다")
		void nullEffectListIsTreatedAsEmpty() {
			CardRecommendationInput input = new CardRecommendationInput(
				PRESET_ID, null, null, TWIN_VERSION, null);

			assertThat(assembler.assemble(input, List.of()).effects()).isEmpty();
		}
	}
}

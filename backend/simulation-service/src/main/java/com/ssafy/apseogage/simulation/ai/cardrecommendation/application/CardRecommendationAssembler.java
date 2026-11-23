package com.ssafy.apseogage.simulation.ai.cardrecommendation.application;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardEffectMeaning;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendationInput;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendationSafeContext;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.SupportedEffectType;
import com.ssafy.apseogage.simulation.card.domain.CardPreset;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.error.ErrorResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 요청을 검증하고 Safe Context 를 만든다.
 *
 * <p><b>AI 를 부르기 전 단계라 실패는 {@code 400} 이다</b> — AI 장애로 인한
 * {@code 200 UNAVAILABLE} 과 원인이 다르다.
 *
 * <p>어긋난 값을 오류 응답에 담지 않는다 ({@code FieldError.of} 는 {@code value} 를
 * {@code null} 로 둔다). 그 응답은 로그로도 남고, 남기면 로그가 곧 입력 기록이 된다
 * ({@code NFR-034}).
 */
@Component
public class CardRecommendationAssembler {

	private static final int MAX_TITLE_LENGTH = 100;
	private static final Set<String> DIRECTIONS = Set.of("INCREASE", "DECREASE");
	private static final Set<String> RATE_BASES =
			Set.of("BASELINE_REVENUE", "BASELINE_OPERATING_EXPENSE", "BASELINE_COST_ITEM");

	private final StaticCardPresetCatalog presets;

	public CardRecommendationAssembler(StaticCardPresetCatalog presets) {
		this.presets = presets;
	}

	/**
	 * 검증하고 Safe Context 를 만든다.
	 *
	 * @param twinFacts Twin 에서 확인한 관찰 라벨. 미연동이면 빈 목록
	 * @throws BusinessException {@code VALIDATION_ERROR} — 형식 위반.
	 *                           {@code EXTERNAL_CONTEXT_CONSENT_REQUIRED} — 외부 문맥 요청
	 */
	public CardRecommendationSafeContext assemble(CardRecommendationInput input, List<String> twinFacts) {
		if (input == null) {
			throw invalid("body", "요청 본문이 필요하다");
		}

		// 외부 자료 이용 동의·허용 출처 계약이 아직 없다. 조용히 false 로 처리하면
		// true 를 보낸 클라이언트가 외부 자료가 반영됐다고 오해한다 (Spec 설계 7).
		if (Boolean.TRUE.equals(input.useExternalContext())) {
			throw new BusinessException(ErrorCode.EXTERNAL_CONTEXT_CONSENT_REQUIRED);
		}

		String presetLabel = presetLabel(input.presetId());
		String customTitle = customTitle(input.customTitle());
		if ((presetLabel == null) == (customTitle == null)) {
			throw invalid("presetId", "presetId 또는 customTitle 중 하나만 필요하다");
		}

		if (input.twinVersion() == null || input.twinVersion() < 1) {
			throw invalid("twinVersion", "1 이상이어야 한다");
		}

		List<CardEffectMeaning> effects = effects(input.directEffects());

		return new CardRecommendationSafeContext(
				presetLabel, customTitle, effects, twinFacts,
				RecommendationSourceKeys.allowed(presetLabel != null, twinFacts));
	}

	/**
	 * 프리셋의 한국어 라벨.
	 *
	 * <p>모르는 {@code presetId} 는 거절한다 — 원문을 프롬프트에 실으면 사용자 입력이
	 * 프롬프트 본문이 되고({@code NFR-034}), 라벨 없이 보내면 모델이 무엇에 대한 추천인지
	 * 모른 채 일반론을 지어낸다.
	 */
	private String presetLabel(String presetId) {
		if (presetId == null || presetId.isBlank()) {
			return null;
		}
		Optional<CardPreset> preset = presets.find(presetId);
		if (preset.isEmpty()) {
			throw invalid("presetId", "없는 프리셋이다");
		}
		return preset.get().title();
	}

	private static String customTitle(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		String trimmed = raw.strip();
		if (trimmed.length() > MAX_TITLE_LENGTH) {
			throw invalid("customTitle", MAX_TITLE_LENGTH + "자 이하여야 한다");
		}
		return trimmed;
	}

	/**
	 * 확인된 직접 효과의 뜻.
	 *
	 * <p>미입력({@code []})이 기본이다 — {@code CARD-10} 은 입력 <b>전</b> 후보 안내다.
	 */
	private static List<CardEffectMeaning> effects(List<CardEffectMeaning> raw) {
		if (raw == null || raw.isEmpty()) {
			return List.of();
		}
		List<CardEffectMeaning> checked = new ArrayList<>();
		for (int i = 0; i < raw.size(); i++) {
			CardEffectMeaning effect = raw.get(i);
			String path = "directEffects[" + i + "]";
			if (effect == null) {
				throw invalid(path, "값이 없다");
			}
			if (!SupportedEffectType.supports(effect.effectType())) {
				throw invalid(path + ".effectType", "지원하지 않는 유형이다");
			}
			// null 을 먼저 거른다. DIRECTIONS 는 Set.of 라 contains(null) 에서
			// NullPointerException 을 던져, 방향을 빠뜨린 요청이 400 이 아니라 500 이 됐다.
			// SupportedEffectType.supports 와 같은 규약이다 (2026-09-16 리뷰).
			if (effect.direction() == null || !DIRECTIONS.contains(effect.direction())) {
				throw invalid(path + ".direction", "허용되지 않은 값이다");
			}
			rateBasis(effect, path);
			checked.add(effect);
		}
		return List.copyOf(checked);
	}

	/** 비율 효과는 분모가 필요하고, 비율이 아닌 효과는 갖지 않는다. */
	private static void rateBasis(CardEffectMeaning effect, String path) {
		boolean needs = SupportedEffectType.needsRateBasis(effect.effectType());
		String basis = effect.rateBasis();
		if (needs) {
			if (basis == null || !RATE_BASES.contains(basis)) {
				throw invalid(path + ".rateBasis", "비율 효과는 계약이 정한 분모가 필요하다");
			}
			// 효과 공통 계약의 교차 규칙. 지출 비율 변화의 분모는 매출이 아니다.
			if ("EXPENSE_RATE_CHANGE".equals(effect.effectType())
					&& "BASELINE_REVENUE".equals(basis)) {
				throw invalid(path + ".rateBasis", "지출 비율 변화의 분모가 될 수 없다");
			}
		} else if (basis != null) {
			throw invalid(path + ".rateBasis", "비율이 아닌 효과는 분모를 갖지 않는다");
		}
	}

	private static BusinessException invalid(String field, String reason) {
		return new BusinessException(ErrorCode.VALIDATION_ERROR,
				List.of(ErrorResponse.FieldError.of(field, reason)));
	}
}

package com.ssafy.apseogage.simulation.ai.cardrecommendation.application;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendation;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendationInput;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendationSafeContext;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationBasis;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationSuggestion;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.SupportedEffectType;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 입력 전 카드의 정성 나비효과 후보를 조립한다 ({@code CARD-10} · {@code S15P21A308-445}).
 *
 * <pre>
 * 검증 → Twin 확인 → Safe Context → 생성 → 정량 표현 → 지원 유형 → 출처 → 안전정책 → 판정
 * </pre>
 *
 * <p><b>Twin 을 확인하지 못하면 AI 를 부르지 않는다.</b> 검증되지 않은 {@code twinVersion}
 * 으로 만든 추천은 "권한이 확인된 매장 맥락"({@code FR-SCN-029})이라는 전제를 깨고,
 * 응답의 {@code context} 가 근거 없는 시점을 가리키게 된다.
 *
 * <p><b>AI 계층의 실패는 전부 {@code UNAVAILABLE} 이다.</b> {@code AI-I05} 가 빈 추천과
 * 미지원 유형을 {@code 422} 로 돌려주지만 그것을 밖으로 올리지 않는다 — 공개 계약의
 * {@code 422} 는 {@code useExternalContext} 전용이다. 같은 코드로 내보내면 클라이언트가
 * "동의가 필요하다" 와 "AI 가 실패했다" 를 구분할 수 없다.
 *
 * <p><b>저장하지 않는다.</b> 트랜잭션 경계가 없고 멱등성 키도 두지 않는다.
 */
@Service
public class CardRecommendationService {

	private static final Logger log = LoggerFactory.getLogger(CardRecommendationService.class);

	/** 서버가 붙이는 한계 문구. 추천의 미래 효과는 언제나 가설이다 (`BR-042`). */
	private static final String HYPOTHESIS_NOTICE =
			"실제로 그렇게 될지는 아직 계산하지 않았어요. 값과 기간은 직접 입력해 주세요.";

	private static final String NO_BASIS_NOTICE = "매장 기준 정보를 아직 확인할 수 없어요.";
	private static final String AI_UNAVAILABLE_NOTICE = "지금은 추천을 만들지 못했어요. 직접 입력할 수 있어요.";

	private final CardRecommendationAssembler assembler;
	private final RecommendationTextGuard textGuard;
	private final SafetyPolicyGuard safetyGuard;
	private final TwinBasisPort twinBasis;
	private final RecommendationNarrator narrator;

	public CardRecommendationService(
		CardRecommendationAssembler assembler,
		RecommendationTextGuard textGuard,
		SafetyPolicyGuard safetyGuard,
		Optional<TwinBasisPort> twinBasis,
		Optional<RecommendationNarrator> narrator) {

		this.assembler = assembler;
		this.textGuard = textGuard;
		this.safetyGuard = safetyGuard;
		this.twinBasis = twinBasis.orElse(null);
		this.narrator = narrator.orElse(null);

		if (this.twinBasis == null) {
			log.info("TwinBasisPort 구현체가 없다. 카드 추천은 AI 를 부르지 않고 UNAVAILABLE 로 "
				+ "응답한다. Financial 연결 설정을 확인한다.");
		}
	}

	/**
	 * 카드 하나의 정성 추천.
	 *
	 * @throws BusinessException {@code VALIDATION_ERROR} · {@code EXTERNAL_CONTEXT_CONSENT_REQUIRED}
	 *                           — AI 를 부르기 전 단계. {@code RESOURCE_NOT_FOUND} — Twin 접근 불가
	 */
	public CardRecommendation recommend(TwinBasisPort.Scope scope, CardRecommendationInput input) {
		// 1. 외부 문맥·형식을 가장 먼저 본다. 형식 오류로 상류를 부르지 않는다.
		//    twinFacts 는 아래에서 채운다.
		//
		//    Twin 미연동 분기보다 앞이어야 한다. 뒤에 두면 포트가 없는 동안 빈 요청도
		//    useExternalContext=true 도 200 UNAVAILABLE 이 되어 계약의 400·422 가 죽는다.
		//    연결 설정이 없는 환경에서도 형식·외부 문맥 검증은 동일하게 적용한다.
		assembler.assemble(input, List.of());

		// 2. Twin 미연동. AI 를 부르지 않는다 — 근거 없는 추천을 만들지 않는다.
		if (twinBasis == null) {
			log.warn("Twin 조회 포트가 없어 추천을 만들지 않는다.");
			return CardRecommendation.unavailable(null, NO_BASIS_NOTICE);
		}

		// 3. Twin 확인. 이 매장의 버전이 아니면 404 다 — 존재 여부를 알려주지 않는다.
		TwinBasisPort.Snapshot snapshot = twinBasis.fetch(scope, input.twinVersion())
				.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

		RecommendationBasis basis = snapshot.basis();
		if (basis == null) {
			return CardRecommendation.unavailable(null, NO_BASIS_NOTICE);
		}

		CardRecommendationSafeContext safe =
				assembler.assemble(input, snapshot.facts());

		// 4. 생성. 구현체가 무엇을 던지든 화면을 막지 않는다.
		List<RecommendationSuggestion> draft;
		try {
			draft = narrator == null ? List.of() : narrator.narrate(safe);
		} catch (RuntimeException e) {
			// 프롬프트·응답 본문은 남기지 않는다. 예외 종류만 남긴다 (NFR-034).
			log.warn("카드 추천 생성 실패. cause={}", e.getClass().getSimpleName());
			return CardRecommendation.unavailable(basis, AI_UNAVAILABLE_NOTICE);
		}

		if (draft == null || draft.isEmpty()) {
			// AI-I05 의 422(빈 추천·미지원 유형)가 여기로 온다. 그대로 올리지 않는다.
			log.warn("카드 추천이 비어 있다. 폐기한다.");
			return CardRecommendation.unavailable(basis, AI_UNAVAILABLE_NOTICE);
		}

		return judge(basis, safe, draft);
	}

	/**
	 * 초안을 판정한다. 하나라도 어긋나면 <b>응답 전체</b>를 버린다.
	 *
	 * <p>부분 수정하지 않는다 — 어긋난 추천만 빼면 남은 것이 검증을 통과했다는 뜻이
	 * 되는데, 같은 생성에서 나온 문장들이라 그 보장이 없다 ({@code FR-AI-010}).
	 */
	private CardRecommendation judge(
			RecommendationBasis basis,
			CardRecommendationSafeContext safe,
			List<RecommendationSuggestion> draft) {

		List<String> allText = new ArrayList<>();
		for (RecommendationSuggestion suggestion : draft) {
			allText.addAll(suggestion.allText());
		}
		// 서버가 붙이는 한계 문구도 같은 검사를 받는다 — 우리가 숫자를 넣지 않았음을
		// 코드가 아니라 검사로 확인한다.
		allText.add(HYPOTHESIS_NOTICE);

		RecommendationTextGuard.Verdict text = textGuard.inspect(allText);
		if (!text.passed()) {
			log.warn("카드 추천에 정량 표현이 있다. 폐기한다. checked={} reasons={}",
				text.checked(), text.reasons());
			return CardRecommendation.unavailable(basis, AI_UNAVAILABLE_NOTICE);
		}

		for (RecommendationSuggestion suggestion : draft) {
			String rejected = shapeProblem(suggestion, safe);
			if (rejected != null) {
				// 어긋난 값이 아니라 사유 종류만 남긴다 (NFR-034).
				log.warn("카드 추천 모양이 계약과 다르다. 폐기한다. reason={}", rejected);
				return CardRecommendation.unavailable(basis, AI_UNAVAILABLE_NOTICE);
			}
		}

		SafetyPolicyGuard.Verdict safety = safetyGuard.inspect(allText);
		if (!safety.passed()) {
			log.warn("카드 추천 안전정책 위반. 폐기한다. reasons={}", safety.reasons());
			return CardRecommendation.unavailable(basis, AI_UNAVAILABLE_NOTICE);
		}

		log.debug("카드 추천 검증 통과. count={} texts={}", draft.size(), text.checked());
		return CardRecommendation.available(basis, draft, List.of(HYPOTHESIS_NOTICE));
	}

	/** 지원 유형·방향·분모·출처 키. 어긋나면 사유 종류를 돌려준다. */
	private static String shapeProblem(
			RecommendationSuggestion suggestion, CardRecommendationSafeContext safe) {

		if (!SupportedEffectType.supports(suggestion.effectType())) {
			// 고른 순간 열 폼이 없다. 유형 없이 내보내지 않는다 (Spec 설계 8).
			return "UNSUPPORTED_EFFECT_TYPE";
		}
		if (!"INCREASE".equals(suggestion.direction()) && !"DECREASE".equals(suggestion.direction())) {
			return "UNKNOWN_DIRECTION";
		}

		boolean needsBasis = SupportedEffectType.needsRateBasis(suggestion.effectType());
		String basis = suggestion.rateBasis();
		if (needsBasis && basis == null) {
			return "MISSING_RATE_BASIS";
		}
		if (!needsBasis && basis != null) {
			return "UNEXPECTED_RATE_BASIS";
		}
		if ("EXPENSE_RATE_CHANGE".equals(suggestion.effectType())
				&& "BASELINE_REVENUE".equals(basis)) {
			return "EXPENSE_WITH_REVENUE_BASIS";
		}

		// 모델은 출처를 고를 수 있고 만들 수 없다. 전달하지 않은 관찰 사실의 키는
		// 목록에 없으므로, 없는 키를 고르면 일반 가설에 매장 근거를 붙인 것이다.
		//
		// null 을 먼저 거른다. allowedSourceKeys 는 List.copyOf 라 contains(null) 에서
		// NullPointerException 을 던지고, 이 판정은 narrate 의 try 밖이라 그대로 500 이
		// 되어 FR-AI-013 이 요구한 "AI 실패가 화면을 막지 않는다" 가 깨진다. 출처를
		// 빠뜨린 응답은 폐기 대상이지 내부 오류가 아니다 (2026-09-16 리뷰에서 같은 부류 발견).
		if (suggestion.sourceKey() == null
				|| !safe.allowedSourceKeys().contains(suggestion.sourceKey())) {
			return "UNKNOWN_SOURCE_KEY";
		}
		return null;
	}
}

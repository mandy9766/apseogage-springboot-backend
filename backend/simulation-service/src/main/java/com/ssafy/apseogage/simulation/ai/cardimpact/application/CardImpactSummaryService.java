package com.ssafy.apseogage.simulation.ai.cardimpact.application;

import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardImpactInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardImpactSummary;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.simulation.ai.summary.application.VerificationResult;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 저장 전 카드의 종합 영향 요약을 조립한다 ({@code CARD-09} · {@code S15P21A308-292}).
 *
 * <pre>
 * 입력 검증 → Safe Context → 생성 → 추출 → 대조 → 안전정책 → 판정
 * </pre>
 *
 * <p>진단 요약·결과 설명과 <b>같은 검증기</b>를 쓴다. 다른 것은 대조 기준의 출처다 —
 * 저쪽은 Engine 이 계산한 값이고 여기는 <b>사용자가 방금 입력한 값</b>이다. 그래서
 * "AI 가 새 금액·날짜·예측값을 생성하지 않는다"({@code FR-SCN-022})가 코드로 강제된다.
 *
 * <p><b>저장하지 않는다.</b> 트랜잭션 경계가 없고 멱등성 키도 두지 않는다. 쓰기가 없어
 * 같은 요청을 두 번 보내도 상태가 달라지지 않는다 (Spec 설계 7).
 *
 * <p><b>재생성하지 않는다.</b> 결과 설명·챗봇은 어긋난 지표 코드를 실어 한 번 더
 * 만들지만 여기서는 하지 않는다 — 무상태 동기 요청이라 클라이언트가 같은 요청을 다시
 * 보내면 되고, 그 사이 중복 상태가 생기지 않는다 (Spec 설계 5). 편집기에서 사용자가
 * 값을 고치는 중에 서버가 20초를 두 번 쓰면 화면이 두 배로 멈춘다.
 *
 * <p><b>AI 장애가 화면을 막지 않는다.</b> 어떤 실패도 예외로 번지지 않고
 * {@code UNAVAILABLE} 판정이 된다. 카드 저장과 Simulation 은 이 경로를 거치지 않으므로
 * 그대로 동작한다 ({@code FR-AI-013}).
 */
@Service
public class CardImpactSummaryService {

	private static final Logger log = LoggerFactory.getLogger(CardImpactSummaryService.class);

	private final CardImpactMetricAssembler assembler;
	private final SummaryVerifier verifier;
	private final SafetyPolicyGuard safetyGuard;

	/**
	 * 기간 주장 대조 (`FR-SCN-022`).
	 *
	 * <p>공용 검증기가 보지 못하는 연·월과 적용 개월을 본다. 이 용도에서만 돈다 —
	 * 공용 추출기를 고치면 챗봇·결과 설명의 정상 문장이 무더기로 폐기된다.
	 */
	private final CardPeriodGuard periodGuard;

	/**
	 * 비율 단위 대조 (`FR-AI-010`).
	 *
	 * <p>{@code RATE} 와 {@code RATE_POINT} 가 같은 {@code PERCENT} 지표가 되고 공유
	 * 추출기가 {@code %} 와 {@code %p} 를 같은 패턴으로 잡아, 숫자는 맞고 단위만 틀린
	 * 문장이 교차검증을 통과한다. 이 용도에서만 돈다.
	 */
	private final CardRateUnitGuard rateUnitGuard;

	/** AI Service 연동 지점. <b>미연동이면 비어 있다.</b> */
	private final CardImpactNarrator narrator;

	public CardImpactSummaryService(
		CardImpactMetricAssembler assembler,
		SummaryVerifier verifier,
		SafetyPolicyGuard safetyGuard,
		CardPeriodGuard periodGuard,
		CardRateUnitGuard rateUnitGuard,
		Optional<CardImpactNarrator> narrator) {

		this.assembler = assembler;
		this.verifier = verifier;
		this.safetyGuard = safetyGuard;
		this.periodGuard = periodGuard;
		this.rateUnitGuard = rateUnitGuard;
		this.narrator = narrator.orElse(null);

		if (this.narrator == null) {
			log.info("CardImpactNarrator 구현체가 없다. 카드 영향 요약은 UNAVAILABLE 로 응답한다. "
				+ "카드 저장과 Simulation 경로는 영향을 받지 않는다.");
		}
	}

	/**
	 * 카드 입력 하나를 요약한다.
	 *
	 * <p>입력 형식 위반만 예외로 나간다 — AI 를 부르기 <b>전</b> 단계이므로
	 * {@code 400} 이고, AI 장애로 인한 {@code 200 UNAVAILABLE} 과 원인이 다르다.
	 *
	 * @throws com.ssafy.apseogage.simulation.common.error.BusinessException
	 *         {@code VALIDATION_ERROR} — 효과·실행 월 형식 또는 범위 위반
	 */
	public CardImpactSummary summarize(CardImpactInput input) {
		// 1. 검증과 확정 수치 조립. 여기서 만든 목록이 인용 가능한 숫자의 전부다.
		CardSafeContext safe = assembler.assemble(input);

		if (narrator == null) {
			return CardImpactSummary.unavailable();
		}

		// 2. 생성. 구현체가 무엇을 던지든 화면을 막지 않는다.
		GeneratedSummary draft;
		try {
			draft = narrator.narrate(safe);
		} catch (RuntimeException e) {
			// 프롬프트·응답 본문은 남기지 않는다. 예외 종류만 남긴다 (NFR-034).
			log.warn("카드 영향 요약 생성 실패. effects={} cause={}",
				safe.effects().size(), e.getClass().getSimpleName());
			return CardImpactSummary.unavailable();
		}

		if (draft == null || draft.isBlank()) {
			// 빈 문장을 정상으로 취급하지 않는다. 안전 필터가 응답을 비우는 경우가 있다.
			log.warn("카드 영향 요약이 비어 있다. effects={}", safe.effects().size());
			return CardImpactSummary.unavailable();
		}

		// 3~4. 추출·대조. 전부 아니면 전무다 (FR-AI-010).
		VerificationResult verification = verifier.verify(draft, safe.metrics());

		// 5. 기간 주장. 공용 검증기가 보지 못하는 연·월과 개월을 여기서 본다.
		CardPeriodGuard.Verdict period = periodGuard.inspect(safe, draft.allSentences());

		// 6. 비율 단위. 공용 추출기가 % 와 %p 를 같게 보므로 여기서 구분한다.
		CardRateUnitGuard.Verdict rateUnit = rateUnitGuard.inspect(safe, draft.allSentences());

		// 7. 안전정책. 숫자가 맞아도 해서는 안 되는 말이 있다 (FR-AI-011).
		SafetyPolicyGuard.Verdict safety = safetyGuard.inspect(draft.allSentences());

		if (!safety.passed()) {
			// 위반 문장 원문은 남기지 않는다. 사유 종류만 남긴다.
			log.warn("카드 영향 요약 안전정책 위반. 폐기한다. reasons={} mismatch={}",
				safety.reasons(), verification.mismatchCount());
			return CardImpactSummary.discarded(verification);
		}

		if (!verification.passed()) {
			// 어긋난 값은 남기지 않는다. 지표 코드만 남긴다 (Spec 설계 6).
			log.warn("카드 영향 요약 교차검증 불일치. 폐기한다. checked={} mismatch={} codes={}",
				verification.checkedFigures(), verification.mismatchCount(),
				verification.mismatchedCodes());
			return CardImpactSummary.discarded(verification);
		}

		if (!period.passed()) {
			// 숫자 불일치와 **다른 메시지**로 남긴다. 그러지 않으면 mismatch=0 인 폐기가
			// 로그에서 원인을 잃는다 (FR-AI-015). 어긋난 값이 아니라 사유 종류만 남긴다.
			log.warn("카드 영향 요약 기간 주장 불일치. 폐기한다. checked={} reasons={}",
				period.checked(), period.reasons());
			return CardImpactSummary.discarded(verification);
		}

		if (!rateUnit.passed()) {
			// 숫자는 맞고 단위만 틀린 경우다. 위 둘과 또 다른 메시지로 남긴다.
			log.warn("카드 영향 요약 비율 단위 불일치. 폐기한다. checked={} reasons={}",
				rateUnit.checked(), rateUnit.reasons());
			return CardImpactSummary.discarded(verification);
		}

		log.debug("카드 영향 요약 검증 통과. effects={} figures={} periods={} rates={}",
			safe.effects().size(), verification.checkedFigures(), period.checked(),
			rateUnit.checked());

		return CardImpactSummary.verified(sentence(draft), draft.limitations(), verification);
	}

	/**
	 * 초안을 한 문장 묶음으로 잇는다.
	 *
	 * <p>{@code CARD-09} 응답의 {@code summary} 는 문자열 하나다. 문단 배열을 그대로
	 * 내보내면 계약이 바뀐다. <b>검증을 통과한 문장만</b> 여기 들어온다 — 이어 붙이는
	 * 것이 새 주장을 만들지 않는다.
	 *
	 * <p>{@code followUpQueries} 는 넣지 않는다. 이 계약이 표시하지 않는 값이고,
	 * {@code GeneratedSummary} 가 검증 대상에서도 빼 두었다.
	 */
	private static String sentence(GeneratedSummary draft) {
		List<String> parts = new ArrayList<>();
		if (draft.headline() != null && !draft.headline().isBlank()) {
			parts.add(draft.headline().strip());
		}
		draft.body().stream()
			.filter(s -> s != null && !s.isBlank())
			.map(String::strip)
			.forEach(parts::add);
		return String.join(" ", parts);
	}
}

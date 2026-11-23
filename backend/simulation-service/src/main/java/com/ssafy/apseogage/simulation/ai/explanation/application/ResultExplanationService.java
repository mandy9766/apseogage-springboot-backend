package com.ssafy.apseogage.simulation.ai.explanation.application;

import com.ssafy.apseogage.simulation.ai.explanation.domain.ExplanationSafeContext;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ResultExplanation;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ResultFacts;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.application.LimitationsFilter;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.simulation.ai.summary.application.VerificationResult;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryStatus;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 시뮬레이션 결과 설명을 조립한다 ({@code AI-06} · {@code S15P21A308-294}).
 *
 * <pre>
 * 조회 → Safe Context → 생성 → 추출 → 대조 → 조립
 * </pre>
 *
 * <p>진단 요약({@code DiagnosticsSummaryService})과 <b>같은 흐름, 같은 검증기</b>다.
 * 다른 것은 입력이 "가게 실적"이 아니라 "시뮬레이션 결과"라는 점뿐이다.
 *
 * <p><b>숫자는 Engine, 문장만 AI 다.</b> AI 가 쓴 문장의 금액·날짜를 확정 수치와
 * 대조해 하나라도 다르면 설명 전체를 버리고 수치만 남긴다 ({@code FR-AI-010}).
 *
 * <p><b>실패해도 화면을 막지 않는다.</b> AI 가 죽어도 {@code why}·{@code basis} 는
 * Engine 값이라 그대로 나간다 ({@code FR-AI-013}).
 */
@Service
public class ResultExplanationService {

	private static final Logger log = LoggerFactory.getLogger(ResultExplanationService.class);

	/**
	 * 최대 생성 시도 횟수. 1차 + 재생성 1회다.
	 *
	 * <p>챗봇({@code ChatAnswerService})과 진단 요약({@code DiagnosticsSummaryService})도
	 * 같은 값을 쓴다 — 같은 검증기로 판정하면서 폐기 후 행동만 다르면 안 된다.
	 * 무제한 재시도는 하지 않는다 ({@code AI-009} 완료 기준).
	 */
	private static final int MAX_ATTEMPTS = 2;

	/** 폐기 안내. 사용자에게 그대로 노출한다. */
	private static final String DISCARDED_NOTICE =
			"AI 설명이 계산 결과와 일치하지 않아 표시하지 않습니다. 아래 계산값을 확인해 주세요.";

	/**
	 * 안전정책 폐기 안내.
	 *
	 * <p>숫자 불일치와 <b>다른 문구를 쓴다.</b> 같은 문구를 쓰면 사용자가 "계산이
	 * 틀렸나" 로 오해한다 — 계산값은 정상이고 문장만 기준에 맞지 않은 경우다.
	 */
	private static final String SAFETY_DISCARDED_NOTICE =
			"AI 설명이 안내 기준에 맞지 않아 표시하지 않습니다. 아래 계산값을 확인해 주세요.";

	/** 미제공 안내. AI 장애임을 알리되 수치는 볼 수 있음을 밝힌다. */
	private static final String UNAVAILABLE_NOTICE =
			"설명을 지금 만들 수 없습니다. 아래 계산값은 정상입니다.";

	/**
	 * 원인 미연동 안내 ({@code OQ-032}).
	 *
	 * <p>{@code FR-SIM-022} — "미제공 근거와 미연동 액션은 원래 위치에 상태/사유를
	 * 표시한다". 구획을 지우지 않고 비어 있는 이유를 남긴다.
	 */
	private static final String CAUSES_UNAVAILABLE_NOTICE =
			"원인 분석은 아직 제공되지 않습니다.";

	private final ResultFactsPort facts;
	private final ExplanationFacts assembler;
	private final SummaryVerifier verifier;

	/** 금융 안전정책 판정 (FR-AI-009, FR-AI-011, FR-AI-012). */
	private final SafetyPolicyGuard safetyGuard;

	/**
	 * AI Service 연동 지점. <b>미연동이면 비어 있다.</b>
	 *
	 * <p>구현체가 없을 때 Fake 를 기본 빈으로 두지 않는다 — 운영에 배포되면 가짜 설명이
	 * 사용자에게 나간다. 대신 {@code UNAVAILABLE} 로 알리고 수치는 그대로 반환한다.
	 */
	private final ExplanationNarrator narrator;

	public ResultExplanationService(
			ResultFactsPort facts,
			ExplanationFacts assembler,
			SummaryVerifier verifier,
			SafetyPolicyGuard safetyGuard,
			Optional<ExplanationNarrator> narrator) {

		this.facts = facts;
		this.assembler = assembler;
		this.verifier = verifier;
		this.safetyGuard = safetyGuard;
		this.narrator = narrator.orElse(null);

		if (this.narrator == null) {
			log.info("ExplanationNarrator 구현체가 없다. 결과 설명은 UNAVAILABLE 로 응답하고 "
					+ "계산값만 반환한다.");
		}
	}

	/**
	 * 결과 하나를 설명한다.
	 *
	 * @param businessId  권한 경계. 조회 조건에 넣어 남의 결과가 <b>애초에 안 나오게</b> 한다
	 * @param storeId     분석 단위
	 * @param resultId    결과 공개 ID
	 * @throws BusinessException {@code RESULT_NOT_FOUND} — 없거나 남의 사업장 결과.
	 *                           {@code EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW} — Preview 결과
	 */
	public ResultExplanation explain(long businessId, long storeId, String resultId) {
		// 1. 조회. 범위를 WHERE 에 넣는다 — 조회 후 비교하면 비교를 빠뜨릴 수 있다.
		ResultFacts found = facts.find(businessId, storeId, resultId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESULT_NOT_FOUND));

		if (found.preview()) {
			// Preview 는 기준 버전이 고정돼 있지 않다. 설명하면 사용자가 본 화면과
			// 다른 값을 설명하게 된다.
			// BE-044(OQ-046 ②) 결정으로 PREVIEW 행을 만드는 경로가 없어 현재 도달하지 않는다.
			// 저장 정책이 바뀌면 다시 쓰인다 — 지우지 않는다 (BR-016).
			throw new BusinessException(ErrorCode.EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW);
		}

		List<SummaryMetric> metrics = assembler.metrics(found);
		List<SummaryTimepoint> timepoints = assembler.timepoints(found);

		if (narrator == null) {
			return unavailable(found);
		}

		// 2. Safe Context. 이 타입 밖의 것은 LLM 에 갈 수 없다 (NFR-034).
		ExplanationSafeContext safe = new ExplanationSafeContext(
				found.riskVerdict(), metrics, timepoints, found.causes(), found.suggestion());

		VerificationResult lastVerification = null;

		// 3. 생성 → 대조. 불일치면 어긋난 코드를 실어 한 번 더 만든다 (Spec 설계 1).
		//    통과하면 그 자리에서 반환하므로 정상 응답에는 추가 비용이 없다.
		for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
			GeneratedExplanation draft;
			try {
				draft = narrator.narrate(safe);
			} catch (RuntimeException e) {
				// 구현체가 무엇을 던지든 AI 장애가 화면을 막아서는 안 된다.
				// 프롬프트·응답 본문은 로그에 남기지 않는다 (NFR-034). 예외 종류만 남긴다.
				log.warn("결과 설명 생성 실패. 계산값만 반환한다. result={} attempt={} cause={}",
						found.resultPublicId(), attempt, e.getClass().getSimpleName());
				return unavailable(found);
			}

			if (draft == null || draft.isBlank()) {
				log.warn("결과 설명이 비어 있다. 계산값만 반환한다. result={} attempt={}",
						found.resultPublicId(), attempt);
				return unavailable(found);
			}

			// 4~5. 추출·대조. 전부 아니면 전무다 (FR-AI-010).
			VerificationResult verification =
					verifier.verify(draft.toVerifiable(), metrics, timepoints, quoted(found));
			lastVerification = verification;

			// 6. 안전정책. 숫자가 맞아도 해서는 안 되는 말이 있다 (FR-AI-009·011·012).
			//    안전 위반은 재생성하지 않는다 — 같은 성향이 재현된다 (295 Spec 설계 2).
			SafetyPolicyGuard.Verdict safety =
					safetyGuard.inspect(draft.toVerifiable().allSentences());

			if (!safety.passed()) {
				// 위반 문장 원문은 남기지 않는다. 사유 종류만 남긴다 (NFR-034).
				// 숫자 불일치도 함께 남긴다 — 폐기로 끝나므로 여기가 마지막 기록이다.
				log.warn("결과 설명 안전정책 위반. 폐기한다. result={} reasons={} mismatch={} codes={}",
						found.resultPublicId(), safety.reasons(),
						verification.mismatchCount(), verification.mismatchedCodes());

				return new ResultExplanation(
						found.resultPublicId(), SummaryStatus.DISCARDED,
						null, null, null,
						found.causes(), found.basis(),
						List.of(),
						SAFETY_DISCARDED_NOTICE, verification);
			}

			if (!verification.passed()) {
				// 어긋난 값은 남기지 않는다. 지표 코드만 남긴다.
				log.warn("결과 설명 교차검증 불일치. result={} attempt={} checked={} mismatch={} codes={}",
						found.resultPublicId(), attempt, verification.checkedFigures(),
						verification.mismatchCount(), verification.mismatchedCodes());

				safe = safe.retryWith(verification.mismatchedCodes());
				continue;
			}

			log.debug("결과 설명 교차검증 통과. result={} attempt={} checked={} twinVersion={}",
					found.resultPublicId(), attempt, verification.checkedFigures(),
					found.basis().twinVersion());

			return new ResultExplanation(
					found.resultPublicId(), SummaryStatus.VERIFIED,
					draft.when(), draft.howMuch(), draft.whatIf(),
					found.causes(), found.basis(),
					// 모델이 규칙을 지켰다는 보고는 사장님이 읽고 할 일이 없다
					// (S15P21A308-456). 프롬프트로 한 번, 여기서 한 번 막는다.
					LimitationsFilter.clean(draft.limitations()),
					noticeFor(found, null), verification);
		}

		// 두 번 다 어긋났다. 문장을 버리고 계산값만 남긴다 (FR-AI-010).
		log.warn("결과 설명 재생성 후에도 불일치. 폐기한다. result={}", found.resultPublicId());

		return new ResultExplanation(
				found.resultPublicId(), SummaryStatus.DISCARDED,
				null, null, null,
				found.causes(), found.basis(),
				// 폐기된 문장의 한계 문구는 근거가 없다. 함께 버린다.
				List.of(),
				DISCARDED_NOTICE, lastVerification);
	}

	/**
	 * 모델에게 "그대로 인용하라"고 준 문장들.
	 *
	 * <p>개선안의 바꿀 것({@code change})은 Engine 이 저장한 문구를 그대로 옮긴 것이다
	 * (BR-013). 그 안에 든 달("장비 구매 실행을 2026-12 로 이동")은 모델이 지어낸 것이
	 * 아니므로, 확정 시점 목록에 없다는 이유로 설명 전체를 폐기하면 안 된다.
	 *
	 * <p>금액은 이 문제가 없다 — 개선안의 금액은 {@code metrics} 에 실려 있어 대조로
	 * 통과한다. 달에는 그 대응물이 없어서 여기서 따로 넘긴다.
	 */
	private static List<String> quoted(ResultFacts found) {
		return found.suggestion() == null ? List.of() : List.of(found.suggestion().change());
	}

	/** AI 를 쓸 수 없었다. 계산값은 그대로 반환한다 (FR-AI-013). */
	private static ResultExplanation unavailable(ResultFacts found) {
		return new ResultExplanation(
				found.resultPublicId(), SummaryStatus.UNAVAILABLE,
				null, null, null,
				found.causes(), found.basis(),
				List.of(),
				noticeFor(found, UNAVAILABLE_NOTICE),
				new VerificationResult(0, 0, List.of()));
	}

	/**
	 * 사용자에게 알릴 것을 하나로 합친다.
	 *
	 * <p>설명이 정상이어도 원인이 비어 있으면 그 사실을 알려야 한다 —
	 * 사용자가 "원인이 없는 결과" 로 오해하면 안 된다 ({@code FR-SIM-022}).
	 *
	 * <p><b>개선안이 없다는 말은 여기 싣지 않는다.</b> 결과 화면의 개선 방법 구획이 그
	 * 자리에서 이미 알린다({@code FR-SIM-022} 의 "원래 위치"). 여기서도 말하면 같은 화면에
	 * 두 번 나왔다 (Spec 2026-09-26-ai-answer-polish 3). {@code whatIf} 는 여전히 비운다.
	 */
	private static String noticeFor(ResultFacts found, String base) {
		String notice = base;
		if (found.causesUnavailable()) {
			notice = append(notice, CAUSES_UNAVAILABLE_NOTICE);
		}
		return notice;
	}

	private static String append(String base, String added) {
		return base == null ? added : base + " " + added;
	}
}

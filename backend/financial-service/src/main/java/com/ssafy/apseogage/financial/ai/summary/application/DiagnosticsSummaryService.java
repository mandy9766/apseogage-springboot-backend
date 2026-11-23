package com.ssafy.apseogage.financial.ai.summary.application;

import java.util.ArrayList;
import com.ssafy.apseogage.financial.ai.summary.domain.DiagnosticsSummary;
import com.ssafy.apseogage.financial.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.financial.ai.summary.domain.SafeContext;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryPeriod;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryStatus;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 진단 요약을 조립한다 (AI-15, FR-AI-022).
 *
 * <pre>
 * 조회 → Safe Context → 생성 → 추출 → 대조 → 조립
 * </pre>
 *
 * <p><b>HTTP 를 모른다.</b> {@link AiRequestContext} 를 인자로 받는다 — 서비스 간
 * 사용자·사업장 문맥 전달 규약이 정해지지 않았기 때문이다
 * ({@code docs/open-questions.md} 의 {@code OQ-013}). 규약이 정해지면 Controller 가
 * 그 값을 만들어 넘기면 되고, 이 클래스는 다시 손대지 않는다.
 *
 * <p><b>숫자는 Twin, 문장만 AI 다.</b> AI 가 만든 문장의 금액·비율을 확정 수치와 대조해
 * 하나라도 다르면 요약 전체를 버린다 (FR-AI-010).
 */
@Service
public class DiagnosticsSummaryService {

	/**
	 * 항목별 금액을 낼 분류 근거가 없을 때 ({@code S15P21A308-447}).
	 *
	 * <p>자동 수집 경로는 분류를 하지 않는다 — 실제 분류는 사용자가 직접 할 때만 붙는다.
	 * 그 상태에서 0 을 내보내면 요약이 "매출 0원" 을 확정 수치로 말하게 된다.
	 */
	static final String UNCLASSIFIED_ITEMS =
			"거래가 아직 분류되지 않아 매출·재료비 같은 항목별 금액은 계산할 수 없습니다. "
					+ "현금 유입·유출과 잔액은 분류와 무관하게 정확합니다.";

	private static final Logger log = LoggerFactory.getLogger(DiagnosticsSummaryService.class);

	/**
	 * 최대 생성 시도 횟수. 1차 + 재생성 1회다.
	 *
	 * <p>챗봇({@code ChatAnswerService})·결과 설명({@code ResultExplanationService})도 같은
	 * 값을 쓴다 — 같은 검증기로 판정하면서 폐기 후 행동만 다르면 안 된다.
	 * 무제한 재시도는 하지 않는다 ({@code AI-009} 완료 기준).
	 */
	private static final int MAX_ATTEMPTS = 2;

	/** 계약 응답 예산 (`AI-15` §3). 재생성은 이 안에서만 한다. */
	private static final Duration BUDGET = Duration.ofSeconds(25);

	/** 재생성 최악 소요. 연결 2 + 읽기 8({@code AiServiceSummaryGenerator}) + 검증 2. */
	private static final Duration RETRY_COST = Duration.ofSeconds(12);

	/** 폐기 안내. 사용자에게 그대로 노출한다. */
	private static final String DISCARDED_NOTICE =
			"요약이 계산 결과와 일치하지 않아 표시하지 않습니다. 아래 수치를 확인해 주세요.";

	/**
	 * 안전정책 폐기 안내.
	 *
	 * <p>숫자 불일치와 <b>다른 문구를 쓴다.</b> 같은 문구를 쓰면 사용자가 "계산이
	 * 틀렸나" 로 오해한다 — 수치는 정상이고 문장만 기준에 맞지 않은 경우다.
	 */
	private static final String SAFETY_DISCARDED_NOTICE =
			"요약이 안내 기준에 맞지 않아 표시하지 않습니다. 아래 수치를 확인해 주세요.";

	/** 미제공 안내. AI 장애임을 알리되 수치는 볼 수 있음을 밝힌다. */
	private static final String UNAVAILABLE_NOTICE =
			"요약을 지금 만들 수 없습니다. 아래 수치는 정상입니다.";

	private final ReadOnlyTool twinReadTool;
	private final MetricAssembler assembler;

	/**
	 * AI Service 연동 지점. <b>미연동이면 비어 있다.</b>
	 *
	 * <p>구현체가 없을 때 Fake 를 기본 빈으로 두지 않는다 — 운영에 배포되면 가짜 요약이
	 * 사용자에게 나간다. 대신 {@code UNAVAILABLE} 로 정직하게 알리고 수치는 그대로
	 * 반환한다 (FR-AI-013). {@code S15P21A308-340} 이 미연동 Tool 을
	 * {@code CAPABILITY_NOT_INTEGRATED} 로 다룬 것과 같은 원칙이다.
	 */
	private final SummaryGenerator generator;

	private final SummaryVerifier verifier;

	/** 금융 안전정책 판정 (FR-AI-009, FR-AI-011, FR-AI-012). */
	private final SafetyPolicyGuard safetyGuard;

	public DiagnosticsSummaryService(
			List<ReadOnlyTool> tools,
			MetricAssembler assembler,
			Optional<SummaryGenerator> generator,
			SummaryVerifier verifier,
			SafetyPolicyGuard safetyGuard) {

		this.twinReadTool = tools.stream()
				.filter(t -> t.code() == ToolCode.TWIN_SUMMARY_READ)
				.findFirst()
				.orElseThrow(() -> new IllegalStateException(
						"TWIN_SUMMARY_READ Tool 이 없다. 진단 요약의 근거를 읽을 수 없다."));
		this.assembler = assembler;
		this.generator = generator.orElse(null);
		this.verifier = verifier;
		this.safetyGuard = safetyGuard;

		if (this.generator == null) {
			log.info("SummaryGenerator 구현체가 없다. 진단 요약은 UNAVAILABLE 로 응답하고 "
					+ "수치만 반환한다 (OQ-012 · OQ-015 결정 대기).");
		}
	}

	/**
	 * 요청 월의 요약을 만든다.
	 *
	 * @param context 사용자·사업장 문맥. Gateway 가 판정한 값이어야 한다 (NFR-007)
	 * @param month   요약 대상 월
	 * @throws BusinessException {@code TWIN_NOT_READY} — 확정 Twin 이 없다.
	 *                           {@code VALIDATION_ERROR} — 미래 월 ({@code TwinReadTool} 이 판정)
	 */
	public DiagnosticsSummary summarize(AiRequestContext context, YearMonth month) {
		return summarize(context, Map.of("month", month.toString()), month, SummaryPeriod.MONTH);
	}

	/**
	 * 최근 1년(Twin 분석 기간 12개월) 요약 (OQ-065). 검증·폐기 규칙은 월 요약과 같다.
	 *
	 * <p>응답의 {@code month} 는 분석 기간의 마지막 달이다.
	 *
	 * @throws BusinessException {@code TWIN_NOT_READY} — 확정 Twin 또는 동결 진단이 없다
	 */
	public DiagnosticsSummary summarizeYear(AiRequestContext context) {
		return summarize(context, Map.of("period", SummaryPeriod.YEAR.name()), null, SummaryPeriod.YEAR);
	}

	private DiagnosticsSummary summarize(
			AiRequestContext context, Map<String, String> params, YearMonth requested, SummaryPeriod period) {
		// 계약 예산은 벽시계가 아니라 단조 시계로 센다 — NTP 보정으로 뒤로 가면
		// 남은 시간이 늘어나 예산이 무의미해진다.
		long startedAt = System.nanoTime();

		// 1. 조회. Tool 이 돌려주는 값이 이 요약의 금융 정본이다.
		Map<String, Object> payload = twinReadTool.read(context, params);

		if (payload.isEmpty()) {
			// 확정 Twin 이 없다. 0원 요약을 만들면 사용자가 "매출 0원" 으로 읽는다.
			throw new BusinessException(ErrorCode.TWIN_NOT_READY);
		}

		YearMonth month = requested != null ? requested : YearMonth.parse((String) payload.get("month"));
		List<SummaryMetric> metrics = assembler.assemble(payload);
		DiagnosticsSummary.Basis basis = basisOf(payload);
		DiagnosticsSummary.Coverage coverage = coverageOf(payload);

		// 2. Safe Context. 이 타입 밖의 것은 LLM 에 갈 수 없다 (NFR-034).
		SafeContext safe = new SafeContext(
				month, metrics,
				coverage.unclassifiedTransactionCount(),
				coverage.unmatchedSettlementCount(),
				intOrNull(payload.get("dataCoverageDays")),
				(String) payload.get("confidenceLevel"),
				List.of(), false, period);

		if (generator == null) {
			// AI Service 미연동. 오류가 아니다 — 아직 안 된 것이다.
			return unavailable(month, metrics, basis, coverage);
		}

		VerificationResult lastVerification = null;

		// 3. 생성 → 대조. 불일치면 어긋난 코드를 실어 한 번 더 만든다 (Spec 설계 1).
		//    통과하면 그 자리에서 반환하므로 정상 응답에는 추가 비용이 없다.
		for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
			GeneratedSummary draft;
			try {
				draft = generator.generate(safe);
			} catch (RuntimeException e) {
				// SummaryGenerationException 뿐 아니라 어떤 런타임 예외도 여기서 막는다.
				// 구현체가 무엇을 던지든 AI 장애가 화면을 막아서는 안 된다 (FR-AI-013).
				// 프롬프트·응답 본문을 로그에 남기지 않는다 (명세 §6). 예외 종류만 남긴다.
				log.warn("요약 생성 실패. 수치만 반환한다. attempt={} cause={}",
						attempt, e.getClass().getSimpleName());
				return unavailable(month, metrics, basis, coverage);
			}

			if (draft == null || draft.isBlank()) {
				// 예외 없이 빈 응답이 오는 경우가 있다 — 안전 필터나 빈 구조화 출력이다.
				// 통과시키면 빈 요약이 VERIFIED 로 나간다.
				log.warn("요약 생성 결과가 비어 있다. 수치만 반환한다. attempt={}", attempt);
				return unavailable(month, metrics, basis, coverage);
			}

			// 4~5. 추출·대조. 전부 아니면 전무다 (FR-AI-010).
			VerificationResult verification = verifier.verify(draft, metrics);
			lastVerification = verification;

			// 6. 안전정책. 숫자가 맞아도 해서는 안 되는 말이 있다 (FR-AI-009·011·012).
			//    안전 위반은 재생성하지 않는다 — 같은 성향이 재현된다 (295 Spec 설계 2).
			SafetyPolicyGuard.Verdict safety = safetyGuard.inspect(draft.allSentences());

			if (!safety.passed()) {
				// 위반 문장 원문은 남기지 않는다. 사유 종류만 남긴다 (NFR-034).
				// 숫자 불일치도 함께 남긴다 — 폐기로 끝나므로 여기가 마지막 기록이다.
				log.warn("요약 안전정책 위반. 폐기한다. reasons={} mismatch={} codes={}",
						safety.reasons(), verification.mismatchCount(),
						verification.mismatchedCodes());
				return new DiagnosticsSummary(
						month, SummaryStatus.DISCARDED,
						null, null,
						metrics, basis, coverage,
						List.of(),
						SAFETY_DISCARDED_NOTICE, verification);
			}

			if (!verification.passed()) {
				// 어긋난 값은 남기지 않는다. 지표 코드만 남긴다 (Spec 설계 7).
				log.warn("요약 교차검증 불일치. attempt={} checked={} mismatch={} codes={}",
						attempt, verification.checkedFigures(), verification.mismatchCount(),
						verification.mismatchedCodes());

				if (attempt < MAX_ATTEMPTS && !canRetryWithin(startedAt)) {
					// 계약 예산 25초를 넘기면서까지 재생성하지 않는다 (`AI-15` §3).
					// 수치는 이미 손에 있으므로 폐기하고 수치만 보여주는 편이 낫다.
					log.info("예산이 부족해 요약을 재생성하지 않는다. elapsedMs={}",
							elapsedMillis(startedAt));
					break;
				}

				safe = safe.retryWith(verification.mismatchedCodes());
				continue;
			}

			log.debug("요약 교차검증 통과. attempt={} checked={} twinVersion={}",
					attempt, verification.checkedFigures(), basis.twinVersion());

			return new DiagnosticsSummary(
					month, SummaryStatus.VERIFIED,
					draft.headline(), draft.body(),
					metrics, basis, coverage,
					withUnclassifiedNotice(payload, LimitationsFilter.clean(draft.limitations())),
					null, verification);
		}

		// 재생성까지 했는데도 어긋났거나 예산이 없었다. 수치만 남긴다 (FR-AI-010).
		log.warn("요약을 폐기한다. elapsedMs={}", elapsedMillis(startedAt));

		return new DiagnosticsSummary(
				month, SummaryStatus.DISCARDED,
				null, null,
				metrics, basis, coverage,
				// 폐기된 문장의 한계 문구는 근거가 없다. 함께 버린다.
				List.of(),
				DISCARDED_NOTICE, lastVerification);
	}

	/**
	 * 재생성이 계약 예산 안에 들어가는지.
	 *
	 * <p>{@code AI-15} §3 의 응답 예산은 25초다. 지금까지 쓴 시간에 재생성 최악치를
	 * 더해도 그 안이어야 시작한다 — 시작해 놓고 중간에 끊으면 소모한 시간을 되돌릴 수 없다.
	 */
	private static boolean canRetryWithin(long startedAt) {
		Duration elapsed = Duration.ofNanos(System.nanoTime() - startedAt);
		return elapsed.plus(RETRY_COST).compareTo(BUDGET) <= 0;
	}

	private static long elapsedMillis(long startedAt) {
		return Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
	}

	/** AI 를 쓸 수 없었다. 수치는 그대로 반환한다 (Spec 설계 6). */
	private static DiagnosticsSummary unavailable(
			YearMonth month, List<SummaryMetric> metrics,
			DiagnosticsSummary.Basis basis, DiagnosticsSummary.Coverage coverage) {

		return new DiagnosticsSummary(
				month, SummaryStatus.UNAVAILABLE,
				null, null,
				metrics, basis, coverage,
				List.of(),
				UNAVAILABLE_NOTICE,
				new VerificationResult(0, 0, List.of()));
	}

	/**
	 * 항목별 금액이 분류 근거 부재로 빠졌으면 그 사실을 한계로 덧붙인다
	 * ({@code S15P21A308-447}, {@code FR-SIM-022}).
	 *
	 * <p>키는 있는데 값이 {@code null} 인 것이 그 신호다 — {@code TwinReadTool} 이 "그
	 * 분류의 거래를 한 건도 보지 못했다" 를 그렇게 표현한다. 값이 {@code 0} 이면 분류된
	 * 거래가 있고 합이 0인 것이므로 한계가 아니다.
	 *
	 * <p><b>구획을 조용히 지우지 않는다.</b> 매출·재료비가 요약에서 빠진 이유가 "그 달에
	 * 매출이 없어서" 가 아니라 "거래가 분류되지 않아서" 라는 것을 사용자가 알아야
	 * 다음 행동(분류하기)을 할 수 있다.
	 *
	 * <p>AI 가 쓴 문구는 지우지 않고 <b>앞에 덧붙인다</b> — 이쪽은 사실이고 저쪽은 생성물이다.
	 */
	private static List<String> withUnclassifiedNotice(
			Map<String, Object> payload, List<String> generated) {

		boolean suppressed = payload.containsKey("sales") && payload.get("sales") == null;
		if (!suppressed) {
			return generated;
		}
		List<String> out = new ArrayList<>();
		out.add(UNCLASSIFIED_ITEMS);
		if (generated != null) {
			generated.stream().filter(l -> !out.contains(l)).forEach(out::add);
		}
		return List.copyOf(out);
	}

	private static DiagnosticsSummary.Basis basisOf(Map<String, Object> payload) {
		return new DiagnosticsSummary.Basis(
				((Number) payload.get("twinVersion")).longValue(),
				(OffsetDateTime) payload.get("asOf"),
				(OffsetDateTime) payload.get("sourceSyncedAt"),
				// 이 Tool 은 최신 확정 버전만 읽으므로 항상 최신이다.
				// 필드는 계약에 있으므로 채우되, 판정 근거가 생기면 여기를 고친다.
				false);
	}

	private static DiagnosticsSummary.Coverage coverageOf(Map<String, Object> payload) {
		return new DiagnosticsSummary.Coverage(
				intOr0(payload.get("unclassifiedTransactionCount")),
				intOr0(payload.get("unmatchedSettlementCount")));
	}

	private static int intOr0(Object value) {
		return value instanceof Number n ? n.intValue() : 0;
	}

	private static Integer intOrNull(Object value) {
		return value instanceof Number n ? n.intValue() : null;
	}
}

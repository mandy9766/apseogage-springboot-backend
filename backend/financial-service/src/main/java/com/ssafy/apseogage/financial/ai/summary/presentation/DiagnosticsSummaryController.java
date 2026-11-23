package com.ssafy.apseogage.financial.ai.summary.presentation;

import com.ssafy.apseogage.financial.ai.summary.application.DiagnosticsSummaryService;
import com.ssafy.apseogage.financial.ai.summary.domain.DiagnosticsSummary;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryPeriod;
import com.ssafy.apseogage.financial.ai.summary.infrastructure.DiagnosticsSummaryCache;
import com.ssafy.apseogage.financial.ai.summary.infrastructure.TwinVersionResolver;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 내 가게 진단 요약 (`FIN-I03` — 공개 계약 {@code AI-15} 를 Gateway 가 여기로 라우팅한다).
 *
 * <p><b>{@code /internal} 아래에 두는 이유.</b> 도메인 서비스는 외부 진입점이 아니다.
 * 공개 {@code /api/v1/businesses/{businessId}/stores/{storeId}/diagnostics/summary} 는
 * Gateway 가 받아 인증·Ownership 을 판정하고 이 경로로 넘긴다. Nginx 는 {@code /internal/} 을
 * 외부로 라우팅하지 않고, 내부 서비스는 공개 포트를 갖지 않는다 (공통규약 §13.1).
 *
 * <p>공개 경로에 있는 {@code businessId} 가 여기 없는 것은 의도다 —
 * <b>범위는 헤더가 정본이다</b> ({@code OQ-013}). 경로에 두면 두 출처가 생기고,
 * 둘이 어긋날 때 무엇을 믿을지가 또 하나의 규약이 된다.
 *
 * <p><b>숫자는 Twin, 문장만 AI 다.</b> 이 Controller 는 조립만 하고 판정하지 않는다 —
 * 교차검증은 {@code SummaryVerifier} 가, 폐기 판정은 {@code DiagnosticsSummaryService} 가 한다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}/diagnostics")
public class DiagnosticsSummaryController {

	/** 전 구간 KST 다 (컬럼 TIMESTAMPTZ · PostgreSQL · JVM · 컨테이너가 일치). */
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private final DiagnosticsSummaryService service;
	private final TwinVersionResolver twinVersionResolver;
	private final DiagnosticsSummaryCache cache;
	private final Clock clock;

	public DiagnosticsSummaryController(
			DiagnosticsSummaryService service,
			TwinVersionResolver twinVersionResolver,
			DiagnosticsSummaryCache cache,
			Clock clock) {

		this.service = service;
		this.twinVersionResolver = twinVersionResolver;
		this.cache = cache;
		this.clock = clock;
	}

	/**
	 * 요청 월의 요약.
	 *
	 * @param month 선택. 없으면 현재 월을 쓴다. {@code TwinReadTool} 이 기준 시각보다
	 *              뒤인 월을 {@code 400} 으로 거절하므로, 월초에 아직 집계가 없으면
	 *              사용자가 이전 달을 지정해야 한다. {@code period=YEAR} 이면 쓰지 않는다
	 * @param period 선택. {@code MONTH}(기본) · {@code YEAR} — 최근 1년(Twin 분석 기간) 요약 (OQ-065)
	 * @throws BusinessException {@code UNAUTHORIZED} — 필수 헤더 누락 (Resolver 판정).
	 *                           {@code RESOURCE_NOT_FOUND} — 경로와 헤더의 매장 불일치.
	 *                           {@code TWIN_NOT_READY} — 확정 Twin 이 없다.
	 *                           {@code VALIDATION_ERROR} — 미래 월 또는 형식 오류
	 */
	@GetMapping("/summary")
	public DiagnosticsSummaryResponse summary(
			@PathVariable long storeId,
			@RequestParam(required = false) String month,
			@RequestParam(required = false) String period,
			InternalContext context) {

		// 경로와 헤더가 다르면 404 다. 403 이 아니다 — 자원 존재를 알려주지 않는다.
		if (!context.matchesStore(storeId)) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}

		SummaryPeriod mode = parsePeriod(period);
		YearMonth target = mode == SummaryPeriod.YEAR ? null : parseMonth(month);

		// 기준 버전을 먼저 고정한다 (FR-AI-014). 이후 모든 조회가 같은 버전을 본다 —
		// 조회 도중 새 버전이 확정돼도 응답의 숫자와 basis.twinVersion 이 어긋나지 않는다.
		long twinVersion = twinVersionResolver
				.latestVersionNo(context.businessId(), storeId)
				.orElseThrow(() -> new BusinessException(ErrorCode.TWIN_NOT_READY));

		// 같은 버전·기간이면 같은 요약이다 (명세 §6). 달을 바꿀 때마다 LLM 을 다시 부르지 않는다.
		var cached = cache.find(context.businessId(), storeId, twinVersion, mode, target);
		if (cached.isPresent()) {
			return cached.get();
		}

		AiRequestContext ai = aiContext(context, storeId, twinVersion);
		DiagnosticsSummary summary = mode == SummaryPeriod.YEAR
				? service.summarizeYear(ai)
				: service.summarize(ai, target);
		DiagnosticsSummaryResponse response = DiagnosticsSummaryResponse.from(summary);
		cache.save(context.businessId(), storeId, twinVersion, mode, target, response);
		return response;
	}

	/** 없으면 {@code MONTH}. 사용자 입력이므로 모르는 값은 {@code 400} 이다. */
	private static SummaryPeriod parsePeriod(String period) {
		if (period == null || period.isBlank()) {
			return SummaryPeriod.MONTH;
		}
		try {
			return SummaryPeriod.valueOf(period.trim());
		} catch (IllegalArgumentException e) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "요약 기간을 확인해 주세요.");
		}
	}

	/**
	 * {@code month} 파싱. 없으면 현재 월.
	 *
	 * <p>형식 오류를 {@code IllegalArgumentException} 으로 흘리지 않는다 —
	 * 그러면 {@code 500} 이 나간다. 사용자 입력이므로 {@code 400} 이다.
	 */
	private YearMonth parseMonth(String month) {
		if (month == null || month.isBlank()) {
			return YearMonth.now(clock.withZone(KST));
		}
		try {
			return YearMonth.parse(month.trim());
		} catch (java.time.format.DateTimeParseException e) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "조회할 월의 형식을 확인해 주세요.");
		}
	}

	/**
	 * 내부 문맥을 Tool 실행 문맥으로 옮긴다.
	 *
	 * <p><b>{@code capabilities} 를 Financial 이 판정한다.</b> Gateway 는 어느 서비스가
	 * 무엇을 읽을 수 있는지 모른다. {@code STORE_FINANCIAL_READ} 는 이 서비스가 자기
	 * 스키마를 직접 읽으므로 항상 {@code AVAILABLE} 이다 (CLAUDE.md §6).
	 *
	 * <p>{@code allowExternalSources} 는 {@code false} 다 — 진단 요약은 외부 상권 자료를
	 * 쓰지 않는다. 쓰려면 사용자 동의가 선행돼야 한다 (FR-AI-019).
	 *
	 * <p>{@code scenarioId} 는 {@code null} 이다 — 진단 요약은 확정 실적만 본다.
	 * 계획 기반 설명은 {@code AI-11}·{@code RES-*} 영역이다.
	 */
	private static AiRequestContext aiContext(InternalContext ctx, long storeId, long twinVersion) {
		return new AiRequestContext(
				ctx.userId(), ctx.businessId(), storeId,
				null,
				ToolBasis.ofTwin(twinVersion),
				false,
				Map.of(CapabilityCode.STORE_FINANCIAL_READ, CapabilityStatus.AVAILABLE));
	}
}

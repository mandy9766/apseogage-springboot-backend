package com.ssafy.apseogage.financial.transaction.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.api.PageResponse;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import com.ssafy.apseogage.financial.transaction.application.ClassificationRuleQuery;
import com.ssafy.apseogage.financial.transaction.application.ClassificationRuleRevert;
import com.ssafy.apseogage.financial.transaction.application.ClassificationScopeQuery;
import com.ssafy.apseogage.financial.transaction.application.TransactionClassificationChange;
import com.ssafy.apseogage.financial.transaction.domain.ApplyScope;
import com.ssafy.apseogage.financial.transaction.domain.ExcludeReason;
import com.ssafy.apseogage.financial.transaction.domain.TransactionCategory;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.Decision;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 거래 분류·규칙 API ({@code FIN-I16} ~ {@code FIN-I19} — 공개 계약 {@code TX-02} ·
 * {@code TX-03} · {@code TX-04} · {@code TX-05} 를 Gateway 가 여기로 라우팅한다).
 *
 * <p>{@code /internal} 아래에 두는 이유와 {@code businessId} 가 경로에 없는 이유는
 * {@code RecurringCandidateController}(237) 와 같다 — 범위는 <b>헤더가 정본</b>이다
 * ({@code OQ-013}).
 *
 * <p>요청 ID 는 헤더가 아니라 {@link RequestIdFilter#ATTRIBUTE} 에서 받는다. 필터가 없는 헤더는
 * 만들고 64자 초과·허용 외 문자는 버리므로, 헤더를 직접 읽으면 감사 이력에 {@code null} 이나
 * 저장할 수 없는 값이 간다. {@code GlobalExceptionHandler} 와 같은 값을 쓴다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}")
public class TransactionClassificationController {

	private final ClassificationScopeQuery scopeQuery;
	private final TransactionClassificationChange change;
	private final ClassificationRuleQuery ruleQuery;
	private final ClassificationRuleRevert ruleRevert;

	public TransactionClassificationController(
			ClassificationScopeQuery scopeQuery,
			TransactionClassificationChange change,
			ClassificationRuleQuery ruleQuery,
			ClassificationRuleRevert ruleRevert) {

		this.scopeQuery = scopeQuery;
		this.change = change;
		this.ruleQuery = ruleQuery;
		this.ruleRevert = ruleRevert;
	}

	/**
	 * 적용 대상 조회 ({@code TX-05}).
	 *
	 * <p>{@code SAME_MERCHANT} 로 바꾸기 <b>전에</b> 무엇이 바뀔지 보여준다. 응답의
	 * {@code scopeToken} 을 {@code TX-02} 에 그대로 돌려주면 서버가 대상이 그대로인지 확인한다.
	 */
	@GetMapping("/transactions/{transactionId}/classification-scope")
	public ClassificationScopeResponse scope(
			@PathVariable long storeId,
			@PathVariable String transactionId,
			@RequestParam String applyScope,
			InternalContext context) {

		requireStore(context, storeId);
		return ClassificationScopeResponse.from(
				scopeQuery.of(context.businessId(), storeId, transactionId, parseScope(applyScope)));
	}

	/**
	 * 분류 변경 · 분석 제외 ({@code TX-02}).
	 *
	 * @throws BusinessException {@code CLASSIFICATION_SCOPE_CHANGED} — 확인한 대상이 달라졌다.
	 *                           아무것도 바꾸지 않으므로 재조회 후 다시 시도한다
	 */
	@PatchMapping("/transactions/{transactionId}")
	public TransactionClassificationResponse classify(
			@PathVariable long storeId,
			@PathVariable String transactionId,
			@Valid @RequestBody TransactionClassificationRequest request,
			@RequestAttribute(RequestIdFilter.ATTRIBUTE) String requestId,
			InternalContext context) {

		requireStore(context, storeId);
		ApplyScope scope = parseScope(request.applyScope());
		validate(request);
		if (request.oneTime() != null && scope != ApplyScope.THIS_ONLY) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "일회성 여부는 이번 거래에만 적용할 수 있습니다.");
		}

		// 확인 없이 일괄 적용을 허용하지 않는다 (FR-NORM-010).
		if (scope.isBulk() && (request.scopeToken() == null || request.scopeToken().isBlank())) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"여러 거래에 함께 적용하려면 먼저 대상을 확인해야 합니다.");
		}

		return TransactionClassificationResponse.from(change.apply(
				context.businessId(), storeId, context.userId(), requestId, transactionId, scope,
				new Decision(request.category(), request.excluded(), request.excludeReason(), request.memo(), request.oneTime()),
				request.scopeToken()));
	}

	/** 분류 규칙 목록 ({@code TX-03}). */
	@GetMapping("/classification-rules")
	public PageResponse<ClassificationRuleResponse> rules(
			@PathVariable long storeId,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size,
			InternalContext context) {

		requireStore(context, storeId);
		if (page < 0 || size <= 0) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "페이지 값을 확인해 주세요.");
		}
		// 조회와 페이지 정보가 같은 크기를 써야 다음 페이지·전체 페이지 수가 맞는다. 클램프는 조회 전에
		// — PageResponse.of 는 페이지 정보만 100 으로 자르므로 조회에 200 을 쓰면 content 200 / size 100 이 된다.
		int effectiveSize = Math.min(size, PageResponse.MAX_SIZE);
		Page<ClassificationRuleQuery.RuleView> found =
				ruleQuery.list(context.businessId(), storeId, page, effectiveSize);
		return PageResponse.of(
				found.getContent().stream().map(ClassificationRuleResponse::from).toList(),
				page, effectiveSize, found.getTotalElements());
	}

	/**
	 * 규칙 되돌리기 ({@code TX-04}).
	 *
	 * <p>{@code 204} 가 아니라 <b>{@code 200} + 본문</b>이다. 규칙 적용 이후 개별로 고친 거래는
	 * 되돌리지 않으므로({@code BR-004}) 몇 건이 건너뛰어졌는지 알려야 한다.
	 */
	@DeleteMapping("/classification-rules/{ruleId}")
	public ClassificationRuleRevertResponse revert(
			@PathVariable long storeId,
			@PathVariable String ruleId,
			@RequestAttribute(RequestIdFilter.ATTRIBUTE) String requestId,
			InternalContext context) {

		requireStore(context, storeId);
		return ClassificationRuleRevertResponse.from(
				ruleRevert.revert(context.businessId(), storeId, context.userId(), requestId, ruleId));
	}

	/**
	 * 결정 내용을 검증한다.
	 *
	 * <p>여기서 막지 않으면 <b>사용자가 정하지 않은 분류가 저장되고</b>, 결정이 비어 있는
	 * 요청이 {@code user_confirmed = true} 를 만든다. 그 값은 Twin 까지 간다.
	 *
	 * <p>분류 값 집합은 DB CHECK 로 두지 않는다 — 아직 착수되지 않은 {@code BE-013} 을 미리
	 * 묶지 않기 위해서다. 그래서 <b>API 경계가 유일한 방어선</b>이다 (Spec §핵심 설계 10).
	 */
	private void validate(TransactionClassificationRequest request) {
		boolean excluding = Boolean.TRUE.equals(request.excluded());

		if (request.category() == null && request.excluded() == null && request.oneTime() == null) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"분류를 고르거나 분석에서 제외해 주세요.");
		}
		if (request.category() != null && !TransactionCategory.isDefined(request.category())) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "분류를 확인해 주세요.");
		}
		if (excluding && request.excludeReason() == null) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "제외 사유를 선택해 주세요.");
		}
		if (!excluding && request.excludeReason() != null) {
			// 사유는 제외에 딸린 값이다. 제외하지 않는 요청에 사유가 오면 모순이고, 통과시키면
			// 규칙 INSERT 가 exclusion_reason_ck 에 걸려 500 이 된다. 조용히 지우지 않는다 (BR-013).
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"제외하지 않는 거래에는 제외 사유를 보낼 수 없습니다.");
		}
		if (request.excludeReason() != null && !isDefinedReason(request.excludeReason())) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "제외 사유를 확인해 주세요.");
		}
	}

	private boolean isDefinedReason(String raw) {
		for (ExcludeReason r : ExcludeReason.values()) {
			if (r.name().equals(raw)) {
				return true;
			}
		}
		return false;
	}

	/** 경로와 헤더의 매장이 다르면 {@code 404} 다. {@code 403} 은 자원 존재를 알려준다. */
	private void requireStore(InternalContext context, long storeId) {
		if (!context.matchesStore(storeId)) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
	}

	private ApplyScope parseScope(String raw) {
		if (raw == null) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "적용 범위를 지정해 주세요.");
		}
		try {
			return ApplyScope.valueOf(raw);
		} catch (IllegalArgumentException unknown) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "적용 범위를 확인해 주세요.");
		}
	}
}

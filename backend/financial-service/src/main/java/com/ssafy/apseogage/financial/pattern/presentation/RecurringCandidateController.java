package com.ssafy.apseogage.financial.pattern.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.api.PageResponse;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateBulkConfirm;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateDecision;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateQuery;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateView;
import com.ssafy.apseogage.financial.pattern.domain.PatternStatus;
import com.ssafy.apseogage.financial.pattern.domain.RecurringCategory;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 반복 후보 확인 API (`FIN-I05` · `FIN-I06` · `FIN-I07` — 공개 계약 {@code REC-01} ·
 * {@code REC-02} · {@code REC-03} 을 Gateway 가 여기로 라우팅한다).
 *
 * <p><b>{@code /internal} 아래에 두는 이유.</b> 도메인 서비스는 외부 진입점이 아니다. 공개
 * {@code /api/v1/businesses/{businessId}/stores/{storeId}/recurring-candidates} 는 Gateway 가
 * 받아 인증·Ownership 을 판정하고 이 경로로 넘긴다 (공통규약 §13.1). {@code FIN-I03} 이 세운
 * 구조 그대로다.
 *
 * <p>공개 경로에 있는 {@code businessId} 가 여기 없는 것은 의도다 — <b>범위는 헤더가
 * 정본이다</b> ({@code OQ-013}). 경로에 두면 두 출처가 생기고, 둘이 어긋날 때 무엇을 믿을지가
 * 또 하나의 규약이 된다.
 *
 * <p>{@code sort} 쿼리를 받지 않는다. 계약이 <i>"정렬 기준은 클라이언트가 지정하지 않는다 —
 * 서버가 고정 순서로 내린다"</i> 고 정했다 (FR-NORM-013). 보내도 무시된다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}/recurring-candidates")
public class RecurringCandidateController {

	/** 중복 실행 방지 키 (규약 §9). {@code REC-03} 에서 필수다. */
	public static final String IDEMPOTENCY_KEY = "Idempotency-Key";

	private final RecurringCandidateQuery query;
	private final RecurringCandidateDecision decision;
	private final RecurringCandidateBulkConfirm bulkConfirm;

	public RecurringCandidateController(
			RecurringCandidateQuery query,
			RecurringCandidateDecision decision,
			RecurringCandidateBulkConfirm bulkConfirm) {

		this.query = query;
		this.decision = decision;
		this.bulkConfirm = bulkConfirm;
	}

	/**
	 * 후보 목록 ({@code REC-01}).
	 *
	 * @param status 상태 필터. {@code DETECTED} · {@code CONFIRMED} · {@code MODIFIED} · {@code EXCLUDED}.
	 *               없으면 전체
	 * @throws BusinessException {@code UNAUTHORIZED} — 필수 헤더 누락 (Resolver 판정).
	 *                           {@code RESOURCE_NOT_FOUND} — 경로와 헤더의 매장 불일치.
	 *                           {@code VALIDATION_ERROR} — 모르는 상태값 또는 음수 페이지
	 */
	@GetMapping
	public PageResponse<RecurringCandidateResponse> list(
			@PathVariable long storeId,
			@RequestParam(required = false) String status,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "" + RecurringCandidateQuery.DEFAULT_SIZE) int size,
			InternalContext context) {

		// 경로와 헤더가 다르면 404 다. 403 이 아니다 — 자원 존재를 알려주지 않는다.
		if (!context.matchesStore(storeId)) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}

		Page<RecurringCandidateView> found = query.list(
				context.businessId(), storeId, parseStatus(status), page, size);

		return PageResponse.of(
				found.getContent().stream().map(RecurringCandidateResponse::from).toList(),
				found.getNumber(), found.getSize(), found.getTotalElements());
	}

	/**
	 * 후보 확인·수정·제외 ({@code REC-02}).
	 *
	 * <p>{@code PATCH} 다 — 보내지 않은 필드는 바뀌지 않는다. 확정값은 추정값을 덮지 않고
	 * {@code confirmed_*} 에 따로 쓰인다 (FR-NORM-010).
	 *
	 * @throws BusinessException {@code UNAUTHORIZED} — 필수 헤더 누락 (Resolver 판정).
	 *                           {@code RESOURCE_NOT_FOUND} — 경로와 헤더의 매장 불일치.
	 *                           {@code CANDIDATE_NOT_FOUND} — 후보가 없거나 다른 사업장 것.
	 *                           {@code CANDIDATE_ALREADY_PROCESSED} — 이미 처리한 후보.
	 *                           {@code VALIDATION_ERROR} — 모르는 상태값, {@code MODIFIED}
	 *                           인데 분류 누락, 주기 보정 시도
	 */
	@PatchMapping("/{candidateId}")
	public RecurringCandidateDecisionResponse decide(
			@PathVariable long storeId,
			@PathVariable String candidateId,
			@Valid @RequestBody RecurringCandidateDecisionRequest request,
			InternalContext context) {

		if (!context.matchesStore(storeId)) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
		if (request.frequency() != null) {
			// 받아놓고 버리면 사용자는 반영된 줄 안다. 저장할 곳이 생기면 그때 받는다
			// (Spec 제외 범위 · §예외 상황).
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"주기 수정은 아직 지원하지 않습니다.");
		}

		return RecurringCandidateDecisionResponse.from(decision.apply(
				context.businessId(), storeId, candidateId,
				parseDecision(request.status()), parseCategory(request.category()),
				request.amountInWon(), request.label(), request.endsAt()));
	}

	/**
	 * 후보 일괄 확정 ({@code REC-03}).
	 *
	 * <p><b>부분 실패도 {@code 200} 이다.</b> 실패는 {@code failures} 로 돌려주고 성공한
	 * 확정은 그대로 남는다 — 하나가 이미 처리됐다고 전체를 되돌리지 않는다.
	 *
	 * <p>{@code Idempotency-Key} 는 <b>필수</b>다. 같은 키·같은 내용이면 저장된 당시
	 * 결과를 준다 (BR-022).
	 *
	 * <p>헤더가 <b>아예 없으면</b> Spring 이 {@code MissingRequestHeaderException} 을 던지고
	 * {@code GlobalExceptionHandler} 가 어느 헤더인지까지 담아 {@code 400} 을 만든다
	 * ({@code S15P21A308-231}). 빈 값이나 과도한 길이는 그 예외로 잡히지 않으므로
	 * 유스케이스가 마저 본다.
	 *
	 * @throws BusinessException {@code UNAUTHORIZED} — 필수 헤더 누락 (Resolver 판정).
	 *                           {@code RESOURCE_NOT_FOUND} — 경로와 헤더의 매장 불일치.
	 *                           {@code VALIDATION_ERROR} — 빈 목록, 허용되지 않은 상태.
	 *                           {@code IDEMPOTENCY_KEY_REUSED} — 같은 키에 다른 내용
	 */
	@PostMapping("/bulk-confirm")
	public RecurringCandidateBulkConfirmResponse bulkConfirm(
			@PathVariable long storeId,
			@RequestHeader(IDEMPOTENCY_KEY) String idempotencyKey,
			@Valid @RequestBody RecurringCandidateBulkConfirmRequest request,
			InternalContext context) {

		if (!context.matchesStore(storeId)) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}

		return RecurringCandidateBulkConfirmResponse.from(bulkConfirm.apply(
				context.businessId(), storeId, idempotencyKey,
				parseDecision(request.status()), request.candidateIds()));
	}

	/**
	 * 처리 결과 파싱. {@code DETECTED} 는 사용자가 고를 수 있는 값이 아니다 — 탐지가
	 * 만드는 상태이고, 계약의 {@code status} 도 셋만 허용한다.
	 */
	private static PatternStatus parseDecision(String status) {
		PatternStatus parsed = parseStatus(status);
		if (parsed == null || parsed == PatternStatus.DETECTED) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "처리 결과를 확인해 주세요.");
		}
		return parsed;
	}

	private static RecurringCategory parseCategory(String category) {
		if (category == null || category.isBlank()) {
			return null;
		}
		try {
			return RecurringCategory.valueOf(category.trim());
		} catch (IllegalArgumentException e) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "분류 값을 확인해 주세요.");
		}
	}

	/**
	 * 상태 필터 파싱. 모르는 값을 {@code IllegalArgumentException} 으로 흘리지 않는다 —
	 * 그러면 {@code 500} 이 나간다. 사용자 입력이므로 {@code 400} 이다.
	 */
	private static PatternStatus parseStatus(String status) {
		if (status == null || status.isBlank()) {
			return null;
		}
		try {
			return PatternStatus.valueOf(status.trim());
		} catch (IllegalArgumentException e) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "후보 상태 필터 값을 확인해 주세요.");
		}
	}
}

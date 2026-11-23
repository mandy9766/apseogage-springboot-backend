package com.ssafy.apseogage.auth.business.presentation;

import com.ssafy.apseogage.auth.business.application.BusinessCreation;
import com.ssafy.apseogage.auth.business.application.BusinessService;
import com.ssafy.apseogage.auth.business.application.BusinessView;
import com.ssafy.apseogage.auth.common.api.ApiPaths;
import com.ssafy.apseogage.auth.common.api.PageResponse;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.ssafy.apseogage.auth.common.error.ErrorResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
 * 사업장 (BIZ-01~04 를 Gateway 가 여기로 라우팅한다).
 *
 * <p><b>{@code X-User-Id} 를 받는다.</b> 가입·로그인과 달리 사용자 문맥이 있는 호출이고,
 * Gateway 가 Ownership 을 판정해 넘긴 값을 신뢰한다 (공통규약 §13.2). 신뢰 경계는
 * 네트워크 격리다 — 이 경로는 외부로 라우팅되지 않는다.
 *
 * <p>{@code X-Business-Id} 는 받지 않는다. 대상 사업장은 경로에 있고, Auth 는 그 사업장에
 * 대한 접근 권한을 <b>스스로 다시 확인한다</b> — Gateway 판정이 어긋나도 남의 사업장을
 * 내주지 않는다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/businesses")
public class BusinessController {

	/** 공통 페이지 기본값 (BIZ-04). */
	private static final int DEFAULT_PAGE_SIZE = 20;
	private static final int MAX_PAGE_SIZE = 100;
	/** {@code Location} 이 가리키는 공개 경로. 내부 경로를 노출하지 않는다. */
	private static final String PUBLIC_PATH = "/api/v1/businesses";

	private final BusinessService businessService;

	public BusinessController(BusinessService businessService) {
		this.businessService = businessService;
	}

	/** BIZ-01. 최초 생성은 {@code 201}, 같은 키의 재요청은 {@code 200} 이다. */
	@PostMapping
	public ResponseEntity<BusinessResponse> create(
			@RequestHeader("X-User-Id") long userId,
			@RequestHeader("Idempotency-Key") UUID idempotencyKey,
			@RequestBody BusinessRequests.Create request) {
		BusinessCreation creation = businessService.create(
				userId,
				idempotencyKey,
				request.name(),
				request.industry(),
				request.minimumReserveAmount(),
				request.openedOn());
		return ResponseEntity
				.status(creation.created() ? HttpStatus.CREATED : HttpStatus.OK)
				.eTag(etag(creation.business()))
				// 계약(BIZ-01 §2)이 요구하는 공개 자원 URI 다. 조회 경로는 BIZ-02 로
				// 이미 확정돼 있으므로 회원가입(AUTH-I03)과 달리 만들 수 있다.
				// Gateway 는 이 값을 그대로 보존한다 — 합성하지 않는다.
				.header(HttpHeaders.LOCATION, PUBLIC_PATH + "/" + creation.business().businessId())
				.body(BusinessResponse.of(creation.business()));
	}

	/** BIZ-04. {@code userId} 를 받지 않는다 — 헤더의 사용자만 본다. */
	@GetMapping
	public PageResponse<BusinessSummaryResponse> list(
			@RequestHeader("X-User-Id") long userId,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {
		if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
			throw new BusinessException(
					ErrorCode.VALIDATION_ERROR,
					List.of(ErrorResponse.FieldError.of(
							page < 0 ? "page" : "size",
							"page 는 0 이상, size 는 1~" + MAX_PAGE_SIZE + " 입니다.")));
		}
		// ORDER BY 가 없으면 PostgreSQL 이 행 순서를 보장하지 않아 페이지 경계에서
		// 중복·누락이 난다. 유일 컬럼을 정렬 키로 둬 결정적으로 만든다.
		Page<BusinessSummaryResponse> result =
				businessService.list(
						userId, PageRequest.of(page, size, Sort.by("businessMemberId")))
						.map(BusinessSummaryResponse::of);
		return PageResponse.of(
				result.getContent(), page, size, result.getTotalElements());
	}

	/** BIZ-02. {@code ETag} 를 준다 — 클라이언트가 BIZ-03 의 {@code If-Match} 에 쓴다. */
	@GetMapping("/{businessId}")
	public ResponseEntity<BusinessResponse> read(
			@RequestHeader("X-User-Id") long userId,
			@PathVariable String businessId) {
		BusinessView view = businessService.read(userId, businessId);
		return ResponseEntity.ok()
				.eTag(etag(view))
				.body(BusinessResponse.of(view));
	}

	/** BIZ-03. {@code If-Match} 불일치는 {@code 409 VERSION_CONFLICT} 다. */
	@PatchMapping("/{businessId}")
	public ResponseEntity<BusinessUpdateResponse> update(
			@RequestHeader("X-User-Id") long userId,
			@RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
			@PathVariable String businessId,
			@RequestBody BusinessRequests.Update request) {
		BusinessView view = businessService.update(
				userId,
				businessId,
				parseIfMatch(ifMatch),
				request.name(),
				request.industry(),
				request.minimumReserveAmount());
		return ResponseEntity.ok()
				.eTag(etag(view))
				.body(BusinessUpdateResponse.of(view));
	}

	/** {@code ETag} 는 따옴표로 감싼 값이다 (RFC 9110). {@code eTag()} 가 그대로 쓴다. */
	private static String etag(BusinessView view) {
		return "\"" + view.version() + "\"";
	}

	/**
	 * {@code If-Match: "7"} 에서 7 을 꺼낸다.
	 *
	 * <p>따옴표가 없거나 숫자가 아니면 <b>불일치가 아니라 형식 오류</b>다. 409 로 답하면
	 * 클라이언트가 "누가 먼저 바꿨다"로 읽고 재조회 후 같은 잘못된 값을 다시 보낸다.
	 *
	 * <p>{@code *} 는 받지 않는다. "존재하면 무엇이든"이라는 뜻인데, 이 자원은 이미
	 * 존재가 확인된 뒤 수정되므로 낙관적 락을 통째로 우회하는 것과 같다.
	 */
	private static long parseIfMatch(String ifMatch) {
		String value = ifMatch == null ? "" : ifMatch.trim();
		if (value.startsWith("W/")) {
			value = value.substring(2).trim();
		}
		if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
			value = value.substring(1, value.length() - 1);
		}
		try {
			return Long.parseLong(value);
		} catch (NumberFormatException malformed) {
			throw new BusinessException(
					ErrorCode.VALIDATION_ERROR,
					List.of(ErrorResponse.FieldError.of(
							"If-Match", "조회 응답의 ETag 값을 그대로 보내 주세요.")));
		}
	}
}

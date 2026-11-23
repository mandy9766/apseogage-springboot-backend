package com.ssafy.apseogage.gateway.card;

import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.card.RestCardClient.Reply;
import com.ssafy.apseogage.gateway.card.RestCardClient.Scope;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * CARD-01~08 공개 라우팅 (S15P21A308-300, {@code docs/api-spec/endpoints/card.md}).
 *
 * <p><b>여기가 Ownership 을 판정하는 자리다</b> (CLAUDE.md §5). {@code RecurringCandidateGatewayController}(438)와
 * 같은 판정이다 — 토큰 → 권한 캐시 → 내부 숫자 ID. 없는 사업장·매장과 남의 것을 구분하지 않고 둘 다 {@code 404} 다.
 * CARD-01 만 사업장을 지목하지 않아 사용자만 확인한다.
 *
 * <p>본문은 {@link JsonNode} 로 그대로 통과시킨다. 계약의 모양을 아는 것은 Simulation 이고, Gateway 가
 * 한 번 더 타입을 갖으면 두 곳을 같이 고쳐야 한다. 예외는 CARD-06 — 내부 Controller 가 범위를 본문으로
 * 받아 {@link RestCardClient#operatingProfile} 이 허용 필드만 옮기고 범위를 주입한다.
 */
@RestController
@RequestMapping(value = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Card", description = "카드 프리셋·직접 카드 CRUD·운영 유형·타임라인·미리보기. 인증과 Ownership 판정이 필요하다.")
public class CardGatewayController {

	private static final String SCENARIO = "/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}";

	private final GatewayUserContext context;
	private final RestCardClient client;

	public CardGatewayController(GatewayUserContext context, RestCardClient client) {
		this.context = context;
		this.client = client;
	}

	@GetMapping("/card-presets")
	@Operation(summary = "CARD-01 기본 카드 프리셋 조회", description = "정적 카탈로그. 사업장 Ownership 판정 대상이 아니다 — 로그인 사용자면 된다.")
	public JsonNode presets(@RequestParam(required = false) String category,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
			HttpServletRequest request) {
		if (category != null && !category.matches("[A-Z_]+")) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		long userId = context.internalUserId(request);
		return client.presets(userId, GatewayUserContext.requestId(request), category, page, size).body();
	}

	@PostMapping(value = SCENARIO + "/cards", consumes = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "CARD-02 카드 추가",
			description = """
					최초 201 + Location + ETag. 같은 Idempotency-Key 재요청은 200 + 기존 카드이고,
					같은 키에 다른 본문이면 409 IDEMPOTENCY_KEY_REUSED 다 (Spec 결정 ⑧).
					Idempotency-Key 와 If-Match 가 필수다.""")
	public ResponseEntity<JsonNode> addCard(@PathVariable String businessId, @PathVariable String storeId,
			@PathVariable String scenarioId,
			@RequestHeader(value = "Idempotency-Key", required = false) String key,
			@RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
			@RequestBody JsonNode body, HttpServletRequest request) {
		validateKey(key);
		Reply reply = client.addCard(scope(request, businessId, storeId), scenarioId, requireIfMatch(ifMatch), key, body);
		return ResponseEntity.status(reply.status())
				.eTag(reply.etag())
				.location(cardLocation(businessId, storeId, scenarioId, reply.body()))
				.body(reply.body());
	}

	@PatchMapping(value = SCENARIO + "/cards/{cardId}", consumes = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "CARD-03 카드 수정·비활성·잠금", description = "If-Match 필수. 낡은 버전이면 409 이고 저장되지 않는다.")
	public ResponseEntity<JsonNode> patchCard(@PathVariable String businessId, @PathVariable String storeId,
			@PathVariable String scenarioId, @PathVariable String cardId,
			@RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
			@RequestBody JsonNode body, HttpServletRequest request) {
		Reply reply = client.patchCard(scope(request, businessId, storeId), scenarioId, cardId, requireIfMatch(ifMatch), body);
		return ResponseEntity.status(reply.status()).eTag(reply.etag()).body(reply.body());
	}

	@DeleteMapping(SCENARIO + "/cards/{cardId}")
	@Operation(summary = "CARD-04 카드 삭제", description = "204 + ETag. If-Match 필수.")
	public ResponseEntity<Void> deleteCard(@PathVariable String businessId, @PathVariable String storeId,
			@PathVariable String scenarioId, @PathVariable String cardId,
			@RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
			HttpServletRequest request) {
		Reply reply = client.deleteCard(scope(request, businessId, storeId), scenarioId, cardId, requireIfMatch(ifMatch));
		return ResponseEntity.status(reply.status()).eTag(reply.etag()).build();
	}

	@PostMapping(value = SCENARIO + "/operating-profile", consumes = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "CARD-06 운영 유형 적용·자동 배치", description = "N ≤ N_TARGET 이면 200 + 결과, 아니면 202 + jobId (Location 은 Job 상태 조회). Idempotency-Key 는 202 경로에서만 쓰이며 선택이다.")
	public ResponseEntity<JsonNode> operatingProfile(@PathVariable String businessId, @PathVariable String storeId,
			@PathVariable String scenarioId,
			@RequestHeader(value = "Idempotency-Key", required = false) String key,
			@RequestBody JsonNode body, HttpServletRequest request) {
		if (key != null) validateKey(key);
		Reply reply = client.operatingProfile(scope(request, businessId, storeId), scenarioId, key, body);
		var response = ResponseEntity.status(reply.status());
		if (reply.status() == 202) response.location(jobLocation(businessId, reply.body()));
		return response.body(reply.body());
	}

	@GetMapping("/businesses/{businessId}/stores/{storeId}/optimizations/{optimizationId}")
	@Operation(summary = "OPT-02 탐색 결과 조회", description = "인증된 사업장·매장 범위의 저장된 추천안을 조회한다. 유효 후보가 없어도 200 결과다.")
	public ResponseEntity<JsonNode> optimization(@PathVariable String businessId, @PathVariable String storeId,
			@PathVariable String optimizationId, HttpServletRequest request) {
		Reply reply = client.optimization(scope(request, businessId, storeId), optimizationId);
		return ResponseEntity.status(reply.status()).body(reply.body());
	}

	@PatchMapping(value = SCENARIO + "/timeline", consumes = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "CARD-07 타임라인 실행 월 편집", description = "여러 카드의 실행 월·운영 유형을 한 트랜잭션으로 승인 저장한다.")
	public ResponseEntity<JsonNode> timeline(@PathVariable String businessId, @PathVariable String storeId,
			@PathVariable String scenarioId, @RequestBody JsonNode body, HttpServletRequest request) {
		Reply reply = client.timeline(scope(request, businessId, storeId), scenarioId, body);
		return ResponseEntity.status(reply.status()).body(reply.body());
	}

	@PostMapping(value = SCENARIO + "/preview", consumes = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "CARD-08 편집기 미리보기", description = "저장하지 않는 동기 계산. inputVersion 은 그대로 되돌아오고 scenarioVersion 이 어긋나면 previewStatus=STALE 이다.")
	public ResponseEntity<JsonNode> preview(@PathVariable String businessId, @PathVariable String storeId,
			@PathVariable String scenarioId, @RequestBody JsonNode body, HttpServletRequest request) {
		Reply reply = client.preview(scope(request, businessId, storeId), scenarioId, body);
		return ResponseEntity.status(reply.status()).body(reply.body());
	}

	/** 438 과 같은 판정. 없는 사업장·매장과 남의 것을 구분하지 않는다. */
	private Scope scope(HttpServletRequest request, String businessId, String storeId) {
		var permissions = context.permissions(request);
		long userId = GatewayUserContext.requireInternalUserId(permissions);
		UserPermissions.BusinessAccess access = permissions.access(businessId).orElseThrow(BusinessException::notFound);
		if (userId <= 0 || !access.hasInternalMapping()) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		Long internalStoreId = access.internalStoreIds().get(storeId);
		if (!access.storeIds().contains(storeId) || internalStoreId == null || internalStoreId <= 0) throw BusinessException.notFound();
		return new Scope(userId, access.internalBusinessId(), internalStoreId, GatewayUserContext.requestId(request));
	}

	/** 필수 입력 헤더 누락은 {@code 400} 이다 (공통규약 §7). {@code 428} 을 쓰지 않는다 — 계약에 없다. */
	private static String requireIfMatch(String ifMatch) {
		if (ifMatch == null || ifMatch.isBlank()) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		return ifMatch;
	}

	private static void validateKey(String key) {
		try {
			UUID.fromString(key);
		} catch (IllegalArgumentException | NullPointerException e) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
	}

	private static URI cardLocation(String businessId, String storeId, String scenarioId, JsonNode body) {
		String cardId = body == null ? null : body.path("cardId").asString(null);
		if (cardId == null || !cardId.matches("card_[A-Za-z0-9]+")) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		return URI.create("/api/v1/businesses/" + businessId + "/stores/" + storeId + "/scenarios/" + scenarioId + "/cards/" + cardId);
	}

	private static URI jobLocation(String businessId, JsonNode body) {
		String jobId = body == null ? null : body.path("jobId").asString(null);
		if (jobId == null || !jobId.matches("job_[A-Za-z0-9]+")) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		return URI.create("/api/v1/businesses/" + businessId + "/jobs/" + jobId);
	}
}

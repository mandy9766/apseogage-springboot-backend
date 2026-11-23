package com.ssafy.apseogage.simulation.card.presentation;

import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Creation;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Snapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.web.InternalContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Clock;
import java.time.OffsetDateTime;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * CARD-02·03·04 직접 카드 CRUD 내부 API (S15P21A308-300, {@code card.md} [CARD-02]~[CARD-04]).
 *
 * <p>{@link InternalTimelineController}(CARD-07)와 같은 규약이다 — 호출자는 Gateway 뿐이고,
 * {@code /internal/**} 은 Nginx 가 외부에서 차단하며 {@code @Profile("api")} 로 worker 노드가 두 번째
 * 진입점이 되지 않게 한다(NFR-009). 문맥은 {@link InternalContext} 헤더로 받는다(공통규약 §13.2).
 * Ownership 은 Gateway 가 끝냈고, 저장 계층이 {@code businessId}·{@code storeId} 를 다시 조건에 넣는다(NFR-007).
 *
 * <p><b>응용 로직은 여기 없다.</b> {@code CardStorageService} 가 BE-029 로 이미 다 갖고 있다 — 이 Controller 는
 * 공개 계약의 모양을 저장 계층의 모양으로 바꾸고({@link CardEffectPayload} 어댑터), {@code If-Match} 를
 * {@code expectedVersion} 으로, 새 {@code scenarioVersion} 을 {@code ETag} 로 옮길 뿐이다.
 */
@RestController
@Profile("api")
@RequestMapping("/internal/scenarios")
@Tag(name = "직접 카드 CRUD (내부)", description = """
		CARD-02 추가 · CARD-03 수정·비활성·잠금 · CARD-04 삭제. 호출자는 Gateway 뿐이다.
		If-Match 가 현재 scenarioVersion 이 아니면 409 이며 아무것도 저장하지 않는다.
		계약 정본: docs/api-spec/endpoints/card.md [CARD-02]~[CARD-04]""")
public class InternalCardController {

	private final CardStorageService cards;
	private final Clock clock;

	public InternalCardController(CardStorageService cards, Clock clock) {
		this.cards = cards;
		this.clock = clock;
	}

	@PostMapping("/{scenarioId}/cards")
	@Operation(summary = "CARD-02 카드 추가",
			description = """
					최초 201 + ETag(새 scenarioVersion). 같은 Idempotency-Key 재요청은 200 + 기존 카드다.
					같은 키에 다른 본문이면 409 IDEMPOTENCY_KEY_REUSED. 일정 미선택은 INCOMPLETE 로 저장된다.""")
	public ResponseEntity<CardResponse> add(
			@PathVariable String scenarioId,
			InternalContext context,
			@RequestHeader(value = "If-Match", required = false) String ifMatch,
			@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
			@Valid @RequestBody CardCreateRequest request) {
		Scope scope = scope(context);
		long expected = expectedVersion(ifMatch);
		if (idempotencyKey == null || idempotencyKey.isBlank()) invalid();
		OffsetDateTime now = OffsetDateTime.now(clock);

		// 요청 해시에 expectedVersion 을 넣지 않는다 — 넣으면 ETag 를 다시 읽고 재시도한 요청,
		// 즉 멱등성이 실제로 필요한 그 경로가 "다른 본문" 으로 판정돼 409 가 된다 (Spec 결정 ⑧).
		Creation created = cards.add(scope, scenarioId, expected, request.toDomain(now),
				idempotencyKey.trim(), CardRequestHash.of(request));

		return ResponseEntity.status(created.reused() ? HttpStatus.OK : HttpStatus.CREATED)
				.eTag(etag(created.snapshot()))
				.body(CardResponse.from(created.snapshot(), created.cardId()));
	}

	@PatchMapping("/{scenarioId}/cards/{cardId}")
	@Operation(summary = "CARD-03 카드 수정·비활성·잠금", description = "부재 필드는 유지, null 은 지우기(runDurationMonths 만). 잠긴 카드의 일정 변경은 422.")
	public ResponseEntity<CardResponse> patch(
			@PathVariable String scenarioId,
			@PathVariable String cardId,
			InternalContext context,
			@RequestHeader(value = "If-Match", required = false) String ifMatch,
			@RequestBody JsonNode body) {
		Scope scope = scope(context);
		long expected = expectedVersion(ifMatch);
		OffsetDateTime now = OffsetDateTime.now(clock);

		CardSnapshot current = cards.read(scope, scenarioId).cards().stream()
				.filter(c -> cardId.equals(c.cardId())).findFirst()
				.orElseThrow(BusinessException::notFound);
		Snapshot after = cards.update(scope, scenarioId, expected, cardId, CardPatchRequest.from(body, current, now));

		return ResponseEntity.ok()
				.eTag(etag(after))
				.body(CardResponse.from(after, cardId));
	}

	@DeleteMapping("/{scenarioId}/cards/{cardId}")
	@Operation(summary = "CARD-04 카드 삭제", description = "204 + ETag(새 scenarioVersion).")
	public ResponseEntity<Void> delete(
			@PathVariable String scenarioId,
			@PathVariable String cardId,
			InternalContext context,
			@RequestHeader(value = "If-Match", required = false) String ifMatch) {
		Snapshot after = cards.delete(scope(context), scenarioId, expectedVersion(ifMatch), cardId);
		return ResponseEntity.noContent().eTag(etag(after)).build();
	}

	private static Scope scope(InternalContext context) {
		if (!context.hasStore()) {
			// 매장 범위가 없는 호출은 이 자원을 지목할 수 없다. 존재 여부를 알려주지 않는다.
			throw BusinessException.notFound();
		}
		return new Scope(context.userId(), context.businessId(), context.storeId());
	}

	/**
	 * {@code If-Match: "3"} 또는 {@code W/"3"} → 3. 누락·형식 오류는 {@code 400} 이다 (공통규약 §7 — 필수 입력 헤더).
	 * 버전 불일치의 {@code 409} 는 저장 계층이 판정한다.
	 */
	static long expectedVersion(String ifMatch) {
		if (ifMatch == null || ifMatch.isBlank()) invalid();
		String raw = ifMatch.trim();
		if (raw.startsWith("W/")) raw = raw.substring(2);
		if (raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) raw = raw.substring(1, raw.length() - 1);
		try {
			return Long.parseLong(raw);
		} catch (NumberFormatException malformed) {
			invalid();
			return 0;
		}
	}

	private static String etag(Snapshot snapshot) {
		return "\"" + snapshot.scenarioVersion() + "\"";
	}

	private static void invalid() {
		throw new BusinessException(ErrorCode.VALIDATION_ERROR);
	}
}

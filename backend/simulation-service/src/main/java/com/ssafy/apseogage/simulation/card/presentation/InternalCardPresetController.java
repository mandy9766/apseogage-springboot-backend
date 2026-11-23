package com.ssafy.apseogage.simulation.card.presentation;

import com.ssafy.apseogage.simulation.card.application.CardPresetService;
import com.ssafy.apseogage.simulation.card.domain.CardPreset;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.web.InternalContextResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * CARD-01 기본 카드 프리셋 조회 내부 API (S15P21A308-300, {@code card.md} [CARD-01]).
 *
 * <p><b>사업장 범위가 없는 유일한 카드 경로다.</b> 프리셋 카탈로그는 정적이라 Ownership 판정 대상이 아니다.
 * 그래서 {@link com.ssafy.apseogage.simulation.common.web.InternalContext} 를 받을 수 없다 — 그 리졸버는
 * {@code X-Business-Id} 를 필수로 요구한다. 대신 {@code X-User-Id}·{@code X-Internal-Caller} 두 헤더만
 * 직접 확인하고, 없으면 리졸버와 같은 이유로 {@code 401} 이다 (이 값은 클라이언트 입력이 아니라 Gateway 가
 * 붙이는 인증 결과다).
 */
@RestController
@Profile("api")
@Tag(name = "카드 프리셋 (내부)", description = "CARD-01 — 정적 카탈로그. 호출자는 Gateway 뿐이다.")
public class InternalCardPresetController {

	private static final int MAX_SIZE = 100;

	private final CardPresetService presets;

	public InternalCardPresetController(CardPresetService presets) {
		this.presets = presets;
	}

	@GetMapping("/internal/card-presets")
	@Operation(summary = "CARD-01 기본 카드 프리셋 조회", description = "category=ALL 또는 생략이면 전체. industry 는 미승인 제안이라 받지 않는다.")
	public CardPresetResponse list(
			@RequestHeader(value = InternalContextResolver.USER_ID, required = false) String userId,
			@RequestHeader(value = InternalContextResolver.CALLER, required = false) String caller,
			@RequestParam(required = false) String category,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		requireCaller(userId, caller);
		if (page < 0 || size < 1) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		return CardPresetResponse.of(presets.list(category(category), null), page, Math.min(size, MAX_SIZE));
	}

	private static void requireCaller(String userId, String caller) {
		if (caller == null || caller.isBlank()) throw new BusinessException(ErrorCode.UNAUTHORIZED);
		try {
			if (Long.parseLong(userId.trim()) <= 0) throw new BusinessException(ErrorCode.UNAUTHORIZED);
		} catch (NumberFormatException | NullPointerException malformed) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
	}

	private static CardPreset.Category category(String raw) {
		if (raw == null || raw.isBlank() || "ALL".equals(raw)) return null;
		try {
			return CardPreset.Category.valueOf(raw);
		} catch (IllegalArgumentException unknown) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
	}
}

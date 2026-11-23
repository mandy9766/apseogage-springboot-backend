package com.ssafy.apseogage.simulation.ai.commercialarea.presentation;

import com.ssafy.apseogage.simulation.ai.commercialarea.domain.YearQuarter;
import com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure.SeoulCommercialAreaCsvLoader;
import com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure.SeoulCommercialAreaLoader;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.web.InternalContextResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.UncheckedIOException;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * 서울 상권 자료 적재 트리거 (Spec 2026-09-26 D). <b>운영자 전용이다.</b>
 *
 * <p>{@code /internal/**} 은 Nginx 가 외부로 라우팅하지 않는다. 운영자는 컨테이너 안에서
 * 부른다 — {@code docker compose exec simulation-service curl ...}
 * ({@code docs/runbooks/commercial-area-load.md}).
 *
 * <p>사업장 범위가 없는 참조 자료라 {@code InternalContext} 를 받지 않는다. 누가 불렀는지는
 * {@code X-Internal-Caller} 로 남긴다 — 없으면 {@code 401} 이다.
 *
 * <p><b>멱등이다.</b> 같은 분기를 다시 적재하면 {@code (행정동, 업종, 분기)} UNIQUE 로 덮어쓴다.
 * 제공 기관이 자료를 고쳐 다시 내면 다시 부르면 된다.
 */
@RestController
@Profile("api")
@Tag(name = "Commercial Area (내부)", description = """
		서울시 상권분석서비스 자료 적재. 운영자 전용 — 외부 라우팅 없음.
		Spec 정본: docs/specs/2026-09-26-ai-chat-demo-upgrade.md §D""")
public class InternalCommercialAreaLoadController {

	private static final Logger log = LoggerFactory.getLogger(InternalCommercialAreaLoadController.class);

	private final SeoulCommercialAreaLoader apiLoader;
	private final SeoulCommercialAreaCsvLoader csvLoader;

	public InternalCommercialAreaLoadController(
			Optional<SeoulCommercialAreaLoader> apiLoader, SeoulCommercialAreaCsvLoader csvLoader) {
		// 인증키가 없으면 API 적재 빈이 없다. 그래도 CSV 는 적재할 수 있어야 한다.
		this.apiLoader = apiLoader.orElse(null);
		this.csvLoader = csvLoader;
	}

	@Operation(summary = "상권 자료 한 분기 적재",
			description = "source=API 는 서울 열린데이터광장 OpenAPI(인증키 필요), source=CSV 는 "
					+ "설정 디렉터리의 고정 파일 두 개를 읽는다. 같은 분기를 다시 적재해도 행이 늘지 않는다.")
	@PostMapping("/internal/commercial-area/loads")
	public LoadResponse load(
			@RequestHeader(value = InternalContextResolver.CALLER, required = false) String caller,
			@RequestBody LoadRequest request) {

		if (caller == null || caller.isBlank()) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		YearQuarter quarter = YearQuarter.parse(request == null ? null : request.yearQuarter());
		if (quarter == null) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"yearQuarter 는 20252 처럼 연도 4자리 + 분기 1자리입니다.");
		}
		String source = request.source() == null ? "API" : request.source().trim().toUpperCase();

		int applied = switch (source) {
			case "API" -> fromApi(quarter);
			case "CSV" -> fromCsv(quarter);
			default -> throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"source 는 API 또는 CSV 입니다.");
		};

		log.info("ai.commercial_area.trigger caller={} source={} quarter={} applied={}",
				caller.trim(), source, quarter.code(), applied);
		return new LoadResponse(quarter.code(), source, applied);
	}

	private int fromApi(YearQuarter quarter) {
		if (apiLoader == null) {
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE,
					"서울 열린데이터광장 인증키가 설정되지 않았습니다. source=CSV 로 적재하세요.");
		}
		try {
			return apiLoader.load(quarter);
		} catch (IllegalStateException e) {
			// 제공 기관 장애. 원인 메시지에 URL(인증키)이 담길 수 있어 응답·로그에 넣지 않는다.
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE,
					"서울 열린데이터광장 호출에 실패했습니다. 잠시 후 다시 하거나 source=CSV 로 적재하세요.");
		}
	}

	private int fromCsv(YearQuarter quarter) {
		try {
			return csvLoader.load(quarter);
		} catch (IllegalArgumentException | UncheckedIOException e) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, e.getMessage());
		}
	}

	/**
	 * @param yearQuarter 기준 분기 ({@code 20252} = 2025년 2분기)
	 * @param source      {@code API}(기본) 또는 {@code CSV}
	 */
	public record LoadRequest(String yearQuarter, String source) {
	}

	/** @param applied 반영된 행 수. 0 이면 그 분기 자료가 없다 */
	public record LoadResponse(String yearQuarter, String source, int applied) {
	}
}

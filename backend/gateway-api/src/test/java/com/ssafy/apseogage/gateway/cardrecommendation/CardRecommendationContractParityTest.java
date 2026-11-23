package com.ssafy.apseogage.gateway.cardrecommendation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Gateway 와 Simulation 의 {@code CARD-10} 요청·응답 모양이 같은지 본다.
 *
 * <p><b>왜 필요한가.</b> 두 서비스가 공유하는 모듈이 없어 같은 계약을 레코드 둘로 복제해
 * 놨다. 한쪽에 필드를 더하면 Gateway 가 그 필드를 받아 놓고 <b>직렬화에서 조용히
 * 빠뜨린다</b> — 400 도 500 도 나지 않고 추천만 근거 하나가 빈 채로 만들어진다.
 * 조용히 틀리는 종류라 테스트로 박는다.
 *
 * <p>{@code CardImpactContractParityTest} 와 같은 방식이다 — Gateway 쪽은 리플렉션으로,
 * Simulation 쪽은 소스 파싱으로 본다. Gradle 모듈이 갈라져 있어 Gateway 테스트가
 * Simulation 클래스를 import 할 수 없다.
 */
class CardRecommendationContractParityTest {

	/** Gradle 테스트 작업 디렉터리는 모듈 루트다 ({@code backend/gateway-api}). */
	private static final Path SIMULATION_DIR = Path.of("..", "simulation-service", "src",
		"main", "java", "com", "ssafy", "apseogage", "simulation", "ai", "cardrecommendation",
		"presentation");

	private static String sourceOf(String fileName) {
		Path path = SIMULATION_DIR.resolve(fileName);
		try {
			return Files.readString(path, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new UncheckedIOException(
				"Simulation 레코드를 찾지 못했다: " + path.toAbsolutePath(), e);
		}
	}

	/**
	 * 소스에서 레코드 컴포넌트 이름을 뽑는다.
	 *
	 * <p>대상 레코드에 제네릭 안의 쉼표가 없다({@code List<Effect>}·{@code List<String>}).
	 * 그런 타입이 생기면 이 파싱이 먼저 깨져서 알려 준다 — 조용히 틀리지 않는다.
	 */
	private static List<String> componentsOf(String source, String recordName) {
		int declaration = source.indexOf("record " + recordName + "(");
		assertThat(declaration)
			.withFailMessage("소스에서 record %s 를 찾지 못했다", recordName)
			.isGreaterThanOrEqualTo(0);

		int open = source.indexOf('(', declaration);
		int close = source.indexOf(") {", open);
		assertThat(close)
			.withFailMessage("record %s 의 컴포넌트 목록이 닫히지 않았다", recordName)
			.isGreaterThan(open);

		List<String> names = new ArrayList<>();
		for (String part : source.substring(open + 1, close).split(",")) {
			String trimmed = part.trim();
			if (!trimmed.isEmpty()) {
				names.add(trimmed.substring(trimmed.lastIndexOf(' ') + 1));
			}
		}
		return names;
	}

	private static List<String> componentsOf(Class<?> type) {
		return Arrays.stream(type.getRecordComponents())
			.map(RecordComponent::getName)
			.toList();
	}

	private static void assertSameShape(
		Class<?> gatewayType, String fileName, String recordName) {

		List<String> gateway = componentsOf(gatewayType);
		List<String> simulation = componentsOf(sourceOf(fileName), recordName);

		assertThat(gateway)
			.withFailMessage("Gateway 와 Simulation 의 %s 필드가 갈라졌다.%n"
				+ "Gateway:    %s%nSimulation: %s%n"
				+ "한쪽만 고치면 Gateway 가 그 필드를 조용히 빠뜨린다.",
				recordName, gateway, simulation)
			.containsExactlyElementsOf(simulation);
	}

	@Test
	@DisplayName("요청 본문 필드가 두 서비스에서 같다")
	void requestShapesMatch() {
		assertSameShape(CardRecommendationResponses.Request.class,
			"CardRecommendationRequest.java", "CardRecommendationRequest");
	}

	@Test
	@DisplayName("직접 효과 필드가 두 서비스에서 같다 — 값·기간은 어느 쪽도 받지 않는다")
	void effectShapesMatch() {
		assertSameShape(CardRecommendationResponses.Effect.class,
			"CardRecommendationRequest.java", "Effect");

		assertThat(componentsOf(CardRecommendationResponses.Effect.class))
			.withFailMessage("추천은 입력 전 안내다. 값·기간을 받으면 상류로 흘러갈 경로가 생긴다.")
			.doesNotContain("value", "durationMonths", "valueUnit");
	}

	@Test
	@DisplayName("응답 최상위 필드가 두 서비스에서 같다")
	void responseShapesMatch() {
		assertSameShape(CardRecommendationResponses.Recommendation.class,
			"CardRecommendationResponse.java", "CardRecommendationResponse");
	}

	@Test
	@DisplayName("근거 시점 필드가 두 서비스에서 같다")
	void contextShapesMatch() {
		assertSameShape(CardRecommendationResponses.Context.class,
			"CardRecommendationResponse.java", "Context");
	}

	@Test
	@DisplayName("추천 항목 필드가 두 서비스에서 같다")
	void suggestionShapesMatch() {
		assertSameShape(CardRecommendationResponses.Suggestion.class,
			"CardRecommendationResponse.java", "Suggestion");
	}

	@Test
	@DisplayName("출처 필드가 두 서비스에서 같다")
	void sourceRefShapesMatch() {
		assertSameShape(CardRecommendationResponses.SourceRef.class,
			"CardRecommendationResponse.java", "SourceRef");
	}

	@Test
	@DisplayName("추천 항목에 수치 필드가 없다 — 정량 표현은 응답 모양부터 막는다")
	void suggestionCarriesNoNumbers() {
		assertThat(componentsOf(CardRecommendationResponses.Suggestion.class))
			.doesNotContain("value", "amount", "rate", "durationMonths", "months");
	}
}

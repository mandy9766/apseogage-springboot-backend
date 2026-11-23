package com.ssafy.apseogage.gateway.cardimpact;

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
 * Gateway 와 Simulation 의 {@code CARD-09} 요청 모양이 같은지 본다.
 *
 * <p><b>왜 필요한가.</b> 두 서비스가 공유하는 모듈이 없어 같은 계약을 레코드 둘로 복제해
 * 놨다. 한쪽에 필드를 더하면 Gateway 가 그 필드를 받아 놓고 <b>직렬화에서 조용히
 * 빠뜨린다</b> — 400 도 500 도 나지 않고 요약만 근거 하나가 빈 채로 만들어진다.
 * 조용히 틀리는 종류라 테스트로 박는다.
 *
 * <p><b>왜 소스를 읽는가.</b> Gradle 모듈이 갈라져 있어 Gateway 테스트가 Simulation
 * 클래스를 import 할 수 없다. 파일시스템에서 읽는 것은 이 저장소의 기존 방식이다 —
 * {@code AiServiceWiringTest} 가 {@code application.yml} 을 같은 방식으로 읽는다.
 *
 * <p>Gateway 쪽은 리플렉션으로 본다. 소스 파싱보다 정확하고, 한쪽이라도 실물이면
 * 파싱이 틀렸을 때 그 사실이 드러난다.
 */
class CardImpactContractParityTest {

	/** Gradle 테스트 작업 디렉터리는 모듈 루트다 ({@code backend/gateway-api}). */
	private static final Path SIMULATION_REQUEST = Path.of("..", "simulation-service", "src",
		"main", "java", "com", "ssafy", "apseogage", "simulation", "ai", "cardimpact",
		"presentation", "CardImpactSummaryRequest.java");

	private static String simulationSource() {
		try {
			return Files.readString(SIMULATION_REQUEST, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new UncheckedIOException(
				"Simulation 요청 레코드를 찾지 못했다: " + SIMULATION_REQUEST.toAbsolutePath(), e);
		}
	}

	/**
	 * 소스에서 레코드 컴포넌트 이름을 뽑는다.
	 *
	 * <p>두 레코드 모두 제네릭 안에 쉼표가 없다({@code List<Effect>}·{@code List<String>}).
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

	@Test
	@DisplayName("효과 필드가 두 서비스에서 같다")
	void effectShapesMatch() {
		List<String> gateway = componentsOf(CardImpactResponses.Effect.class);
		List<String> simulation = componentsOf(simulationSource(), "Effect");

		assertThat(gateway)
			.withFailMessage("Gateway 와 Simulation 의 효과 필드가 갈라졌다.%n"
				+ "Gateway:    %s%nSimulation: %s%n"
				+ "한쪽만 고치면 Gateway 가 그 필드를 조용히 빠뜨린다.", gateway, simulation)
			.containsExactlyElementsOf(simulation);
	}

	@Test
	@DisplayName("요청 본문 필드가 두 서비스에서 같다")
	void requestShapesMatch() {
		List<String> gateway = componentsOf(CardImpactResponses.Request.class);
		List<String> simulation = componentsOf(simulationSource(), "CardImpactSummaryRequest");

		assertThat(gateway)
			.withFailMessage("Gateway 와 Simulation 의 요청 필드가 갈라졌다.%n"
				+ "Gateway:    %s%nSimulation: %s", gateway, simulation)
			.containsExactlyElementsOf(simulation);
	}

	@Test
	@DisplayName("응답 필드는 CARD-09 계약 그대로다")
	void responseShapeMatchesContract() {
		assertThat(componentsOf(CardImpactResponses.Summary.class))
			.containsExactly("status", "summary", "limitations");
	}
}

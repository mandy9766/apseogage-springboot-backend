package com.ssafy.apseogage.simulation.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

/**
 * {@code requestId} 가 <b>실제 로그 줄에 찍히는지</b> 확인한다.
 *
 * <p><b>왜 이 테스트가 있는가.</b> {@code RequestIdFilter} 는 처음부터 MDC 에
 * {@code requestId} 를 넣고 있었고, {@code ToolAuditLogger} 주석은 "로그 패턴으로
 * 따라온다" 고 적어 두었다. <b>그 패턴이 존재하지 않았다.</b>
 *
 * <ul>
 *   <li>{@code application.yml} 에 {@code logging} 절이 없었다
 *   <li>{@code logback.xml} 도 없었다
 *   <li>Spring Boot 기본 콘솔 패턴은 MDC 를 출력하지 않는다
 *   <li>{@code micrometer-tracing} 이 없어 correlation 패턴이 비어 있었다
 * </ul>
 *
 * <p>그래서 감사 로그에 요청 식별자가 한 글자도 없었다 — {@code BE-037} 완료 기준
 * "호출·출처·버전·성공·실패를 requestId 로 추적" 이 충족되지 않는 상태였다
 * ({@code S15P21A308-341}).
 *
 * <p><b>설정 문자열을 단언하지 않는다.</b> {@code logging.pattern.correlation} 이
 * 어떤 값인지 확인하는 것으로는 부족하다 — Boot 가 그것을 실제 콘솔 패턴에 끼워
 * 넣는지가 핵심이고, 그건 Boot 버전에 달렸다. <b>표준 출력을 가로채 실제 줄을 본다.</b>
 */
class RequestIdLoggingTest {

	private static final String SENTINEL = "req-test-0123456789";

	private final PrintStream realOut = System.out;

	@AfterEach
	void restore() {
		System.setOut(realOut);
		MDC.remove(RequestIdFilter.MDC_KEY);
	}

	@Configuration(proxyBeanMethods = false)
	static class Empty {
	}

	@Test
	@DisplayName("MDC 의 requestId 가 실제 로그 줄에 찍힌다")
	void requestIdReachesTheLogLine() {
		ByteArrayOutputStream captured = new ByteArrayOutputStream();

		// Boot 가 로깅을 초기화할 때부터 가로채야 패턴이 적용된 줄을 볼 수 있다.
		System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));

		try (ConfigurableApplicationContext context = new SpringApplicationBuilder(Empty.class)
				.web(org.springframework.boot.WebApplicationType.NONE)
				.properties(
						"spring.main.banner-mode=off",
						"spring.application.name=simulation-service",
						// application.yml 과 같은 값. 여기서 다시 주는 이유는 이 테스트가
						// 전체 컨텍스트를 띄우지 않기 때문이다 — 아래 별도 테스트가
						// application.yml 에 실제로 이 값이 있는지 확인한다.
						"logging.pattern.correlation="
								+ "[${spring.application.name:-},%X{requestId:--}] ")
				.run()) {

			MDC.put(RequestIdFilter.MDC_KEY, SENTINEL);
			LoggerFactory.getLogger(RequestIdLoggingTest.class).info("ai.tool.completed 확인용");
		}

		System.setOut(realOut);
		String output = captured.toString(StandardCharsets.UTF_8);

		assertThat(output)
				.as("로그 패턴이 MDC 를 출력하지 않으면 감사 로그에서 요청을 특정할 수 없다")
				.contains(SENTINEL);
	}

	@Test
	@DisplayName("MDC 가 비면 `-` 가 찍힌다 — 빈 칸과 구분된다")
	void absentRequestIdIsExplicit() {
		ByteArrayOutputStream captured = new ByteArrayOutputStream();
		System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));

		try (ConfigurableApplicationContext context = new SpringApplicationBuilder(Empty.class)
				.web(org.springframework.boot.WebApplicationType.NONE)
				.properties(
						"spring.main.banner-mode=off",
						"spring.application.name=simulation-service",
						"logging.pattern.correlation="
								+ "[${spring.application.name:-},%X{requestId:--}] ")
				.run()) {

			MDC.remove(RequestIdFilter.MDC_KEY);
			LoggerFactory.getLogger(RequestIdLoggingTest.class).info("필터를 타지 않은 로그");
		}

		System.setOut(realOut);
		String output = captured.toString(StandardCharsets.UTF_8);

		// "필터를 안 탄 로그"와 "ID 가 비어 있는 로그"를 구분할 수 있어야 한다.
		//
		// 애플리케이션 이름은 단언 대상으로 삼지 않는다 — Logback 은 JVM 당 한 번 초기화되므로
		// 같은 JVM 에서 먼저 뜬 컨텍스트(예: spring.application.name=simulation-a)의 값이 패턴에
		// 이미 박혀 있어, 이 자식 컨텍스트의 프로퍼티로는 바뀌지 않는다. 테스트 실행 순서에 따라
		// 깨지던 원인이다. 이 테스트가 지켜야 할 것은 requestId 자리의 `-` 표기다(NFR-024).
		// 패턴 자체가 선언돼 있는지는 patternIsDeclaredInApplicationYaml() 가 따로 본다.
		String line = output.lines()
				.filter(l -> l.contains("필터를 타지 않은 로그"))
				.findFirst()
				.orElseThrow(() -> new AssertionError("대상 로그를 찾지 못했다:\n" + output));
		assertThat(line).contains(",-]");
	}

	@Test
	@DisplayName("application.yml 이 실제로 그 패턴을 선언한다")
	void patternIsDeclaredInApplicationYaml() throws java.io.IOException {
		// 위 두 테스트는 패턴을 직접 주입해 "Boot 가 이 패턴을 쓰면 동작한다" 를 본다.
		// 그것만으로는 부족하다 — 배포되는 설정에 값이 없으면 운영 로그는 여전히 비어 있다.
		// AiServiceWiringTest 가 조건부 빈에서 겪은 것과 같은 종류의 공백이다.
		java.nio.file.Path yaml = moduleRoot().resolve("src/main/resources/application.yml");

		java.util.List<org.springframework.core.env.PropertySource<?>> sources =
				new org.springframework.boot.env.YamlPropertySourceLoader()
						.load("application", new org.springframework.core.io.FileSystemResource(yaml.toFile()));

		Object pattern = sources.stream()
				.map(src -> src.getProperty("logging.pattern.correlation"))
				.filter(java.util.Objects::nonNull)
				.findFirst()
				.orElse(null);

		assertThat(pattern)
				.as("이 값이 없으면 requestId 가 로그에 나오지 않는다 (BE-037 완료 기준)")
				.isNotNull();
		assertThat(pattern.toString()).contains("%X{requestId");
	}

	/** Gradle 은 모듈 디렉터리에서, IDE 는 저장소 루트에서 돌 수 있다. */
	private static java.nio.file.Path moduleRoot() {
		java.nio.file.Path here = java.nio.file.Path.of("").toAbsolutePath();
		if (java.nio.file.Files.exists(here.resolve("src/main/resources/application.yml"))) {
			return here;
		}
		java.nio.file.Path fromRoot = here.resolve("backend/simulation-service");
		if (java.nio.file.Files.exists(fromRoot.resolve("src/main/resources/application.yml"))) {
			return fromRoot;
		}
		throw new IllegalStateException("모듈 위치를 찾지 못했다. cwd=" + here);
	}
}

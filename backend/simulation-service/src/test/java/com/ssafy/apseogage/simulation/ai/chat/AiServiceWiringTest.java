package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.chat.infrastructure.AiServiceAnswerNarrator;
import com.ssafy.apseogage.simulation.ai.chat.infrastructure.AiServiceAnswerPlanner;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.FileSystemResource;

/**
 * {@code AI-I01}·{@code AI-I02} 클라이언트의 <b>배선</b>.
 *
 * <p><b>왜 이 테스트가 있는가.</b> 두 빈은 {@code @ConditionalOnExpression} 으로
 * {@code apseogage.ai.base-url} 을 요구하는데, <b>그 프로퍼티가 이 서비스의
 * {@code application.yml} 에 정의된 적이 없었다.</b> 그래서 어떤 배포 환경에서도 빈이
 * 만들어지지 않았고, 모든 질문이 {@code UNAVAILABLE} + <b>빈 수치</b>로 답했다
 * ({@code ChatAnswerService} 의 계획 실패 경로는 조회조차 하지 않는다).
 *
 * <p>테스트 298건이 전부 통과하는 동안 그랬다 — {@code ChatAnswerServiceTest} 가
 * 포트를 mock 으로 주입하기 때문이다. <b>단위 테스트는 배선을 보지 않는다.</b>
 *
 * <p>그래서 두 층으로 막는다.
 *
 * <ol>
 *   <li>{@link Condition} — 조건식이 값의 유무를 제대로 가르는가
 *   <li>{@link PropertyDeclaration} — 조건이 참조하는 프로퍼티가 실제로
 *       {@code application.yml} 에 <b>선언돼 있는가</b>. 이쪽이 실제 결함을 잡는 층이다
 * </ol>
 */
class AiServiceWiringTest {

	@Nested
	@DisplayName("조건식 — 값의 유무를 가른다")
	class Condition {

		// 두 클라이언트가 RestClient 를 직접 만들므로 자동설정이 필요하지 않다.
		private final ApplicationContextRunner runner = new ApplicationContextRunner()
				.withUserConfiguration(ClientConfig.class);

		@Configuration
		@Import({AiServiceAnswerPlanner.class, AiServiceAnswerNarrator.class})
		static class ClientConfig {
		}

		@Test
		@DisplayName("주소가 없으면 두 빈 모두 없다 — 미연동으로 안내된다")
		void absentWhenUnset() {
			runner.run(context -> {
				assertThat(context).doesNotHaveBean(AiServiceAnswerPlanner.class);
				assertThat(context).doesNotHaveBean(AiServiceAnswerNarrator.class);
			});
		}

		@Test
		@DisplayName("주소가 빈 문자열이어도 두 빈 모두 없다")
		void absentWhenBlank() {
			// @ConditionalOnProperty 는 빈 문자열을 "설정됨" 으로 본다.
			// @ConditionalOnExpression 을 쓰는 이유가 이것이다.
			runner.withPropertyValues("apseogage.ai.base-url=")
					.run(context -> {
						assertThat(context).doesNotHaveBean(AiServiceAnswerPlanner.class);
						assertThat(context).doesNotHaveBean(AiServiceAnswerNarrator.class);
					});
		}

		@Test
		@DisplayName("공백만 있어도 두 빈 모두 없다")
		void absentWhenWhitespace() {
			runner.withPropertyValues("apseogage.ai.base-url=   ")
					.run(context -> {
						assertThat(context).doesNotHaveBean(AiServiceAnswerPlanner.class);
						assertThat(context).doesNotHaveBean(AiServiceAnswerNarrator.class);
					});
		}

		@Test
		@DisplayName("주소가 있으면 두 빈이 등록된다")
		void presentWhenConfigured() {
			runner.withPropertyValues("apseogage.ai.base-url=http://ai-service:8000")
					.run(context -> {
						assertThat(context).hasSingleBean(AiServiceAnswerPlanner.class);
						assertThat(context).hasSingleBean(AiServiceAnswerNarrator.class);
					});
		}
	}

	@Nested
	@DisplayName("프로퍼티 선언 — 조건이 참조하는 키가 application.yml 에 있는가")
	class PropertyDeclaration {

		/** {@code @ConditionalOnExpression("!'${some.key:}'.isBlank()")} 에서 키를 뽑는다. */
		private static final Pattern CONDITION = Pattern.compile(
				"@ConditionalOnExpression\\(\\s*\"[^\"]*\\$\\{([A-Za-z0-9._-]+)");

		@Test
		@DisplayName("apseogage.ai.base-url 이 선언돼 있다")
		void aiBaseUrlDeclared() {
			assertThat(applicationYamlKeys())
					.as("이 키가 없으면 AI-I01·AI-I02 빈이 만들어지지 않아 챗봇이 문장을 만들지 못한다")
					.contains("apseogage.ai.base-url");
		}

		/**
		 * <b>이 서비스의 모든 조건부 배선을 한꺼번에 지킨다.</b>
		 *
		 * <p>키를 하나씩 나열하면 다음에 추가되는 클라이언트가 같은 방식으로 빠진다.
		 * 조건식을 코드에서 읽어 와 대조하므로 새 빈을 추가해도 자동으로 적용된다.
		 */
		@Test
		@DisplayName("@ConditionalOnExpression 이 참조하는 프로퍼티가 전부 선언돼 있다")
		void everyConditionalPropertyDeclared() {
			Set<String> declared = applicationYamlKeys();
			List<String> missing = new ArrayList<>();

			for (String key : conditionalPropertyKeys()) {
				if (!declared.contains(key)) {
					missing.add(key);
				}
			}

			assertThat(missing)
					.as("조건부 빈이 참조하는데 application.yml 에 없는 프로퍼티. "
							+ "기본값이 없으면 그 빈은 어떤 환경에서도 만들어지지 않는다")
					.isEmpty();
		}

		/** 조건식이 하나라도 잡혀야 위 테스트가 의미를 갖는다. */
		@Test
		@DisplayName("조건식을 실제로 찾아냈다 — 정규식이 죽지 않았다")
		void scannerFindsConditions() {
			assertThat(conditionalPropertyKeys()).isNotEmpty();
		}

		private static Set<String> conditionalPropertyKeys() {
			Path sources = moduleRoot().resolve("src/main/java");
			Set<String> keys = new LinkedHashSet<>();

			try (Stream<Path> files = Files.walk(sources)) {
				for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
					Matcher matcher = CONDITION.matcher(
							Files.readString(file, StandardCharsets.UTF_8));
					while (matcher.find()) {
						keys.add(matcher.group(1));
					}
				}
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
			return keys;
		}

		private static Set<String> applicationYamlKeys() {
			Path yaml = moduleRoot().resolve("src/main/resources/application.yml");
			Set<String> keys = new LinkedHashSet<>();

			try {
				// 문자열 검색이 아니라 실제 로더로 읽는다. 들여쓰기·문서 분리(---)를
				// 직접 해석하면 운영과 다른 판정을 하게 된다.
				List<PropertySource<?>> sources =
						new YamlPropertySourceLoader().load("application", new FileSystemResource(yaml.toFile()));
				for (PropertySource<?> source : sources) {
					if (source instanceof org.springframework.core.env.EnumerablePropertySource<?> e) {
						keys.addAll(List.of(e.getPropertyNames()));
					}
				}
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
			return keys;
		}

		/** Gradle 은 모듈 디렉터리에서 테스트를 돌리지만, IDE 는 저장소 루트일 수 있다. */
		private static Path moduleRoot() {
			Path current = Path.of("").toAbsolutePath();
			if (Files.exists(current.resolve("src/main/resources/application.yml"))) {
				return current;
			}
			Path fromRoot = current.resolve("backend/simulation-service");
			if (Files.exists(fromRoot.resolve("src/main/resources/application.yml"))) {
				return fromRoot;
			}
			throw new IllegalStateException(
					"simulation-service 모듈 위치를 찾지 못했다. cwd=" + current);
		}
	}
}

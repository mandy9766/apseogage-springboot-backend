package com.ssafy.apseogage.financial.integration;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 저장소 루트의 {@code .env} 를 읽는다.
 *
 * <p>PoC 테스트만 쓴다. Gradle 테스트 JVM 은 compose 처럼 {@code .env} 를 자동으로 읽지
 * 않는데, 실호출 PoC 는 개발자 로컬의 자격증명이 필요하다. 값을 소스에 두지 않으면서
 * "키를 채우고 테스트를 돌린다" 를 가능하게 하는 가장 짧은 길이다.
 *
 * <p>{@code .env} 는 커밋되지 않는다. 값이 없으면 PoC 테스트는 <b>실패가 아니라 건너뛴다</b> —
 * 자격증명이 없는 CI 와 팀원의 빌드를 깨지 않기 위해서다.
 */
final class DotEnv {

	private final Map<String, String> values;

	private DotEnv(Map<String, String> values) {
		this.values = values;
	}

	static DotEnv load() {
		Path path = repositoryRoot().resolve(".env");
		if (!Files.exists(path)) {
			return new DotEnv(Map.of());
		}
		try {
			Map<String, String> parsed = new HashMap<>();
			List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
			for (String line : lines) {
				String trimmed = line.trim();
				if (trimmed.isEmpty() || trimmed.startsWith("#")) {
					continue;
				}
				int separator = trimmed.indexOf('=');
				if (separator <= 0) {
					continue;
				}
				String key = trimmed.substring(0, separator).trim();
				String value = trimmed.substring(separator + 1).trim();
				if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
					value = value.substring(1, value.length() - 1);
				}
				parsed.put(key, value);
			}
			return new DotEnv(parsed);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** 환경변수가 있으면 그것이 이긴다 — CI 에서 Secret 으로 주입하는 경로를 막지 않는다. */
	String get(String key) {
		String fromEnvironment = System.getenv(key);
		if (fromEnvironment != null && !fromEnvironment.isBlank()) {
			return fromEnvironment;
		}
		String value = values.get(key);
		return value == null || value.isBlank() ? null : value;
	}

	String getOrDefault(String key, String fallback) {
		String value = get(key);
		return value == null ? fallback : value;
	}

	boolean has(String... keys) {
		for (String key : keys) {
			if (get(key) == null) {
				return false;
			}
		}
		return true;
	}

	/** 테스트 작업 디렉터리는 모듈 디렉터리다. {@code .env} 와 {@code docs/} 는 저장소 루트에 있다. */
	static Path repositoryRoot() {
		Path current = Path.of("").toAbsolutePath();
		while (current != null && !Files.exists(current.resolve("settings.gradle"))) {
			current = current.getParent();
		}
		if (current == null) {
			throw new IllegalStateException("저장소 루트(settings.gradle)를 찾지 못했다");
		}
		return current;
	}
}

package com.ssafy.apseogage.financial.integration;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import com.ssafy.apseogage.financial.integration.domain.MaskingRules;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * PoC 응답 덤프를 {@code docs/integration/samples/} 에 남긴다.
 *
 * <p>덤프는 "우리가 실제로 무엇을 받았는가" 의 증거다 — capability-matrix 의
 * `호출` 표기가 이 파일들을 근거로 삼는다.
 *
 * <p><b>마스킹은 화이트리스트가 아니라 블랙리스트로 한다.</b> 어떤 키를 남길지 고르는 대신
 * 어떤 키를 가릴지 정한다 — 제공자가 새 필드를 추가했을 때 자동으로 노출되는 쪽이
 * 자동으로 가려지는 쪽보다 낫다고 볼 수도 있지만, 여기서는 <b>새 필드가 새 계좌번호일
 * 가능성</b>이 더 무섭다. 그래서 아래 두 가지를 겹쳐 쓴다.
 * <ol>
 *   <li>알려진 민감 키 이름을 가린다</li>
 *   <li>{@link #assertNoSecretsLeaked}: 저장 후 파일 전체를 훑어 실제 자격증명·계좌번호
 *       문자열이 남아 있지 않은지 확인한다 (테스트로 고정)</li>
 * </ol>
 */
final class PoCDumpWriter {

	/**
	 * 전부 가린다. 식별할 필요가 없는 값이다.
	 *
	 * <p>{@code userName} / {@code userId} 가 여기 있는 이유 — 2026-09-09 첫 실행에서
	 * 계좌 목록 덤프에 예금주명이 그대로 남았다. 자격증명은 아니지만 이 파일은 저장소에
	 * 커밋되고, {@code field-mapping.md} §9 는 {@code userName} 을 "수집 목적 밖,
	 * 개인정보를 늘리지 않는다" 로 버리기로 이미 정했다. 저장하지 않기로 한 값을
	 * 증거 파일로 커밋하면 같은 값이 다른 경로로 남는 것이다.
	 */
	private static final Set<String> FULLY_MASKED = Set.of(
			"apiKey", "userKey", "apikey", "userkey", "token", "accessToken", "refreshToken", "ci",
			"userName", "userId", "email");

	/**
	 * 적요 — <b>끝의 숫자만</b> 가린다.
	 *
	 * <p>1원 인증 코드가 여기 들어온다. 제공자는 입금자명을 {@code "{표시명} {4자리}"} 로
	 * 적는다 (§2.9.1). <b>만료 전이면 실제로 쓸 수 있는 값</b>이라 커밋되는 파일에 남기면 안 된다.
	 *
	 * <p>적요 전체를 가리지 않는 이유는 나머지가 증거이기 때문이다 — "PoC B입금 3" 같은
	 * 값이 거래 식별과 정규화 검증에 쓰인다. 코드 자리만 가리면 둘 다 지킨다.
	 *
	 * <p>지금까지 새지 않은 것은 운이다. 기존 덤프가 계좌 A 것이고 1원 인증은 계좌 B 에서만
	 * 했다. <b>계좌 B 거래내역을 덤프하는 순간 샜다.</b>
	 */
	private static final Set<String> TRAILING_DIGIT_MASKED = Set.of("transactionSummary");

	/** 적요 끝의 3~6자리 숫자. 인증코드는 4자리지만 제공자가 바꿀 수 있어 여유를 둔다. */
	private static final java.util.regex.Pattern TRAILING_CODE =
			java.util.regex.Pattern.compile("(\\s)\\d{3,6}$");

	/** 뒤 4자리를 남긴다. 사용자가 어느 계좌인지 구분해야 한다 (FR-DATA-001). */
	private static final Set<String> ACCOUNT_NUMBER_KEYS = Set.of(
			"accountNo", "transactionAccountNo", "withdrawalAccountNo", "loanAccountNo",
			"linkedAccountNo", "depositAccountNo", "withdrawalAccountNumber");

	private final ObjectMapper objectMapper = new ObjectMapper();
	private final Path directory;

	PoCDumpWriter() {
		this.directory = DotEnv.repositoryRoot().resolve("docs/integration/samples");
	}

	Path directory() {
		return directory;
	}

	/** @param name 확장자 없는 파일 이름 */
	Path write(String name, JsonNode raw) {
		try {
			Files.createDirectories(directory);
			Path file = directory.resolve(name + ".json");
			JsonNode masked = mask(raw.deepCopy());
			Files.writeString(file, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(masked),
					StandardCharsets.UTF_8);
			return file;
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	Path writeText(String name, String content) {
		try {
			Files.createDirectories(directory);
			Path file = directory.resolve(name);
			Files.writeString(file, content, StandardCharsets.UTF_8);
			return file;
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private JsonNode mask(JsonNode node) {
		if (node instanceof ObjectNode object) {
			// Jackson 3 에는 fieldNames() 가 없다. propertyNames() 가 대체이고 Collection 을 준다.
			// 순회 중 put() 으로 값을 바꾸므로 이름 목록을 먼저 복사해 둔다.
			for (String field : List.copyOf(object.propertyNames())) {
				JsonNode value = object.get(field);
				if (value.isValueNode()) {
					if (FULLY_MASKED.contains(field)) {
						object.put(field, "****");
					}
					else if (ACCOUNT_NUMBER_KEYS.contains(field) && !value.asText().isBlank()) {
						object.put(field, MaskingRules.accountNumber(value.asText()));
					}
					else if (TRAILING_DIGIT_MASKED.contains(field)) {
						object.put(field, maskTrailingCode(value.asText()));
					}
				}
				else {
					mask(value);
				}
			}
		}
		else if (node instanceof ArrayNode array) {
			array.forEach(this::mask);
		}
		return node;
	}

	/**
	 * 적요 끝의 숫자를 {@code ****} 로 바꾼다. 숫자로 끝나지 않으면 그대로 둔다.
	 *
	 * <p>앞부분(표시명·거래 설명)은 살린다 — 가리면 "무엇을 받았는가" 의 증거가 사라진다.
	 */
	static String maskTrailingCode(String summary) {
		if (summary == null || summary.isBlank()) {
			return summary;
		}
		return TRAILING_CODE.matcher(summary).replaceFirst("$1****");
	}

	/**
	 * 저장된 덤프 전체를 훑어 실제 비밀이 남아 있지 않은지 확인한다.
	 *
	 * <p>키 이름 기반 마스킹은 제공자가 필드 이름을 바꾸거나 새 필드를 추가하면 뚫린다.
	 * 값 자체를 찾는 이 검사가 마지막 방어선이다.
	 */
	List<String> findLeaks(List<String> secrets) {
		try (var files = Files.walk(directory)) {
			return files
					.filter(Files::isRegularFile)
					.filter(path -> {
						try {
							String content = Files.readString(path, StandardCharsets.UTF_8);
							return secrets.stream().anyMatch(secret -> !secret.isBlank() && content.contains(secret));
						}
						catch (IOException e) {
							throw new UncheckedIOException(e);
						}
					})
					.map(path -> directory.relativize(path).toString())
					.toList();
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}

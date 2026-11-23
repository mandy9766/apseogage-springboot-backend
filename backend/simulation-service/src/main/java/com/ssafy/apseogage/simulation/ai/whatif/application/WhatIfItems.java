package com.ssafy.apseogage.simulation.ai.whatif.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code WHAT_IF_SIMULATE} 의 {@code items} 파라미터(JSON 배열 문자열) 읽기·쓰기 (Spec 2026-09-27-chat-plan-basket).
 *
 * <p>원소는 단일 파라미터와 같은 이름의 초안이다. 선언된 이름({@link WhatIfToolSpec#PARAMETERS})의 비어 있지 않은
 * 값만 남긴다 — 값의 뜻(사장님이 말했는가)은 {@link WhatIfDraftGuard} 가 원소마다 본다.
 */
public final class WhatIfItems {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** 원소 값 길이 상한 — 계획 이름이 길어도 파라미터 길이 상한을 넘지 않게 한다 (Tool 도 이름을 40자로 자른다). */
	private static final int MAX_VALUE_LENGTH = 40;

	private WhatIfItems() {
	}

	/** {@code items} → 원소 목록. 없거나 JSON 배열이 아니면 빈 목록(단일 파라미터로 본다). */
	public static List<Map<String, String>> parse(String raw) {
		if (raw == null || raw.isBlank()) {
			return List.of();
		}
		JsonNode root;
		try {
			root = JSON.readTree(raw);
		} catch (RuntimeException malformed) {
			return List.of();
		}
		if (root == null || !root.isArray()) {
			return List.of();
		}
		List<Map<String, String>> out = new ArrayList<>();
		for (JsonNode element : root) {
			if (!element.isObject()) {
				continue;
			}
			Map<String, String> item = new LinkedHashMap<>();
			for (String name : WhatIfToolSpec.PARAMETERS) {
				JsonNode value = element.get(name);
				if (value == null || !value.isValueNode() || value.isNull()) {
					continue;
				}
				String text = value.asText().trim();
				if (!text.isEmpty()) {
					item.put(name, text);
				}
			}
			// 값이 다 지워진 원소도 남긴다 — 계획 하나가 조용히 빠지지 않고 "무엇인지" 되묻게 된다.
			out.add(item);
		}
		return List.copyOf(out);
	}

	/** 원소 목록 → {@code items} 문자열. */
	static String format(List<Map<String, String>> items) {
		List<Map<String, String>> bounded = new ArrayList<>();
		for (Map<String, String> item : items) {
			Map<String, String> copy = new LinkedHashMap<>();
			item.forEach((name, value) -> copy.put(name,
					value.length() > MAX_VALUE_LENGTH ? value.substring(0, MAX_VALUE_LENGTH) : value));
			bounded.add(copy);
		}
		return JSON.writeValueAsString(bounded);
	}
}

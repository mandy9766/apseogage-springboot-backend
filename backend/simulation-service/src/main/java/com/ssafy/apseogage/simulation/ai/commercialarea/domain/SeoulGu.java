package com.ssafy.apseogage.simulation.ai.commercialarea.domain;

import java.util.Map;

/**
 * 서울 25개 자치구 — 행정동 코드 앞 5자리 → 구 이름 (Spec 2026-09-27-chat-agent-and-area-insights).
 *
 * <p>상권 원자료에는 구 이름이 없다. 구는 행정구역 코드 체계에서 고정이라 표로 둔다 — 조회하거나 추정하지 않는다.
 */
public final class SeoulGu {

	private static final Map<String, String> NAMES = Map.ofEntries(
			Map.entry("11110", "종로구"), Map.entry("11140", "중구"), Map.entry("11170", "용산구"),
			Map.entry("11200", "성동구"), Map.entry("11215", "광진구"), Map.entry("11230", "동대문구"),
			Map.entry("11260", "중랑구"), Map.entry("11290", "성북구"), Map.entry("11305", "강북구"),
			Map.entry("11320", "도봉구"), Map.entry("11350", "노원구"), Map.entry("11380", "은평구"),
			Map.entry("11410", "서대문구"), Map.entry("11440", "마포구"), Map.entry("11470", "양천구"),
			Map.entry("11500", "강서구"), Map.entry("11530", "구로구"), Map.entry("11545", "금천구"),
			Map.entry("11560", "영등포구"), Map.entry("11590", "동작구"), Map.entry("11620", "관악구"),
			Map.entry("11650", "서초구"), Map.entry("11680", "강남구"), Map.entry("11710", "송파구"),
			Map.entry("11740", "강동구"));

	private SeoulGu() {
	}

	/** 행정동 코드의 구 코드(앞 5자리). 짧으면 {@code null}. */
	public static String code(String adminDongCode) {
		return adminDongCode == null || adminDongCode.length() < 5 ? null : adminDongCode.substring(0, 5);
	}

	/** 행정동 코드가 속한 구 이름. 서울 밖·모르는 코드면 {@code null}. */
	public static String name(String adminDongCode) {
		String code = code(adminDongCode);
		return code == null ? null : NAMES.get(code);
	}
}

package com.ssafy.apseogage.financial.common.api;

import java.util.List;

/**
 * 목록 응답 (API 공통규약 §4).
 *
 * <p>단건 응답은 감싸지 않는다. <b>목록만</b> 페이지 정보로 감싼다 —
 * 총 개수와 다음 페이지 여부는 리소스 밖의 정보이기 때문이다.
 *
 * <p>{@code gateway-api} 의 같은 이름 클래스와 모양이 같다. 서비스끼리 컴파일 의존성을
 * 두지 않으므로({@code ArchitectureRulesTest}) 사본을 둔다 — {@code ErrorCode} · {@code ApiPaths}
 * 와 같은 방식이다. 모양을 바꾸면 두 곳을 함께 고친다.
 *
 * <pre>{@code
 * {
 *   "content": [ ... ],
 *   "page": { "number": 0, "size": 20, "totalElements": 132, "totalPages": 7, "hasNext": true }
 * }
 * }</pre>
 */
public record PageResponse<T>(List<T> content, PageInfo page) {

	/** 규약상 최대 100. 더 큰 값이 오면 잘라낸다. */
	public static final int MAX_SIZE = 100;

	public static final int DEFAULT_SIZE = 20;

	/**
	 * 페이지 정보.
	 *
	 * @param number 페이지 번호 (0부터)
	 * @param size 페이지 크기
	 * @param totalElements 전체 건수
	 * @param totalPages 전체 페이지 수
	 * @param hasNext 다음 페이지 존재 여부.
	 *     {@code number + 1 < totalPages} 로 계산할 수 있지만, 클라이언트가 매번 계산하다
	 *     경계에서 틀리는 것보다 서버가 주는 편이 낫다
	 */
	public record PageInfo(
			int number, int size, long totalElements, int totalPages, boolean hasNext) {
	}

	public static <T> PageResponse<T> of(List<T> content, int number, int size, long totalElements) {
		int effectiveSize = Math.min(Math.max(size, 1), MAX_SIZE);
		int totalPages = (int) Math.ceil((double) totalElements / effectiveSize);
		boolean hasNext = (long) (number + 1) * effectiveSize < totalElements;

		return new PageResponse<>(
				List.copyOf(content),
				new PageInfo(number, effectiveSize, totalElements, totalPages, hasNext));
	}
}

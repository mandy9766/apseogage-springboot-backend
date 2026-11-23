package com.ssafy.apseogage.financial.transaction.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * 적용 대상이 확인 시점과 같은지 판정하는 다이제스트 (Spec §핵심 설계 3).
 *
 * <p>{@code TX-05} 가 발급하고 {@code TX-02} 가 되돌려받아 <b>현재 대상 전체</b>와 비교한다.
 * 다르면 {@code 409 CLASSIFICATION_SCOPE_CHANGED} 이고 아무것도 바꾸지 않는다.
 *
 * <h2>왜 건수가 아니라 이것인가</h2>
 *
 * 건수는 <b>대상이 바뀐 것을 감지하지 못한다.</b> 확인 시 {@code [A, B]} 였다가 적용 시
 * {@code [A, C]} 가 되어도 둘 다 2건이고, 대상이 그대로인 채 다른 사용자가 분류만 고쳐도
 * 건수는 변하지 않는다. 사용자는 보지 못한 거래에 적용하게 된다.
 *
 * <h2>서명이 아니라 다이제스트인 이유</h2>
 *
 * <b>대상 집합을 클라이언트가 정하지 않는다</b> (§핵심 설계 1). 서버는 적용 시점에 자기
 * 질의로 대상을 다시 구해 여기서 다시 계산하고 비교할 뿐이다. 토큰을 위조하면 불일치
 * ({@code 409})가 되고, 우연히 일치하면 그것은 <b>상태가 실제로 같다는 뜻</b>이므로 적용이
 * 옳다. 토큰으로 대상을 바꿀 수는 없다. Secret 을 만들지 않는다 (CLAUDE.md §9).
 *
 * <h2>만료를 검증하지 않는다</h2>
 *
 * 발급 시각을 넣어도 <b>클라이언트가 바꿔 다시 계산할 수 있다</b> — 입력이 전부
 * {@code TX-05} 응답으로 받아 본 값이기 때문이다. 서명이 없으면 발급 시각은 주장일 뿐이다.
 * <i>"지금 상태가 확인 시점과 같은가"</i> 와 <i>"서버가 최근 발급했는가"</i> 는 별개의 검증이고
 * 이 토큰은 앞의 것만 한다.
 *
 * <p>만료가 없어도 안전하다. 오래된 토큰이라도 상태가 같으면 그 사이 아무도 바꾸지 않았다는
 * 뜻이므로 적용이 옳다. 누가 바꿨으면 {@code 409} 다.
 */
public final class ScopeToken {

	private ScopeToken() {
	}

	/**
	 * 대상 한 건의 상태.
	 *
	 * <p>{@code classificationVersion} 외에 <b>조건 관련 필드도 담는다.</b> 거래처·방향·거래일은
	 * 대상 조건이자 사용자의 판단 근거인데 원천 소유라 버전을 올리지 않는다. 다이제스트가
	 * 직접 보지 않으면 그 변경을 놓친다.
	 *
	 * @param publicId              거래 공개 식별자
	 * @param classificationVersion 사용자 결정이 실제로 달라질 때만 증가한다
	 * @param direction             방향 — 대상 조건
	 * @param counterparty          정규화된 거래처명 — 대상 조건
	 * @param occurredAt            발생 시각 — 판단 근거이자 기간 조건
	 */
	public record Member(
			String publicId,
			long classificationVersion,
			String direction,
			String counterparty,
			String occurredAt) {
	}

	/**
	 * 대상 집합의 다이제스트를 만든다.
	 *
	 * <p>입력 순서에 의존하지 않는다 — {@code publicId} 로 정렬한 뒤 계산한다. DB 가 같은
	 * 집합을 다른 순서로 돌려줘도 같은 값이 나와야 한다.
	 */
	public static String of(ApplyScope scope, long storeId, String condition, List<Member> members) {
		StringBuilder source = new StringBuilder()
				.append(scope.name()).append('')
				.append(storeId).append('')
				.append(condition == null ? "" : condition).append('');

		members.stream()
				.sorted((a, b) -> a.publicId().compareTo(b.publicId()))
				.forEach(m -> source
						.append(m.publicId()).append('')
						.append(m.classificationVersion()).append('')
						.append(m.direction()).append('')
						.append(m.counterparty() == null ? "" : m.counterparty()).append('')
						.append(m.occurredAt() == null ? "" : m.occurredAt()).append(''));

		return sha256(source.toString());
	}

	/**
	 * 두 토큰이 같은지.
	 *
	 * <p>길이가 같은 해시끼리의 비교이며 비밀이 아니므로 상수시간 비교가 필요 없다 —
	 * 토큰을 맞춰도 얻는 것이 없다(위 클래스 주석).
	 */
	public static boolean matches(String expected, String actual) {
		return expected != null && expected.equals(actual);
	}

	private static String sha256(String source) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(source.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException impossible) {
			// SHA-256 은 모든 JRE 가 제공한다 (MessageDigest 명세).
			throw new IllegalStateException("SHA-256 을 사용할 수 없습니다", impossible);
		}
	}
}

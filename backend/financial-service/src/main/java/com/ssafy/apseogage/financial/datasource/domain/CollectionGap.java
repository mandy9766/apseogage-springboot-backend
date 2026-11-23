package com.ssafy.apseogage.financial.datasource.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 최대 36개월 수집 범위 중 확보하지 못한 기간 (FR-DATA-002, {@code ds.md} DS-01).
 *
 * <p><b>임의 데이터로 채우지 않는다</b> (BR-045). 부족 기간을 0으로 만들려고 없는 구간을
 * 추정 생성하면, 화면이 "36개월 전부 확보" 로 보이고 그 위에서 만든 분석이 근거를 잃는다.
 *
 * <p>{@code from}·{@code to} 모두 <b>포함</b>이다. 하루짜리 구간이면 두 값이 같다.
 *
 * @param from 부족 기간 시작일(포함)
 * @param to 부족 기간 종료일(포함)
 * @param reason 부족 사유
 */
public record CollectionGap(LocalDate from, LocalDate to, GapReason reason) {

	public CollectionGap {
		Objects.requireNonNull(from, "from");
		Objects.requireNonNull(to, "to");
		Objects.requireNonNull(reason, "reason");
		if (to.isBefore(from)) {
			// 뒤집힌 구간은 화면에서 음수 기간으로 보이거나 조용히 무시된다.
			// 유도 로직의 버그이므로 값으로 만들 때 막는다.
			throw new IllegalArgumentException("gap 의 to 가 from 보다 앞이다: from=" + from + ", to=" + to);
		}
	}

	/**
	 * 제공자가 주지 않은 앞 구간.
	 *
	 * <p>계좌 개설일을 아는 소스에서는 {@code requestedFrom} 이 요청 하한이 아니라
	 * <b>개설일</b>이다 (BE-005 · V20). 개설 전 구간은 제공자가 주지 않은 것이 아니라
	 * 계좌가 없던 것이고, 그쪽은 {@link #beforeAccountOpened} 가 낸다.
	 *
	 * @param requestedFrom 이 사유가 시작할 수 있는 가장 이른 날. 개설일을 알면 그 날,
	 *     모르면 요청 하한(수집 기준일 − 36개월)이다
	 * @param actualFrom 실제 자료가 시작하는 날
	 * @return {@code actualFrom} 이 하한보다 늦을 때만 gap. 아니면 {@code null}
	 */
	public static CollectionGap providerLimit(LocalDate requestedFrom, LocalDate actualFrom) {
		Objects.requireNonNull(requestedFrom, "requestedFrom");
		if (actualFrom == null || !actualFrom.isAfter(requestedFrom)) {
			return null;
		}
		// to 는 실제 시작 하루 전이다. actualFrom 자체는 확보한 날이라 gap 이 아니다.
		return new CollectionGap(requestedFrom, actualFrom.minusDays(1), GapReason.PROVIDER_LIMIT);
	}

	/**
	 * 계좌가 아직 없던 앞 구간 (BE-005 · V20 · OI-029).
	 *
	 * <p>{@code openedAt} 을 모르면({@code null}) gap 을 만들지 않는다. 그 경우 그 구간은
	 * {@link #providerLimit} 가 통째로 가져가고, 그것이 V20 이전 계좌의 상태다.
	 *
	 * @param requestedFrom 우리가 요청한 하한 (수집 기준일 − 36개월)
	 * @param openedAt 계좌 개설일. 이 날은 계좌가 있던 날이라 gap 이 아니다
	 * @return {@code openedAt} 이 하한보다 늦을 때만 gap. 아니면 {@code null}
	 */
	public static CollectionGap beforeAccountOpened(LocalDate requestedFrom, LocalDate openedAt) {
		Objects.requireNonNull(requestedFrom, "requestedFrom");
		if (openedAt == null || !openedAt.isAfter(requestedFrom)) {
			return null;
		}
		return new CollectionGap(requestedFrom, openedAt.minusDays(1), GapReason.NO_SOURCE_DATA);
	}

	/** 조회가 실패한 구간. */
	public static CollectionGap connectionFailed(LocalDate from, LocalDate to) {
		return new CollectionGap(from, to, GapReason.CONNECTION_FAILED);
	}
}

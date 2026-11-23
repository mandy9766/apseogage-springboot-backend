package com.ssafy.apseogage.financial.datasource.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link CollectionGap} 유도 고정. */
class CollectionGapTest {

	/** 수집 기준일 2026-09-10 의 36개월 하한. */
	private static final LocalDate LOWER_BOUND = LocalDate.of(2023, 9, 10);

	@Test
	@DisplayName("자료가 하한보다 늦게 시작하면 그 앞이 PROVIDER_LIMIT 이다")
	void providerLimitCoversTheMissingHead() {
		CollectionGap gap = CollectionGap.providerLimit(LOWER_BOUND, LocalDate.of(2025, 9, 1));

		assertThat(gap).isNotNull();
		assertThat(gap.from()).isEqualTo(LOWER_BOUND);
		// 실제 시작일 자체는 확보한 날이므로 gap 에 포함하지 않는다.
		assertThat(gap.to()).isEqualTo(LocalDate.of(2025, 8, 31));
		assertThat(gap.reason()).isEqualTo(GapReason.PROVIDER_LIMIT);
	}

	@Test
	@DisplayName("하한부터 자료가 있으면 gap 이 없다")
	void noGapWhenCoverageStartsAtLowerBound() {
		assertThat(CollectionGap.providerLimit(LOWER_BOUND, LOWER_BOUND)).isNull();
	}

	@Test
	@DisplayName("자료가 하한보다 이르면 gap 이 없다")
	void noGapWhenCoverageStartsEarlier() {
		assertThat(CollectionGap.providerLimit(LOWER_BOUND, LocalDate.of(2022, 1, 1))).isNull();
	}

	@Test
	@DisplayName("자료가 0건이면 PROVIDER_LIMIT 을 만들지 않는다 — 실패인지 무거래인지 모른다")
	void noProviderLimitWhenCoverageUnknown() {
		assertThat(CollectionGap.providerLimit(LOWER_BOUND, null)).isNull();
	}

	@Test
	@DisplayName("실패 구간은 CONNECTION_FAILED 다")
	void connectionFailedGap() {
		CollectionGap gap = CollectionGap.connectionFailed(
				LocalDate.of(2025, 9, 1), LocalDate.of(2026, 9, 4));

		assertThat(gap.reason()).isEqualTo(GapReason.CONNECTION_FAILED);
	}

	@Test
	@DisplayName("하루짜리 구간은 from 과 to 가 같다 — 양끝 포함이다")
	void singleDayGap() {
		LocalDate day = LocalDate.of(2026, 3, 2);

		assertThat(CollectionGap.connectionFailed(day, day).to()).isEqualTo(day);
	}

	@Test
	@DisplayName("뒤집힌 구간은 만들 수 없다 — 유도 버그를 값 생성 시점에 잡는다")
	void invertedRangeIsRejected() {
		assertThatThrownBy(() -> CollectionGap.connectionFailed(
				LocalDate.of(2026, 3, 2), LocalDate.of(2026, 3, 1)))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("계약이 정의한 세 사유를 전부 낸다 (BE-005 · V20 · OI-029 종결)")
	void allThreeContractReasonsExist() {
		// BE-003 은 opened_at 이 없어 둘만 냈다. V20 이 그 근거를 만들었다.
		assertThat(GapReason.values()).containsExactlyInAnyOrder(
				GapReason.PROVIDER_LIMIT, GapReason.CONNECTION_FAILED, GapReason.NO_SOURCE_DATA);
	}

	@Test
	@DisplayName("개설일 앞 구간이 NO_SOURCE_DATA 다 — 제공자 미제공이 아니다 (BE-005)")
	void beforeAccountOpenedCoversThePreOpeningHead() {
		CollectionGap gap = CollectionGap.beforeAccountOpened(LOWER_BOUND, LocalDate.of(2024, 3, 15));

		assertThat(gap.reason()).isEqualTo(GapReason.NO_SOURCE_DATA);
		assertThat(gap.from()).isEqualTo(LOWER_BOUND);
		// 개설일 자체는 계좌가 있던 날이라 gap 이 아니다.
		assertThat(gap.to()).isEqualTo(LocalDate.of(2024, 3, 14));
	}

	@Test
	@DisplayName("개설일을 모르면 NO_SOURCE_DATA 를 만들지 않는다 — 없는 근거로 사유를 붙이지 않는다")
	void unknownOpeningDateProducesNoGap() {
		// V20 이전에 만들어진 계좌 행이 이 상태다. backfill 하지 않으므로 실제로 존재한다.
		assertThat(CollectionGap.beforeAccountOpened(LOWER_BOUND, null)).isNull();
	}

	@Test
	@DisplayName("하한보다 먼저 열린 계좌는 NO_SOURCE_DATA 가 없다")
	void accountOlderThanTheWindowHasNoGap() {
		assertThat(CollectionGap.beforeAccountOpened(LOWER_BOUND, LocalDate.of(2020, 1, 1))).isNull();
		assertThat(CollectionGap.beforeAccountOpened(LOWER_BOUND, LOWER_BOUND)).isNull();
	}
}

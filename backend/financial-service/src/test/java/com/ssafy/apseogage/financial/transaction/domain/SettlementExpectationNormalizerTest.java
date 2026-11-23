package com.ssafy.apseogage.financial.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.integration.domain.Direction;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 정산 예정 변환 규칙 (BE-015 · FR-REC-001·002).
 *
 * <p>컨테이너를 띄우지 않는다. 변환기가 시계·DB·Spring 을 모르게 만든 이유가 이것이다 —
 * 매핑 규칙이 바뀌면 여기가 먼저 말한다.
 */
class SettlementExpectationNormalizerTest {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private final SettlementExpectationNormalizer normalizer = new SettlementExpectationNormalizer();

	private static SourceRecordRef ref() {
		return new SourceRecordRef(7L, 3L, 41L, SourceRecordType.POS_SALE);
	}

	private static SettlementProjection projection() {
		// 매출 100,000 · 공제율 2.5% → 공제 2,500 · 실입금 97,500. 지연 2일.
		return new SettlementProjection(LocalDate.of(2026, 9, 20), "CARD",
				100_000L, 2_500L, 97_500L, LocalDate.of(2026, 9, 22), 3L);
	}

	@Test
	@DisplayName("공제 후 실입금액이 예정 이벤트의 금액이다 (FR-REC-002)")
	void amountIsNetOfDeduction() {
		NormalizedCashFlow event = normalizer.normalize(ref(), projection());

		assertThat(event.amount()).isEqualTo(97_500L);
		assertThat(event.eventType()).isEqualTo(CashFlowEventType.SETTLEMENT);
		assertThat(event.direction()).isEqualTo(Direction.IN);
	}

	@Test
	@DisplayName("예정이라 EXPECTED 이고 발생 시각이 없다 — 예정일만 갖는다")
	void expectedHasNoOccurredAt() {
		NormalizedCashFlow event = normalizer.normalize(ref(), projection());

		assertThat(event.flowStatus()).isEqualTo(FlowStatus.EXPECTED);
		assertThat(event.occurredAt()).as("아직 일어나지 않았다").isNull();
		assertThat(event.expectedAt())
				.isEqualTo(LocalDate.of(2026, 9, 22).atStartOfDay(KST).toInstant());
	}

	@Test
	@DisplayName("이것은 현금이다 — POS 매출과 반대다 (BR-001·BR-002)")
	void settlementAffectsCashBalanceUnlikePosSale() {
		NormalizedCashFlow settlement = normalizer.normalize(ref(), projection());
		NormalizedCashFlow sale = new PosSaleNormalizer().normalize(ref(),
				new PosDailySales(LocalDate.of(2026, 9, 20), "CARD", 100_000L, 0L, 0L, 100_000L, 12, true));

		assertThat(settlement.affectsCashBalance())
				.as("실제로 계좌에 들어올 돈이다").isTrue();
		assertThat(sale.affectsCashBalance())
				.as("매출 발생 정보일 뿐이다 — 둘이 같으면 같은 돈을 두 번 센다").isFalse();
		assertThat(settlement.eventType()).isNotEqualTo(sale.eventType());
	}

	@Test
	@DisplayName("파일에서 온 것이 아니므로 source_type 은 POS 다")
	void sourceTypeIsPosNotSettlementFile() {
		NormalizedCashFlow event = normalizer.normalize(ref(), projection());

		assertThat(event.sourceType())
				.as("이 경로에는 정산 파일이 없다. 없는 파일을 있다고 적지 않는다")
				.isEqualTo(CashFlowSourceType.POS);
	}

	@Test
	@DisplayName("공제 전후와 가정 버전을 metadata 에 남긴다 (FR-REC-004 근거)")
	void metadataKeepsGrossAndAssumptionVersion() {
		NormalizedCashFlow event = normalizer.normalize(ref(), projection());

		assertThat(event.eventMetadata())
				.containsEntry("grossAmount", 100_000L)
				.containsEntry("deductionAmount", 2_500L)
				.containsEntry("assumptionVersion", 3L)
				.containsEntry("derivedFromAssumption", true)
				.containsEntry("dayBasis", "CALENDAR_DAYS");
	}

	@Test
	@DisplayName("분류하지 않는다 — 사용자 확정 우선의 경계를 변환이 넘지 않는다 (BR-004)")
	void doesNotClassify() {
		NormalizedCashFlow event = normalizer.normalize(ref(), projection());

		assertThat(event.category()).isEqualTo(TransactionCategory.UNKNOWN);
		assertThat(event.classificationSource()).isEqualTo(ClassificationSource.UNCLASSIFIED);
		assertThat(event.reviewStatus()).isEqualTo(ReviewStatus.NEEDS_REVIEW);
		assertThat(event.userConfirmed()).isFalse();
	}

	@Test
	@DisplayName("입금처를 지어내지 않는다 — 그것을 찾는 것이 BE-016 의 매칭이다")
	void doesNotInventCounterparty() {
		NormalizedCashFlow event = normalizer.normalize(ref(), projection());

		assertThat(event.counterpartyName()).isNull();
		assertThat(event.counterpartyNameNormalized()).isNull();
	}

	@Test
	@DisplayName("원본을 되짚을 수 있다 — POS 매출과 같은 원본이다")
	void keepsSourceRecord() {
		NormalizedCashFlow event = normalizer.normalize(ref(), projection());

		assertThat(event.sourceRecordId()).isEqualTo(41L);
		assertThat(event.businessId()).isEqualTo(7L);
		assertThat(event.storeId()).isEqualTo(3L);
	}

	@Test
	@DisplayName("다른 종류의 원본은 거부한다")
	void rejectsOtherSourceTypes() {
		SourceRecordRef bank = new SourceRecordRef(7L, 3L, 41L, SourceRecordType.BANK_TRANSACTION);

		assertThatThrownBy(() -> normalizer.normalize(bank, projection()))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("BANK_TRANSACTION");
	}

	@Test
	@DisplayName("금액이 맞지 않는 값은 만들어지지 않는다 — 두 값으로 나머지를 채우지 않는다")
	void rejectsInconsistentAmounts() {
		assertThatThrownBy(() -> new SettlementProjection(LocalDate.of(2026, 9, 20), "CARD",
				100_000L, 2_500L, 90_000L, LocalDate.of(2026, 9, 22), 3L))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("정산 금액이 맞지 않는다");
	}

	@Test
	@DisplayName("입금 예정일이 매출일보다 앞설 수 없다")
	void rejectsExpectedBeforeSales() {
		assertThatThrownBy(() -> new SettlementProjection(LocalDate.of(2026, 9, 20), "CARD",
				100_000L, 2_500L, 97_500L, LocalDate.of(2026, 9, 19), 3L))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("입금 예정일");
	}
}

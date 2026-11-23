package com.ssafy.apseogage.financial.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.integration.domain.Direction;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * POS 집계 매핑. 컨테이너를 띄우지 않는다.
 *
 * <p>계좌와 가장 크게 다른 두 가지를 본다 — 현금이 아니라는 표시와, 발생 시각이
 * 파생값이라는 표시다. 둘 다 빠지면 나중에 같은 돈을 두 번 세거나 파생값을 실측으로 읽는다.
 */
class PosSaleNormalizerTest {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final long BUSINESS = 8100L;
	private static final long STORE = 8101L;
	private static final long SOURCE_RECORD = 77L;

	private final PosSaleNormalizer normalizer = new PosSaleNormalizer();

	@Test
	@DisplayName("POS 매출은 현금 유입이 아니다 (BR-001)")
	void posSalesDoNotAffectCashBalance() {
		NormalizedCashFlow event = normalizer.normalize(ref(), sales(1_200_000L, 0L, 0L, 1_200_000L));

		assertThat(event.affectsCashBalance())
				.as("현금이 되는 것은 정산 입금이다. 여기서 세면 같은 돈을 두 번 센다")
				.isFalse();
		assertThat(event.flowStatus())
				.as("현금이 아닌 것과 아직 일어나지 않은 것은 다르다 — 매출은 실제로 일어났다")
				.isEqualTo(FlowStatus.OBSERVED);
		assertThat(event.eventType()).isEqualTo(CashFlowEventType.POS_SALE);
		assertThat(event.sourceType()).isEqualTo(CashFlowSourceType.POS);
		assertThat(event.direction()).isEqualTo(Direction.IN);
	}

	@Test
	@DisplayName("금액은 순매출 하나다 — 총매출·취소·환불을 각각 이벤트로 만들지 않는다")
	void amountIsNetOnly() {
		NormalizedCashFlow event = normalizer.normalize(ref(), sales(1_000_000L, 70_000L, 30_000L, 900_000L));

		assertThat(event.amount()).isEqualTo(900_000L);
		// 쪼개면 원본 1건이 이벤트 3건이 되어 재처리 멱등 유니크와 부딪힌다 (OI-054).
		assertThat(event.eventMetadata())
				.containsEntry("grossSalesAmount", 1_000_000L)
				.containsEntry("cancelAmount", 70_000L)
				.containsEntry("refundAmount", 30_000L)
				.containsEntry("orderCount", 42);
	}

	@Test
	@DisplayName("발생 시각은 영업일 KST 자정이고 파생값이라고 표시한다")
	void occurredAtIsDerivedFromSalesDate() {
		LocalDate day = LocalDate.of(2026, 9, 5);

		NormalizedCashFlow event = normalizer.normalize(ref(), sales(day, 500_000L));

		assertThat(event.occurredAt()).isEqualTo(day.atStartOfDay(KST).toInstant());
		// 표시가 없으면 실제 발생 시각과 구분할 수 없다. 집계 행은 시각을 주지 않는다.
		assertThat(event.eventMetadata())
				.containsEntry("derivedOccurredAt", true)
				.containsEntry("salesDate", "2026-09-05");
		assertThat(event.expectedAt()).as("예정이 아니다").isNull();
	}

	@Test
	@DisplayName("POS 출처로 매출 분류하되 사용자 확인과 현금 여부는 별개다")
	void classifiesKnownPosSource() {
		NormalizedCashFlow event = normalizer.normalize(ref(), sales(100L, 0L, 0L, 100L));

		// 신규 삽입만 분류하며 기존 거래를 덮어쓰지 않는다.
		assertThat(event.category()).isEqualTo(TransactionCategory.SALES);
		assertThat(event.classificationSource()).isEqualTo(ClassificationSource.RULE);
		assertThat(event.reviewStatus()).isEqualTo(ReviewStatus.NEEDS_REVIEW);
		assertThat(event.counterpartyNameNormalized()).as("집계에 상대방 개념이 없다 (OI-053)").isNull();
		assertThat(event.counterpartyName()).isNull();
	}

	@Test
	@DisplayName("원본으로 되짚어갈 수 있다 (FR-NORM-001 완료 기준)")
	void keepsTheOrigin() {
		NormalizedCashFlow event = normalizer.normalize(ref(), sales(100L, 0L, 0L, 100L));

		assertThat(event.sourceRecordId()).isEqualTo(SOURCE_RECORD);
		assertThat(event.businessId()).isEqualTo(BUSINESS);
		assertThat(event.storeId()).as("POS 원본은 매장이 확정돼 있다").isEqualTo(STORE);
	}

	@Test
	@DisplayName("순매출이 음수면 변환하지 않는다 — 방향이 다른 사건이라 표현할 수 없다")
	void rejectsNegativeNet() {
		assertThatThrownBy(() -> normalizer.normalize(ref(), sales(100_000L, 90_000L, 30_000L, -20_000L)))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("순매출이 음수다");
	}

	@Test
	@DisplayName("다른 종류의 원본이 들어오면 거부한다")
	void rejectsForeignRecordType() {
		SourceRecordRef bank = new SourceRecordRef(BUSINESS, STORE, SOURCE_RECORD,
				SourceRecordType.BANK_TRANSACTION);

		assertThatThrownBy(() -> normalizer.normalize(bank, sales(100L, 0L, 0L, 100L)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(normalizer.supports()).isEqualTo(SourceRecordType.POS_SALE);
	}

	// ── 보조 ────────────────────────────────────────────────────

	private SourceRecordRef ref() {
		return new SourceRecordRef(BUSINESS, STORE, SOURCE_RECORD, SourceRecordType.POS_SALE);
	}

	private PosDailySales sales(long gross, long cancel, long refund, long net) {
		return new PosDailySales(LocalDate.of(2026, 9, 5), "CARD", gross, cancel, refund, net, 42, true);
	}

	private PosDailySales sales(LocalDate day, long net) {
		return new PosDailySales(day, "CASH", net, 0L, 0L, net, 7, true);
	}
}

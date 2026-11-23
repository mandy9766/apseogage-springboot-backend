package com.ssafy.apseogage.financial.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.integration.domain.Direction;
import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 계좌 거래 매핑이 field-mapping §3.2 를 지키는가.
 *
 * <p>컨테이너를 띄우지 않는다 — 변환기가 시계·DB·Spring 을 모르게 만든 이유가 이것이다.
 * 매핑 규칙이 바뀌면 여기가 먼저 말한다.
 */
class BankTransactionNormalizerTest {

	private static final long BUSINESS = 7001L;
	private static final long STORE = 31L;
	private static final long SOURCE_RECORD = 55L;

	private final BankTransactionNormalizer normalizer = new BankTransactionNormalizer();

	@Test
	@DisplayName("계좌 거래가 OBSERVED · BANK · BANK_TRANSACTION 으로 간다")
	void mapsTheFixedColumns() {
		NormalizedCashFlow event = normalizer.normalize(ref(), transaction(Direction.OUT, 2_500_000L));

		assertThat(event.eventType()).isEqualTo(CashFlowEventType.BANK_TRANSACTION);
		assertThat(event.sourceType()).isEqualTo(CashFlowSourceType.BANK);
		assertThat(event.flowStatus()).as("이미 발생한 거래다").isEqualTo(FlowStatus.OBSERVED);
		assertThat(event.expectedAt()).as("예정이 아니다").isNull();
		assertThat(event.affectsCashBalance()).as("계좌 실입출금이다 (BR-003)").isTrue();
		assertThat(event.excluded()).isFalse();
		assertThat(event.oneTime()).isFalse();
		assertThat(event.userConfirmed()).isFalse();
	}

	@Test
	@DisplayName("변환은 분류하지 않는다 — 미분류로 보존한다 (FR-NORM-009)")
	void leavesClassificationAlone() {
		NormalizedCashFlow event = normalizer.normalize(ref(), transaction(Direction.OUT, 1L));

		assertThat(event.classificationSource()).isEqualTo(ClassificationSource.UNCLASSIFIED);
		assertThat(event.category()).isEqualTo(TransactionCategory.UNKNOWN);
		assertThat(event.classificationConfidence())
				.as("분류하지 않았으므로 신뢰도도 없다 — 0.0 을 넣지 않는다")
				.isNull();
		assertThat(event.reviewStatus())
				.as("미분류를 확인 화면이 우선 노출해야 한다 (FR-NORM-013)")
				.isEqualTo(ReviewStatus.NEEDS_REVIEW);
	}

	@Test
	@DisplayName("금액은 절댓값이고 부호는 direction 이 가진다 (FR-NORM-003)")
	void amountStaysUnsigned() {
		NormalizedCashFlow out = normalizer.normalize(ref(), transaction(Direction.OUT, 2_500_000L));
		NormalizedCashFlow in = normalizer.normalize(ref(), transaction(Direction.IN, 2_500_000L));

		assertThat(out.amount()).isEqualTo(2_500_000L);
		assertThat(in.amount()).isEqualTo(2_500_000L);
		assertThat(out.direction()).isEqualTo(Direction.OUT);
		assertThat(in.direction()).isEqualTo(Direction.IN);
	}

	@Test
	@DisplayName("원본으로 되짚어갈 수 있다 (FR-NORM-001 완료 기준)")
	void keepsTheOrigin() {
		NormalizedCashFlow event = normalizer.normalize(ref(), transaction(Direction.IN, 10L));

		assertThat(event.sourceRecordId()).isEqualTo(SOURCE_RECORD);
		assertThat(event.businessId()).isEqualTo(BUSINESS);
		assertThat(event.storeId()).isEqualTo(STORE);
	}

	@Test
	@DisplayName("적요는 255자로 자른다 — 컬럼 길이가 계약이다")
	void truncatesLongText() {
		String long300 = "가".repeat(300);
		NormalizedTransaction tx = new NormalizedTransaction(BUSINESS, ProviderCode.SSAFY_FINANCE,
				"acct-token", "rec-1", OffsetDateTime.now(ZoneOffset.UTC), Direction.OUT, 100L,
				null, long300, long300, Map.of());

		NormalizedCashFlow event = normalizer.normalize(ref(), tx);

		assertThat(event.description()).hasSize(NormalizedCashFlow.TEXT_LIMIT);
		assertThat(event.counterpartyName()).hasSize(NormalizedCashFlow.TEXT_LIMIT);
	}

	@Test
	@DisplayName("상대방명 없는 거래는 정규화 이름도 비워 둔다 (OI-053)")
	void doesNotInferMissingCounterparty() {
		NormalizedCashFlow event = normalizer.normalize(ref(), transaction(Direction.OUT, 100L));

		// 적요에서 이름을 추측하지 않는다.
		assertThat(event.counterpartyNameNormalized()).isNull();
	}

	@Test
	@DisplayName("부가 정보는 원본에 있는 키만 담는다")
	void carriesProviderMetadata() {
		Map<String, Object> given = new LinkedHashMap<>();
		given.put("balanceAfter", 15_549_700L);
		given.put("counterpartyAccountMasked", "9990*****3445");
		NormalizedTransaction tx = new NormalizedTransaction(BUSINESS, ProviderCode.SSAFY_FINANCE,
				"acct-token", "rec-1", OffsetDateTime.now(ZoneOffset.UTC), Direction.IN, 100L,
				15_549_700L, "이체", null, given);

		NormalizedCashFlow event = normalizer.normalize(ref(), tx);

		assertThat(event.eventMetadata())
				.containsEntry("balanceAfter", 15_549_700L)
				.containsEntry("counterpartyAccountMasked", "9990*****3445")
				.doesNotContainKey("memo");
	}

	@Test
	@DisplayName("거래 후 잔액이 지도에 빠져 있으면 채워 넣는다 — 대사가 근거를 잃지 않게")
	void mergesBalanceAfterWhenMissing() {
		NormalizedTransaction tx = new NormalizedTransaction(BUSINESS, ProviderCode.SSAFY_FINANCE,
				"acct-token", "rec-1", OffsetDateTime.now(ZoneOffset.UTC), Direction.IN, 100L,
				2_458_200L, "입금", null, Map.of());

		NormalizedCashFlow event = normalizer.normalize(ref(), tx);

		assertThat(event.eventMetadata()).containsEntry("balanceAfter", 2_458_200L);
	}

	@Test
	@DisplayName("발생 시각 없는 거래는 변환하지 않는다 (FR-NORM-001 — 날짜가 존재해야 한다)")
	void rejectsUndatedObservedTransaction() {
		NormalizedTransaction tx = new NormalizedTransaction(BUSINESS, ProviderCode.SSAFY_FINANCE,
				"acct-token", "rec-1", null, Direction.OUT, 100L, null, "이체", null, Map.of());

		// 날짜 없이 저장하면 어느 달에 속하는지 말할 수 없고 반복 탐지도 잔액 대사도 못 한다.
		assertThatThrownBy(() -> normalizer.normalize(ref(), tx))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("발생 시각");
	}

	@Test
	@DisplayName("다른 종류의 원본이 들어오면 거부한다")
	void rejectsForeignRecordType() {
		SourceRecordRef pos = new SourceRecordRef(BUSINESS, STORE, SOURCE_RECORD, SourceRecordType.POS_SALE);

		assertThatThrownBy(() -> normalizer.normalize(pos, transaction(Direction.IN, 1L)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(normalizer.supports()).isEqualTo(SourceRecordType.BANK_TRANSACTION);
	}

	// ── 보조 ────────────────────────────────────────────────────

	private SourceRecordRef ref() {
		return new SourceRecordRef(BUSINESS, STORE, SOURCE_RECORD, SourceRecordType.BANK_TRANSACTION);
	}

	private NormalizedTransaction transaction(Direction direction, long amount) {
		return new NormalizedTransaction(BUSINESS, ProviderCode.SSAFY_FINANCE, "acct-token",
				"rec-1", OffsetDateTime.now(ZoneOffset.UTC), direction, amount, null, "이체", null,
				Map.of());
	}
}

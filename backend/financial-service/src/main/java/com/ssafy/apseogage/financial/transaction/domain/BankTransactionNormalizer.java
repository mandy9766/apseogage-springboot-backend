package com.ssafy.apseogage.financial.transaction.domain;

import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.common.text.MerchantNameNormalizer;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 계좌 거래 원본 → {@code cash_flow_event} (field-mapping §3.2).
 *
 * <p>매핑은 전부 그 표에서 왔다. 표에 없는 컬럼의 값은 클래스 아래 "계약에 없어 정한 것" 에
 * 모아 뒀다.
 *
 * <h2>분류하지 않는다</h2>
 * 이 단계는 <b>변환만</b> 한다. 분류는 {@code pattern/} 의 규칙과 BE-012 의 사용자 확정이
 * 맡는다. 그래서 {@code classification_source} 는 {@link ClassificationSource#UNCLASSIFIED},
 * {@code category} 는 {@link TransactionCategory#UNKNOWN}, 신뢰도는 {@code null} 이다.
 * 여기서 규칙을 흉내내면 사용자 확정 우선(BR-004)이 깨진다 — 나중에 들어온 규칙이
 * 이미 찍혀 있는 값을 덮을지 말지를 판단할 근거가 사라지기 때문이다.
 *
 * <h2>계약에 없어 정한 것</h2>
 * <table>
 *   <caption>임의 기본값</caption>
 *   <tr><th>컬럼</th><th>값</th><th>이유</th></tr>
 *   <tr><td>{@code category}</td><td>{@code UNKNOWN}</td>
 *       <td>NULL 과 {@code UNKNOWN} 이 섞이면 미분류 표현이 둘이 된다. TX-01 의
 *           {@code category} 는 필수 필드다</td></tr>
 *   <tr><td>{@code review_status}</td><td>{@code NEEDS_REVIEW}</td>
 *       <td>미분류 거래를 우선 노출하라는 FR-NORM-013 과 맞다. {@code NONE} 이면
 *           확인 화면에 뜨지 않는다</td></tr>
 *   <tr><td>{@code is_one_time}</td><td>{@code false}</td>
 *       <td>FR-NORM-012 는 사용자가 확정하는 개념이다. 확정 전 기본값</td></tr>
 * </table>
 *
 * <h2>거래처 정규화 (OI-053 v1)</h2>
 * NFKC·공백 정리를 분류 규칙·탐지와 공유한다. 원본 이름이 없으면 추측하지 않는다.
 * 기존 저장 행은 소급 갱신하지 않는다.
 *
 * <p>SSAFY 금융망 어댑터는 {@code counterparty_name} 자체도 {@code null} 로 준다 —
 * 적요 문자열에서 상대방을 추측하지 않는다는 결정이다 (FR-DATA-006).
 */
public final class BankTransactionNormalizer implements CashFlowNormalizer<NormalizedTransaction> {

	/** 거래 후 잔액. 정규 컬럼이 없어 부가 정보로 간다 (field-mapping §3.2). */
	private static final String BALANCE_AFTER = "balanceAfter";

	@Override
	public SourceRecordType supports() {
		return SourceRecordType.BANK_TRANSACTION;
	}

	/** 매핑 정본은 field-mapping §3.2 다 (field-mapping §0.2). */
	@Override
	public NormalizationRule rule() {
		return NormalizationRule.BANK_TRANSACTION;
	}

	@Override
	public NormalizedCashFlow normalize(SourceRecordRef ref, NormalizedTransaction tx) {
		if (ref.recordType() != SourceRecordType.BANK_TRANSACTION) {
			throw new IllegalArgumentException(
					"계좌 거래 변환기에 다른 원본이 들어왔다: " + ref.recordType());
		}
		if (tx.direction() == null) {
			// 어댑터가 transactionType 코드로 이미 판정한다. 여기 null 이 오면 계약 위반이다.
			throw new IllegalArgumentException(
					"거래 방향이 없다 — sourceRecordId=" + ref.sourceRecordId());
		}
		return new NormalizedCashFlow(
				ref.businessId(),
				ref.storeId(),
				ref.sourceRecordId(),
				CashFlowEventType.BANK_TRANSACTION,
				tx.direction(),
				tx.amount(),
				// 이미 발생한 거래다. 계좌 수집은 예정을 만들지 않는다.
				FlowStatus.OBSERVED,
				tx.occurredAt() == null ? null : tx.occurredAt().toInstant(),
				null,
				TransactionCategory.UNKNOWN,
				NormalizedCashFlow.truncate(tx.description()),
				CashFlowSourceType.BANK,
				// 계좌 실입출금이다. POS 매출과 달리 잔액에 바로 반영된다 (BR-001, BR-003).
				true,
				// 사용자가 지정하기 전까지 제외하지 않는다 (FR-DATA-013).
				false,
				false,
				NormalizedCashFlow.truncate(tx.counterpartyName()),
				MerchantNameNormalizer.normalize(tx.counterpartyName()),
				ClassificationSource.UNCLASSIFIED,
				null,
				metadata(tx),
				false,
				ReviewStatus.NEEDS_REVIEW);
	}

	/**
	 * 어댑터가 준 부가 정보를 그대로 쓰되, 거래 후 잔액이 빠져 있으면 채워 넣는다.
	 *
	 * <p>SSAFY 어댑터는 {@code balanceAfter} 를 지도와 전용 필드 양쪽에 넣지만, 다른 어댑터가
	 * 전용 필드만 채울 수 있다. 잔액 대사(PoC 5번)가 이 값을 쓰므로 한쪽만 보면 잃는다.
	 */
	private static Map<String, Object> metadata(NormalizedTransaction tx) {
		Map<String, Object> source = tx.metadata();
		boolean hasBalance = source != null && source.containsKey(BALANCE_AFTER);
		if (tx.balanceAfter() == null || hasBalance) {
			return source == null ? Map.of() : source;
		}
		Map<String, Object> merged = new LinkedHashMap<>();
		if (source != null) {
			merged.putAll(source);
		}
		merged.put(BALANCE_AFTER, tx.balanceAfter());
		return merged;
	}
}

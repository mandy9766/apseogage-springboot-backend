package com.ssafy.apseogage.financial.transaction.domain;

/**
 * 어느 변환기가 어느 판으로 만들었는가 (BE-014 · FR-NORM-001).
 *
 * <p>정본은 {@code docs/integration/field-mapping.md} §0.2 다. 이 enum 의 값과 그 표가
 * 같아야 하고 {@code NormalizationRuleTest} 가 둘을 함께 고정한다.
 *
 * <h2>왜 필요한가</h2>
 * 티켓의 상세 동작이 "원본 소스·행·거래, 사용자 확인 여부, 추정 신뢰도와 <b>변환 버전</b>을
 * 역추적할 수 있게 한다" 다. 나머지 넷은 컬럼이 이미 있는데 변환 버전만 어디에도 없었다.
 *
 * <p>변환기 식별자만으로는 부족하다. {@code field-mapping} §3.2 의 매핑 규칙이 바뀌어도
 * 옛 행과 새 행이 같아 보이기 때문이다. 판을 함께 남겨야 "이 값은 옛 규칙으로 나왔다" 를
 * 말할 수 있다.
 *
 * <h2>{@code event_metadata} JSONB 에 넣는다 — 정규 컬럼이 아니다</h2>
 * 지금 이 값을 조건으로 걸어 행을 찾는 요구가 없다. 같은 자리에 §7.1 의
 * {@code derivedOccurredAt} 과 §8.1 의 {@code assumptionVersion} 이 이미 변환 과정의 사실을
 * 남기고 있다.
 *
 * <p>"판 1 로 만든 행을 다시 변환한다" 는 요구가 실제로 생기면 정규 컬럼으로 옮긴다.
 * 옮길 때 기존 행은 이 JSONB 에서 읽어 채울 수 있으므로 지금 고르는 쪽이 되돌릴 수 없는
 * 선택이 아니다.
 *
 * <p>대가가 있다 — JSONB 키는 오타를 DB 가 막지 않는다. 그래서 키 이름을 문자열 상수로
 * 두고 {@link CashFlowNormalizer} 구현이 스스로 써넣지 못하게 했다. 써넣는 것은
 * {@code CashFlowEventWriter} 한 곳뿐이다.
 *
 * <h2>판을 올리는 조건</h2>
 * 같은 원본에서 다른 이벤트 값이 나오게 되는 변경이면 올린다 — 금액·방향·상태·시각·분류의
 * 산출 규칙이 그것이다. 설명 문구를 다듬거나 주석을 고치는 것은 올리지 않는다.
 *
 * <p>올릴 때 <b>기존 행을 backfill 하지 않는다.</b> 그 행들은 실제로 옛 판으로 만들어졌고,
 * 그것을 구분할 수 있게 하는 것이 이 값의 목적이다.
 */
public enum NormalizationRule {

	/** 계좌 거래 → {@code BANK_TRANSACTION} 이벤트. */
	BANK_TRANSACTION(2, "field-mapping §3.2"),

	/** POS 일별 매출 → {@code POS_SALE} 이벤트. */
	POS_SALE(2, "field-mapping §7.1"),

	/** POS 매출 + 승인 가정 → {@code SETTLEMENT} 예정 이벤트. */
	SETTLEMENT_EXPECTATION(1, "field-mapping §8.1"),

	/** Verified synthetic provider statement, with no user approval. */
	SOURCE_SETTLEMENT(1, "field-mapping §8.2");

	/** {@code event_metadata} 의 변환기 식별자 키. field-mapping §0.2 가 정본이다. */
	public static final String METADATA_NORMALIZER_ID = "normalizerId";

	/** {@code event_metadata} 의 매핑 판 키. field-mapping §0.2 가 정본이다. */
	public static final String METADATA_MAPPING_VERSION = "mappingVersion";

	private final int mappingVersion;
	private final String mappingReference;

	NormalizationRule(int mappingVersion, String mappingReference) {
		this.mappingVersion = mappingVersion;
		this.mappingReference = mappingReference;
	}

	/**
	 * 이 변환기가 따르는 매핑의 판.
	 *
	 * <p>1 부터 시작한다. 0 을 쓰지 않는 이유는 {@code event_metadata} 에 키가 없는 것과
	 * 구분하기 위해서다 — 없는 것은 BE-014 이전에 만들어진 행이라는 뜻이고, 그것은 "판 0"
	 * 이 아니라 "판을 모른다" 다.
	 */
	public int mappingVersion() {
		return mappingVersion;
	}

	/**
	 * 매핑 정본이 적힌 자리.
	 *
	 * <p>응답으로 내보내지 않는다. 사람이 코드를 읽을 때 어느 절을 펴야 하는지 알려주는
	 * 값이고, 문서 절 번호는 문서가 바뀌면 흔들린다. 계약이 내는 것은
	 * {@code normalizerId} 와 {@code mappingVersion} 둘뿐이다.
	 */
	public String mappingReference() {
		return mappingReference;
	}
}

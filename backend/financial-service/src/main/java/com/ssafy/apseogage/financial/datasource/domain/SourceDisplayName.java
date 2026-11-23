package com.ssafy.apseogage.financial.datasource.domain;

import java.util.Objects;

/**
 * {@code ds.md} 의 {@code displayName} — 화면 표시명.
 *
 * <h2>저장할 컬럼이 없다</h2>
 * {@code data_source} 에 {@code display_name} 이 없는데 계약은 이 필드를 <b>필수(O)</b> 로
 * 요구한다. 마이그레이션을 만들지 않기로 했으므로({@code D-1}) 조회 시점에 유도한다.
 *
 * <h2>유도 규칙</h2>
 * <table>
 *   <tr><th>유형</th><th>1순위</th><th>2순위</th><th>fallback</th></tr>
 *   <tr><td>BANK_ACCOUNT</td><td>{@code account_alias}</td><td>{@code bank_name} + " 사업용 계좌"</td><td>"사업용 계좌"</td></tr>
 *   <tr><td>LOAN</td><td>{@code product_name}</td><td>—</td><td>"대출"</td></tr>
 *   <tr><td>POS</td><td>{@code external_merchant_name}</td><td>—</td><td>"POS"</td></tr>
 *   <tr><td>CARD_SETTLEMENT</td><td>{@code external_merchant_name}</td><td>—</td><td>"카드 정산"</td></tr>
 *   <tr><td>DELIVERY_SETTLEMENT</td><td>{@code external_merchant_name}</td><td>—</td><td>"배달 정산"</td></tr>
 * </table>
 *
 * <p><b>fallback 은 절대 비지 않는다.</b> 계약이 필수라고 한 필드를 빈 문자열로 채우면
 * 화면에 이름 없는 줄이 생기고, 사용자는 그것이 오류인지 아직 안 불러온 것인지 알 수 없다.
 *
 * <p>fallback 에 provider 코드({@code SSAFY_FINANCE})나 {@code source_type} 원문을 쓰지
 * 않는다 — {@code ds.md} "구현 시 지킬 것" 이 내부 용어 노출을 금지한다.
 * {@link SourceKind#label()} 이 그 자리를 맡는다.
 */
public record SourceDisplayName(String value) {

	public SourceDisplayName {
		Objects.requireNonNull(value, "value");
		if (value.isBlank()) {
			throw new IllegalArgumentException("displayName 은 비어 있을 수 없다 — fallback 이 동작하지 않았다");
		}
	}

	/**
	 * 유형별 규칙으로 표시명을 만든다.
	 *
	 * @param kind 소스 유형. {@code null} 이 아니어야 한다
	 * @param naming 유도 원본. 전부 비어 있어도 된다
	 */
	public static SourceDisplayName of(SourceKind kind, SourceNaming naming) {
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(naming, "naming");

		return new SourceDisplayName(switch (kind) {
			case BANK_ACCOUNT -> bankAccountName(naming, kind);
			case LOAN -> firstNonBlank(naming.loanProductName(), kind.label());
			case POS, CARD_SETTLEMENT, DELIVERY_SETTLEMENT, HELD_CARD ->
					firstNonBlank(naming.externalMerchantName(), kind.label());
		});
	}

	/**
	 * 계좌는 사용자가 붙인 별칭이 은행명보다 앞선다.
	 *
	 * <p>별칭은 사용자가 여러 계좌를 구분하려고 직접 넣은 값이다. 그것을 두고
	 * "신한은행 사업용 계좌" 를 보여주면 계좌가 둘일 때 같은 이름이 두 줄 생긴다.
	 */
	private static String bankAccountName(SourceNaming naming, SourceKind kind) {
		if (isPresent(naming.accountAlias())) {
			return naming.accountAlias().strip();
		}
		if (isPresent(naming.bankName())) {
			return naming.bankName().strip() + " " + kind.label();
		}
		return kind.label();
	}

	private static String firstNonBlank(String candidate, String fallback) {
		return isPresent(candidate) ? candidate.strip() : fallback;
	}

	private static boolean isPresent(String value) {
		return value != null && !value.isBlank();
	}

	@Override
	public String toString() {
		return value;
	}
}

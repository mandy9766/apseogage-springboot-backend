package com.ssafy.apseogage.financial.integration.domain;

import java.time.LocalDate;
import java.util.List;

/**
 * 금융 제공자(계좌·거래·부채) 연동 포트.
 *
 * <p>real·mock·seed 가 <b>같은 이 인터페이스</b>를 구현한다. 실제 샘플이 나중에 들어와도
 * 정규화 계약이 바뀌지 않게 하는 것이 이 인터페이스의 목적이다 (FR-DATA-015).
 *
 * <p>모든 메서드가 {@code businessId} 를 <b>필수로</b> 받는다. 데이터 격리는 조회 시점에
 * 강제되어야 하고, 나중에 추가하는 파라미터로 두면 빠뜨린 호출이 조용히 남의 데이터를 본다.
 *
 * <p><b>자금을 움직이는 메서드는 없다.</b> 제공자에 이체·입금·출금 API 가 있어도
 * 이 포트에 노출하지 않는다 — FR-DATA-017 "계좌이체 API는 테스트 거래 생성 범위로 제한"
 * 을 문서가 아니라 타입으로 고정한다.
 */
public interface FinancialAccountPort {

	/** 이 구현이 대표하는 제공자. {@code data_source.provider} 에 그대로 저장한다. */
	ProviderCode provider();

	/** 실제 외부 호출을 하는 구현인가. {@code data_source.is_mock} 의 반대값이다. */
	boolean real();

	/**
	 * 연결 가능한 현금성 계좌 목록 (FR-DATA-001, DS-06).
	 *
	 * <p>부채 계정은 여기 담기지 않는다 — {@link #fetchLoanAccounts} 가 따로 있다 (FR-DATA-020).
	 */
	List<NormalizedAccount> fetchAccounts(Long businessId, ProviderCredential credential);

	/**
	 * 거래 내역 (FR-DATA-002, FR-DATA-003).
	 *
	 * <p>반환값이 목록이 아니라 {@link TransactionSlice} 인 이유는 "실제로 받은 구간" 을
	 * 함께 돌려주기 위해서다. 제공자가 요청 구간보다 좁게 줄 수 있다.
	 *
	 * @param from 조회 시작일(포함)
	 * @param to 조회 종료일(포함)
	 */
	TransactionSlice fetchTransactions(Long businessId, ProviderCredential credential, AccountRef account,
			LocalDate from, LocalDate to);

	/** 부채 계정 목록 — 대출 + 마이너스통장 (FR-DATA-004, FR-DATA-020). */
	List<NormalizedLoanAccount> fetchLoanAccounts(Long businessId, ProviderCredential credential);

	/**
	 * 계좌 소유 확인 시작 (FR-DATA-024, DS-07).
	 *
	 * @param authText 거래내역에 표시될 기업명. 제공자 제약상 20자 이하
	 */
	OwnershipVerification startOwnershipVerification(Long businessId, ProviderCredential credential,
			AccountRef account, String authText);

	/**
	 * 계좌 소유 확인 검증 (FR-DATA-024, DS-08).
	 *
	 * <p>만료·시도초과는 {@link IntegrationException} 으로 구분해 던진다.
	 * 값 불일치만 {@code verified = false} 다.
	 */
	OwnershipVerificationResult confirmOwnershipVerification(Long businessId, ProviderCredential credential,
			AccountRef account, String authText, String authCode);
}

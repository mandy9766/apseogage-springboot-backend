package com.ssafy.apseogage.financial.datasource.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.domain.ReconnectContext.Verification;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link ReconnectDecision} — 13단계 중 도메인이 판정하는 1~12단계.
 *
 * <p><b>순서를 고정하는 것이 이 테스트의 목적이다.</b> 개별 거절이 맞는지보다,
 * 여러 조건에 동시에 걸릴 때 <b>어느 것이 이기는지</b>가 계약이다. §"순서 고정" 이 그것을 본다.
 */
class ReconnectDecisionTest {

	private static final String ACCOUNT_HASH = "hash-account-A";
	private static final String OTHER_ACCOUNT_HASH = "hash-account-B";
	private static final String LOAN_ID = "loan-0001";

	// ── 통과 ────────────────────────────────────────────────────

	@Test
	@DisplayName("FAILED 계좌 소스 + 정상 검증 → 통과")
	void failedAccountWithValidVerificationProceeds() {
		assertThat(ReconnectDecision.evaluate(bankAccount().build()))
				.isInstanceOf(ReconnectDecision.Outcome.Proceed.class);
	}

	@Test
	@DisplayName("DISCONNECTED 계좌 소스도 통과한다 — DS-05 로 끈 소스를 되살리는 경로다")
	void disconnectedAccountProceeds() {
		assertThat(ReconnectDecision.evaluate(bankAccount().status(ConnectionStatus.DISCONNECTED).build()))
				.isInstanceOf(ReconnectDecision.Outcome.Proceed.class);
	}

	@Test
	@DisplayName("대출 REAL — 같은 외부 대출을 가리키면 통과")
	void loanWithSameExternalIdProceeds() {
		assertThat(ReconnectDecision.evaluate(loan().build()))
				.isInstanceOf(ReconnectDecision.Outcome.Proceed.class);
	}

	@Test
	@DisplayName("대출 MOCK — 인가 코드가 없어도 통과한다. 교환할 제공자가 없다")
	void mockLoanWithoutAuthorizationCodeProceeds() {
		ReconnectContext ctx = loan()
				.sourceAdapter(AdapterExposure.MOCK)
				.authorizationCodePresent(false)
				.exchangedExternalLoanId(null)
				.build();

		assertThat(ReconnectDecision.evaluate(ctx))
				.isInstanceOf(ReconnectDecision.Outcome.Proceed.class);
	}

	// ── 단계별 거절 ──────────────────────────────────────────────

	@Test
	@DisplayName("1 · 소스가 없거나 타 사업장 → 404")
	void step1NotFound() {
		assertRejected(bankAccount().sourceVisible(false).build(), ErrorCode.DATA_SOURCE_NOT_FOUND, 1);
	}

	@Test
	@DisplayName("2 · POS → 409 POS_RECONNECT_REQUIRES_CONFIRMATION")
	void step2Pos() {
		assertRejected(bankAccount().kind(SourceKind.POS).build(),
				ErrorCode.POS_RECONNECT_REQUIRES_CONFIRMATION, 2);
	}

	@Test
	@DisplayName("3 · CONNECTED → 409 DATA_SOURCE_NOT_RECONNECTABLE")
	void step3Connected() {
		assertRejected(bankAccount().status(ConnectionStatus.CONNECTED).build(),
				ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 3);
	}

	@Test
	@DisplayName("3 · CONNECTING·PARTIAL 도 재연결 불가")
	void step3OtherLiveStates() {
		assertRejected(bankAccount().status(ConnectionStatus.CONNECTING).build(),
				ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 3);
		assertRejected(bankAccount().status(ConnectionStatus.PARTIAL).build(),
				ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 3);
	}

	@Test
	@DisplayName("3 · 정산 파일 소스도 재연결 대상이 아니다")
	void step3SettlementSource() {
		assertRejected(bankAccount().kind(SourceKind.CARD_SETTLEMENT).build(),
				ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 3);
	}

	@Test
	@DisplayName("4 · 계좌인데 ownershipVerificationId 없음 → 400 (409 가 아니다)")
	void step4MissingVerificationId() {
		ReconnectContext ctx = bankAccount()
				.ownershipVerificationIdPresent(false)
				.verification(null)
				.build();

		assertRejected(ctx, ErrorCode.VALIDATION_ERROR, 4);
	}

	@Test
	@DisplayName("4 · 대출 REAL 인데 authorizationCode 없음 → 400")
	void step4MissingAuthorizationCode() {
		assertRejected(loan().authorizationCodePresent(false).build(), ErrorCode.VALIDATION_ERROR, 4);
	}

	@Test
	@DisplayName("5 · 검증행이 없거나 타 사업장·타 사용자 → 404 (403 이 아니다)")
	void step5VerificationHidden() {
		assertRejected(bankAccount().verification(null).build(), ErrorCode.DATA_SOURCE_NOT_FOUND, 5);
	}

	@Test
	@DisplayName("6 · PENDING → 422 BANK_ACCOUNT_NOT_VERIFIED")
	void step6NotVerified() {
		assertRejected(bankAccount().verificationState(VerificationState.PENDING).build(),
				ErrorCode.BANK_ACCOUNT_NOT_VERIFIED, 6);
	}

	@Test
	@DisplayName("7 · 만료 → 410")
	void step7Expired() {
		assertRejected(bankAccount().expired(true).build(),
				ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED, 7);
	}

	@Test
	@DisplayName("8 · 이미 소비됨 → 409 ALREADY_USED")
	void step8AlreadyUsed() {
		assertRejected(bankAccount().used(true).build(),
				ErrorCode.BANK_ACCOUNT_VERIFICATION_ALREADY_USED, 8);
	}

	@Test
	@DisplayName("9 · adapterMode 전환 시도 → 409")
	void step9AdapterSwitch() {
		assertRejected(bankAccount().requestedAdapter(AdapterExposure.MOCK).build(),
				ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 9);
	}

	@Test
	@DisplayName("10 · 검증행 provider 불일치 → 409")
	void step10ProviderMismatch() {
		assertRejected(bankAccount().verificationProvider(ProviderCode.MOCK).build(),
				ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 10);
	}

	@Test
	@DisplayName("11 · 다른 계좌를 가리킴 → 409")
	void step11AccountMismatch() {
		assertRejected(bankAccount().verificationHash(OTHER_ACCOUNT_HASH).build(),
				ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 11);
	}

	@Test
	@DisplayName("11 · 기존 소스에 fingerprint 가 없으면 같다고 보지 않는다")
	void step11MissingSourceHashIsNotEqual() {
		assertRejected(bankAccount().sourceHash(null).verificationHash(null).build(),
				ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 11);
	}

	@Test
	@DisplayName("12 · 다른 외부 대출을 가리킴 → 409")
	void step12LoanMismatch() {
		assertRejected(loan().exchangedExternalLoanId("loan-9999").build(),
				ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 12);
	}

	// ── 순서 고정 ────────────────────────────────────────────────

	@Nested
	@DisplayName("순서 고정 — 여러 조건에 동시에 걸릴 때 앞 단계가 이긴다")
	class Ordering {

		@Test
		@DisplayName("보이지 않는 소스가 POS 여도 404 다 (1 > 2) — 존재를 먼저 숨긴다")
		void invisibilityBeatsPos() {
			ReconnectContext ctx = bankAccount().sourceVisible(false).kind(SourceKind.POS).build();

			assertRejected(ctx, ErrorCode.DATA_SOURCE_NOT_FOUND, 1);
		}

		@Test
		@DisplayName("FAILED 인 POS 는 상태가 재연결 가능해도 POS 사유로 막는다 (2 > 3)")
		void posBeatsStatus() {
			ReconnectContext ctx = bankAccount()
					.kind(SourceKind.POS)
					.status(ConnectionStatus.FAILED)
					.build();

			assertRejected(ctx, ErrorCode.POS_RECONNECT_REQUIRES_CONFIRMATION, 2);
		}

		@Test
		@DisplayName("CONNECTED 소스는 본문이 비어 있어도 409 다 (3 > 4) — 본문을 고쳐도 결과가 같다")
		void statusBeatsBodyValidation() {
			ReconnectContext ctx = bankAccount()
					.status(ConnectionStatus.CONNECTED)
					.ownershipVerificationIdPresent(false)
					.verification(null)
					.build();

			assertRejected(ctx, ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 3);
		}

		@Test
		@DisplayName("본문에 ID 가 없으면 검증행 조회 결과보다 400 이 먼저다 (4 > 5)")
		void bodyValidationBeatsVerificationLookup() {
			ReconnectContext ctx = bankAccount()
					.ownershipVerificationIdPresent(false)
					.verification(null)
					.build();

			assertRejected(ctx, ErrorCode.VALIDATION_ERROR, 4);
		}

		@Test
		@DisplayName("남의 검증 ID 는 만료·소비 여부를 따지기 전에 404 다 (5 > 6·7·8)")
		void hiddenVerificationBeatsItsState() {
			ReconnectContext ctx = bankAccount().verification(null).build();

			ReconnectDecision.Outcome outcome = ReconnectDecision.evaluate(ctx);

			// 403 이 아니라 404 이고, 코드도 DATA_SOURCE_NOT_FOUND 그대로다.
			// 별도 코드를 만들면 "소스는 있는데 검증이 없다" 가 구분돼 존재가 새어 나간다.
			assertThat(outcome).isInstanceOf(ReconnectDecision.Outcome.Reject.class);
			ReconnectDecision.Outcome.Reject reject = (ReconnectDecision.Outcome.Reject) outcome;
			assertThat(reject.errorCode()).isEqualTo(ErrorCode.DATA_SOURCE_NOT_FOUND);
			assertThat(reject.errorCode().status().value()).isEqualTo(404);
		}

		@Test
		@DisplayName("PENDING 이면서 만료됐으면 422 다 (6 > 7) — 원인은 인증을 안 끝낸 것이다")
		void notVerifiedBeatsExpired() {
			ReconnectContext ctx = bankAccount()
					.verificationState(VerificationState.PENDING)
					.expired(true)
					.build();

			assertRejected(ctx, ErrorCode.BANK_ACCOUNT_NOT_VERIFIED, 6);
		}

		@Test
		@DisplayName("만료와 소비가 겹치면 410 이다 (7 > 8)")
		void expiredBeatsUsed() {
			assertRejected(bankAccount().expired(true).used(true).build(),
					ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED, 7);
		}

		@Test
		@DisplayName("adapterMode 전환은 계좌 불일치보다 먼저 막는다 (9 > 11)")
		void adapterSwitchBeatsAccountMismatch() {
			ReconnectContext ctx = bankAccount()
					.requestedAdapter(AdapterExposure.MOCK)
					.verificationHash(OTHER_ACCOUNT_HASH)
					.build();

			assertRejected(ctx, ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 9);
		}

		@Test
		@DisplayName("provider 불일치는 계좌 fingerprint 비교보다 먼저다 (10 > 11)")
		void providerMismatchBeatsAccountMismatch() {
			ReconnectContext ctx = bankAccount()
					.verificationProvider(ProviderCode.MOCK)
					.verificationHash(OTHER_ACCOUNT_HASH)
					.build();

			assertRejected(ctx, ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 10);
		}
	}

	@Test
	@DisplayName("거절 사유 문장은 응답이 아니라 로그용이다 — 판정 근거가 채워져 있다")
	void rejectCarriesInternalReason() {
		ReconnectDecision.Outcome outcome =
				ReconnectDecision.evaluate(bankAccount().status(ConnectionStatus.CONNECTED).build());

		assertThat(((ReconnectDecision.Outcome.Reject) outcome).why()).isNotBlank();
	}

	// ── fixture ─────────────────────────────────────────────────

	private static void assertRejected(ReconnectContext ctx, ErrorCode expected, int expectedStep) {
		ReconnectDecision.Outcome outcome = ReconnectDecision.evaluate(ctx);

		assertThat(outcome).isInstanceOf(ReconnectDecision.Outcome.Reject.class);
		ReconnectDecision.Outcome.Reject reject = (ReconnectDecision.Outcome.Reject) outcome;
		assertThat(reject.errorCode()).isEqualTo(expected);
		assertThat(reject.step()).isEqualTo(expectedStep);
	}

	private static Builder bankAccount() {
		return new Builder()
				.kind(SourceKind.BANK_ACCOUNT)
				.status(ConnectionStatus.FAILED)
				.sourceHash(ACCOUNT_HASH)
				.verificationHash(ACCOUNT_HASH)
				.ownershipVerificationIdPresent(true);
	}

	private static Builder loan() {
		return new Builder()
				.kind(SourceKind.LOAN)
				.status(ConnectionStatus.FAILED)
				.authorizationCodePresent(true)
				.sourceExternalLoanId(LOAN_ID)
				.exchangedExternalLoanId(LOAN_ID)
				.verification(null);
	}

	/** 조건 하나만 바꿔 가며 순서를 확인하려면 나머지가 전부 "정상" 이어야 한다. */
	private static final class Builder {

		private boolean sourceVisible = true;
		private SourceKind kind = SourceKind.BANK_ACCOUNT;
		private ConnectionStatus status = ConnectionStatus.FAILED;
		private ProviderCode sourceProvider = ProviderCode.SSAFY_FINANCE;
		private AdapterExposure sourceAdapter = AdapterExposure.REAL;
		private String sourceHash;
		private String sourceExternalLoanId;
		private boolean ownershipVerificationIdPresent;
		private boolean authorizationCodePresent;
		private AdapterExposure requestedAdapter;
		private String exchangedExternalLoanId;

		private boolean hasVerification = true;
		private VerificationState verificationState = VerificationState.VERIFIED;
		private boolean expired;
		private boolean used;
		private ProviderCode verificationProvider = ProviderCode.SSAFY_FINANCE;
		private String verificationHash;

		Builder sourceVisible(boolean value) {
			this.sourceVisible = value;
			return this;
		}

		Builder kind(SourceKind value) {
			this.kind = value;
			return this;
		}

		Builder status(ConnectionStatus value) {
			this.status = value;
			return this;
		}

		Builder sourceAdapter(AdapterExposure value) {
			this.sourceAdapter = value;
			return this;
		}

		Builder sourceHash(String value) {
			this.sourceHash = value;
			return this;
		}

		Builder sourceExternalLoanId(String value) {
			this.sourceExternalLoanId = value;
			return this;
		}

		Builder ownershipVerificationIdPresent(boolean value) {
			this.ownershipVerificationIdPresent = value;
			return this;
		}

		Builder authorizationCodePresent(boolean value) {
			this.authorizationCodePresent = value;
			return this;
		}

		Builder requestedAdapter(AdapterExposure value) {
			this.requestedAdapter = value;
			return this;
		}

		Builder exchangedExternalLoanId(String value) {
			this.exchangedExternalLoanId = value;
			return this;
		}

		Builder verification(Verification value) {
			this.hasVerification = value != null;
			return this;
		}

		Builder verificationState(VerificationState value) {
			this.verificationState = value;
			return this;
		}

		Builder expired(boolean value) {
			this.expired = value;
			return this;
		}

		Builder used(boolean value) {
			this.used = value;
			return this;
		}

		Builder verificationProvider(ProviderCode value) {
			this.verificationProvider = value;
			return this;
		}

		Builder verificationHash(String value) {
			this.verificationHash = value;
			return this;
		}

		ReconnectContext build() {
			Verification verification = hasVerification
					? new Verification(verificationState, expired, used, verificationProvider, verificationHash)
					: null;

			return new ReconnectContext(sourceVisible, kind, status, sourceProvider, sourceAdapter,
					sourceHash, sourceExternalLoanId, ownershipVerificationIdPresent,
					authorizationCodePresent, requestedAdapter, verification, exchangedExternalLoanId);
		}
	}
}

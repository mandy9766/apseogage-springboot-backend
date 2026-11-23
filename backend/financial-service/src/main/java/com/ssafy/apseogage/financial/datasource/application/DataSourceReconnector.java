package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.application.DataSourceReconnectService.ReconnectCommand;
import com.ssafy.apseogage.financial.datasource.application.DataSourceReconnectService.ReconnectResult;
import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.datasource.domain.ConnectionStatus;
import com.ssafy.apseogage.financial.datasource.domain.ReconnectContext;
import com.ssafy.apseogage.financial.datasource.domain.ReconnectDecision;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import com.ssafy.apseogage.financial.datasource.domain.VerificationState;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationRepository;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceRepository;
import com.ssafy.apseogage.financial.datasource.infrastructure.FinancialAccountEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.FinancialAccountRepository;
import com.ssafy.apseogage.financial.datasource.infrastructure.LoanAccountEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.LoanAccountRepository;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * DS-04 의 <b>트랜잭션 경계</b> — 판정 · 검증 소비 · 상태 복구.
 *
 * <h2>판정은 도메인이 한다</h2>
 * 13단계 중 1~12는 {@link ReconnectDecision} 이 <b>순서까지 고정해</b> 판정한다.
 * 여기서는 그 판정에 필요한 사실을 모아 넘기고, 통과한 뒤 <b>13단계(제공자 인증 실패·
 * 장애)</b>만 맡는다 — 순수 함수 안에 외부 호출을 넣을 수 없기 때문이다.
 *
 * <p>{@link DataSourceConnectService} 와 같은 이유로 별도 빈이다. 같은 클래스 안에서
 * 호출하면 {@code @Transactional} 이 프록시를 거치지 않아 트랜잭션이 열리지 않는다.
 */
@Component
public class DataSourceReconnector {

	private static final Logger log = LoggerFactory.getLogger(DataSourceReconnector.class);

	private final DataSourceRepository dataSources;
	private final AccountVerificationRepository verifications;
	private final FinancialAccountRepository accounts;
	private final LoanAccountRepository loans;
	private final Clock clock;
	private final com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding bindings;

	public DataSourceReconnector(DataSourceRepository dataSources,
			AccountVerificationRepository verifications, FinancialAccountRepository accounts,
			LoanAccountRepository loans, Clock clock,
			com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding bindings) {

		this.dataSources = dataSources;
		this.verifications = verifications;
		this.accounts = accounts;
		this.loans = loans;
		this.clock = clock;
		this.bindings = bindings;
	}

	@Transactional
	public ReconnectResult reconnect(ReconnectCommand command) {
		Instant now = clock.instant();

		// 상태를 바꾸기 전에 행을 잠근다. 재연결과 해제가 동시에 들어오면
		// 잠그지 않은 쪽이 나중에 커밋해 사용자의 해제가 사라질 수 있다.
		Optional<DataSourceEntity> found = dataSources
				.findByBusinessIdAndPublicIdForUpdate(command.businessId(), command.dataSourceId());

		ReconnectContext context = contextOf(command, found, now);
		ReconnectDecision.Outcome outcome = ReconnectDecision.evaluate(context);

		if (outcome instanceof ReconnectDecision.Outcome.Reject reject) {
			// 판정 근거는 로그에만 남긴다. 응답에 실으면 내부 판정 규칙이 드러난다.
			log.info("재연결을 거절했다. step={} code={} why={}",
					reject.step(), reject.errorCode(), reject.why());
			throw new BusinessException(reject.errorCode());
		}

		DataSourceEntity source = found.orElseThrow();

		if (context.kind().requiresOwnershipVerification()) {
			if (ProviderCode.SSAFY_FINANCE.name().equals(source.provider()) && !source.mock()) {
				var identity = bindings.require(command.businessId());
				var verification = verifications.findByBusinessIdAndRequestedByUserIdAndPublicId(
					command.businessId(), command.userId(), command.ownershipVerificationId()).orElseThrow();
				if (verification.requestedAt().isBefore(identity.createdAt()))
					throw new BusinessException(ErrorCode.BANK_ACCOUNT_NOT_VERIFIED);
				source.bindProviderIdentity(identity.credentialRef());
			}
			int consumed = verifications.consume(command.businessId(), command.userId(),
					command.ownershipVerificationId(), source.dataSourceId(), now);
			if (consumed != 1) {
				// 판정과 소비 사이에 다른 요청이 먼저 가져갔다. 트랜잭션을 되돌린다.
				throw new BusinessException(ErrorCode.BANK_ACCOUNT_VERIFICATION_ALREADY_USED);
			}
		}

		// 상태만 되살린다. 수집 이력은 손대지 않는다 (FR-DATA-016).
		source.markReconnected(now);

		return new ReconnectResult(source.publicId(), context.kind(), context.sourceAdapter(),
				accountNumberMaskedOf(command.businessId(), source.dataSourceId()), now);
	}

	/**
	 * 판정에 필요한 사실을 모은다.
	 *
	 * <p>검증행 조회에 {@code businessId} 와 {@code userId} 를 모두 건다 — 남의 것이면
	 * {@code null} 로 넘어가 도메인이 5단계에서 {@code 404} 로 처리한다. 소유자 비교를
	 * 여기서 따로 하지 않고 쿼리에 맡기면 빠뜨릴 수 없다.
	 */
	private ReconnectContext contextOf(ReconnectCommand command,
			Optional<DataSourceEntity> found, Instant now) {

		if (found.isEmpty()) {
			return hidden();
		}

		DataSourceEntity source = found.get();
		SourceKind kind = SourceKind.fromStorage(source.sourceType()).orElse(null);
		ConnectionStatus status = ConnectionStatus.fromStorage(source.connectionStatus()).orElse(null);
		if (kind == null || status == null) {
			// 계약이 표현할 수 없는 행은 존재를 드러내지 않는다 (OI-032).
			return hidden();
		}

		ReconnectContext.Verification verification = null;
		String sourceHash = null;
		if (kind.requiresOwnershipVerification()) {
			sourceHash = consumedHashOf(command.businessId(), source.dataSourceId());
			verification = verificationOf(command, now);
		}

		ProviderCode provider = providerCodeOf(source.provider());
		return new ReconnectContext(
				true,
				kind,
				status,
				provider,
				AdapterExposure.of(source.mock(), provider),
				sourceHash,
				externalLoanIdOf(command.businessId(), source.dataSourceId()),
				command.ownershipVerificationId() != null,
				command.hasAuthorizationCode(),
				command.adapterMode(),
				verification,
				command.exchangedExternalLoanId());
	}

	/** 사실을 채우지 않는다 — 도메인이 1단계에서 {@code 404} 로 멈춘다. */
	private static ReconnectContext hidden() {
		return new ReconnectContext(false, null, null, null, null, null, null,
				false, false, null, null, null);
	}

	private ReconnectContext.Verification verificationOf(ReconnectCommand command, Instant now) {
		if (command.ownershipVerificationId() == null) {
			// 4단계가 400 으로 막는다. 여기서 조회하지 않는다.
			return null;
		}
		return verifications
				.findByBusinessIdAndRequestedByUserIdAndPublicId(
						command.businessId(), command.userId(), command.ownershipVerificationId())
				.map(row -> new ReconnectContext.Verification(
						stateOf(row.verificationStatus()),
						!now.isBefore(row.expiresAt()),
						row.usedAt() != null,
						providerCodeOf(row.provider()),
						row.accountIdentityHash()))
				.orElse(null);
	}

	/**
	 * 모르는 검증 상태는 {@code null} 이 아니라 {@link VerificationState#FAILED} 로 본다.
	 *
	 * <p>{@code null} 을 넘기면 도메인이 6단계에서 {@code NullPointerException} 을 낸다.
	 * 모르는 상태를 "검증되지 않음" 으로 다루는 것이 안전한 쪽이다 — 통과시키는 것보다.
	 */
	private static VerificationState stateOf(String stored) {
		for (VerificationState state : VerificationState.values()) {
			if (state.name().equals(stored)) {
				return state;
			}
		}
		log.warn("모르는 소유 확인 상태다. 검증되지 않은 것으로 다룬다. status={}", stored);
		return VerificationState.FAILED;
	}

	/** 기존 소스가 소비한 검증행의 계좌 fingerprint. 없으면 {@code null} 이고 11단계가 막는다. */
	private String consumedHashOf(long businessId, Long dataSourceId) {
		return verifications.findFirstByBusinessIdAndDataSourceId(businessId, dataSourceId)
				.map(AccountVerificationEntity::accountIdentityHash)
				.orElse(null);
	}

	private String externalLoanIdOf(long businessId, Long dataSourceId) {
		List<LoanAccountEntity> rows =
				loans.findAllByBusinessIdAndDataSourceId(businessId, dataSourceId);
		return rows.isEmpty() ? null : rows.get(0).externalLoanId();
	}

	private String accountNumberMaskedOf(long businessId, Long dataSourceId) {
		List<FinancialAccountEntity> rows =
				accounts.findAllByBusinessIdAndDataSourceId(businessId, dataSourceId);
		return rows.isEmpty() ? null : rows.get(0).accountNumberMasked();
	}

	static ProviderCode providerCodeOf(String stored) {
		if (stored == null) {
			return null;
		}
		for (ProviderCode code : ProviderCode.values()) {
			if (code.name().equals(stored)) {
				return code;
			}
		}
		return null;
	}
}

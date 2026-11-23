package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.application.DataSourceConnectService.ConnectCommand;
import com.ssafy.apseogage.financial.datasource.application.DataSourceConnectService.ConnectResult;
import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import com.ssafy.apseogage.financial.datasource.domain.VerificationState;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationRepository;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceRepository;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * DS-02 의 <b>트랜잭션 경계</b> — 소스 생성 + 검증 일회 소비.
 *
 * <h2>왜 {@link DataSourceConnectService} 안의 메서드가 아닌가</h2>
 * 처음에는 그 서비스의 package-private 메서드에 {@code @Transactional} 을 붙였다.
 * <b>동작하지 않았다</b> — 같은 클래스 안에서 부르면 프록시를 거치지 않아 트랜잭션이
 * 열리지 않고, 조건부 UPDATE 가 {@code No active transaction} 으로 실패했다.
 *
 * <p>DataSourceReceipts가 연 트랜잭션에 참여하므로 연결·검증 소비·최초 응답 receipt가 함께 커밋된다.
 *
 * <h2>순서가 DDL 로 강제된다</h2>
 * {@code account_verification_consumption_ck} 가 소비 시점에 {@code data_source_id} 를
 * 요구하므로, 소스를 먼저 저장해 ID 를 얻어야 검증을 소비할 수 있다.
 */
@Component
public class DataSourceCreator {

	private final DataSourceRepository dataSources;
	private final AccountVerificationRepository verifications;
	private final Clock clock;
	private final com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding bindings;

	public DataSourceCreator(DataSourceRepository dataSources,
			AccountVerificationRepository verifications, Clock clock,
			com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding bindings) {

		this.dataSources = dataSources;
		this.verifications = verifications;
		this.clock = clock;
		this.bindings = bindings;
	}

	/**
	 * 소스를 만들고 검증을 소비한다. 둘은 <b>한 트랜잭션</b>이다.
	 *
	 * <p>하나만 남으면 어느 쪽이든 나쁘다 — 소스만 남으면 검증 없이 연결된 계좌가 생기고,
	 * 소비만 남으면 사용자가 1원 인증을 처음부터 다시 해야 한다.
	 * {@code DataSourceConnectRollbackTest} 가 이 경계를 실패 주입으로 확인한다.
	 */
	@Transactional
	public ConnectResult create(ConnectCommand command) {
		if (command.adapterMode() == AdapterExposure.MOCK
				&& (command.seedVersion() == null || command.seedVersion().isBlank())) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "MOCK 연결에는 Seed 버전이 필요합니다.");
		}
		SourceKind kind = command.kind();
		if (!kind.connectableViaDs02()) {
			// 존재하지 않는 유형이 아니라 이 API 가 받지 않는 유형이다. 404 가 아니다.
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"이 API 로 연결할 수 없는 소스 유형입니다.");
		}

		Instant now = clock.instant();
		AccountVerificationEntity verification = null;

		if (kind.requiresOwnershipVerification()) {
			verification = loadVerified(command, now);
			rejectDuplicateAccount(command.businessId(), verification.accountIdentityHash());
		}
		else if (command.adapterMode() == AdapterExposure.REAL && !command.hasAuthorizationCode()) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "인가 코드가 필요합니다.");
		}

		DataSourceEntity saved = dataSources.save(DataSourceEntity.connected(
				command.businessId(),
				verification == null ? command.storeId() : verification.storeId(),
				PublicId.generate(PublicId.Prefix.DATA_SOURCE).value(),
				kind.name(),
				command.provider().name(),
				command.adapterMode() == AdapterExposure.MOCK,
				command.adapterMode() == AdapterExposure.MOCK ? command.seedVersion() : null,
				now));

		if (verification != null) {
			if (command.provider() == com.ssafy.apseogage.financial.integration.domain.ProviderCode.SSAFY_FINANCE) {
				var identity = bindings.require(command.businessId());
				if (verification.requestedAt().isBefore(identity.createdAt()))
					throw new BusinessException(ErrorCode.BANK_ACCOUNT_NOT_VERIFIED);
				saved.bindProviderIdentity(identity.credentialRef());
			}
			// 조건부 UPDATE 하나로 소비한다. 0 이면 조회~소비 사이에 다른 요청이 먼저
			// 가져간 것이므로 이 트랜잭션 전체를 되돌린다.
			int consumed = verifications.consume(command.businessId(), command.userId(),
					command.ownershipVerificationId(), saved.dataSourceId(), now);
			if (consumed != 1) {
				throw new BusinessException(ErrorCode.BANK_ACCOUNT_VERIFICATION_ALREADY_USED);
			}
		}

		return new ConnectResult(saved.publicId(), kind, command.adapterMode(),
				verification == null ? null : verification.accountNumberMasked(), now);
	}

	/**
	 * 검증행을 읽고 상태를 판정한다.
	 *
	 * <p>순서는 DS-04 의 5~8단계와 같다 — 없음(404) → 미완료(422) → 만료(410) → 소비됨(409).
	 * 두 API 가 같은 상황에 다른 코드를 주면 화면이 분기를 두 벌 갖게 된다.
	 */
	private AccountVerificationEntity loadVerified(ConnectCommand command, Instant now) {
		AccountVerificationEntity verification = verifications
				.findByBusinessIdAndRequestedByUserIdAndPublicId(
						command.businessId(), command.userId(), command.ownershipVerificationId())
				// 403 이 아니라 404 다. 403 은 그 ID 가 실재함을 알려준다 (규약 §2).
				.orElseThrow(() -> new BusinessException(ErrorCode.DATA_SOURCE_NOT_FOUND));

		if (!VerificationState.VERIFIED.name().equals(verification.verificationStatus())) {
			throw new BusinessException(ErrorCode.BANK_ACCOUNT_NOT_VERIFIED);
		}
		if (!now.isBefore(verification.expiresAt())) {
			throw new BusinessException(ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED);
		}
		if (verification.usedAt() != null) {
			throw new BusinessException(ErrorCode.BANK_ACCOUNT_VERIFICATION_ALREADY_USED);
		}
		if (!verification.provider().equals(command.provider().name())) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "소유 확인과 다른 제공자입니다.");
		}
		return verification;
	}

	/**
	 * 같은 계좌가 이미 연결돼 있는가.
	 *
	 * <p>계좌번호 원문이 아니라 소비된 검증행의 {@code account_identity_hash} 로 본다
	 * (NFR-008). {@code DISCONNECTED} 소스도 중복으로 판정한다 (D-9) — 새 소스를 만들면
	 * 같은 계좌의 거래가 두 {@code data_source} 로 갈라져 이중 집계된다.
	 * 되살리는 경로는 DS-04 하나다.
	 */
	private void rejectDuplicateAccount(long businessId, String accountIdentityHash) {
		if (verifications.existsByBusinessIdAndAccountIdentityHashAndDataSourceIdIsNotNull(
				businessId, accountIdentityHash)) {
			throw new BusinessException(ErrorCode.DATA_SOURCE_ALREADY_CONNECTED);
		}
	}
}

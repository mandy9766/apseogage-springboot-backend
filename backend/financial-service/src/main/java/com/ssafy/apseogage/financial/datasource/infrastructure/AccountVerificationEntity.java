package com.ssafy.apseogage.financial.datasource.infrastructure;

import com.ssafy.apseogage.financial.datasource.domain.VerificationMethod;
import com.ssafy.apseogage.financial.datasource.domain.VerificationState;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * {@code financial.account_verification} 한 행 — 계좌 소유 확인 기록.
 *
 * <h2>BE-004 가 발급을 맡는다</h2>
 * BE-003 은 이 행을 <b>읽고 한 번 소비</b>하기만 했다. 발급({@code DS-07})과
 * 검증({@code DS-08})이 BE-004 범위이므로 {@link #start} 팩토리가 여기 생겼다.
 *
 * <h2>계좌번호 원문 필드가 없다</h2>
 * {@code account_number_masked} 와 {@code account_identity_hash} 만 매핑한다.
 * 이 두 값으로 "같은 계좌인가" 를 판정할 수 있으므로 원문이 필요 없고, 필요 없는 값을
 * 들고 있으면 새는 경로만 생긴다 (NFR-006, NFR-008).
 *
 * <p>그래서 {@code DS-08} 은 원문을 꺼내 오지 않고 <b>제공자 계좌 목록을 다시 조회해</b>
 * 토큰이 일치하는 계좌에서 얻는다 (BE-004 결정 Q3-A).
 *
 * <h2>상태 변경은 전부 조건부 UPDATE 다 — setter 를 두지 않는다</h2>
 * 읽고 나서 쓰면 그 사이에 다른 트랜잭션이 같은 행을 바꿀 수 있다. 같은 검증에 동시
 * 요청 2건이 오면 <b>둘 다 시도 횟수를 1만 올리고</b> 실제로는 2회 시도한 것이 된다.
 * 그래서 소비·시도 증가·상태 전이가 모두
 * {@link AccountVerificationRepository} 의 단일 조건부 UPDATE 다.
 *
 * <p><b>INSERT 만 엔티티로 한다.</b> 새 행은 경합 대상이 없고(아직 아무도 그 ID 를
 * 모른다), {@code public_id} 유니크 제약이 마지막 방어선으로 남는다.
 */
@Entity
@Table(name = "account_verification")
public class AccountVerificationEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "account_verification_id", nullable = false)
	private Long accountVerificationId;

	@Column(name = "business_id", nullable = false)
	private long businessId;

	@Column(name = "store_id")
	private Long storeId;

	@Column(name = "public_id", nullable = false, length = 40)
	private String publicId;

	/** 신청 사용자. DS-02·DS-04·DS-08 이 "같은 사용자인가" 를 이 값으로 본다. */
	@Column(name = "requested_by_user_id", nullable = false)
	private long requestedByUserId;

	/** 연결에 소비되면 채워진다. 그 전에는 null 이다. */
	@Column(name = "data_source_id")
	private Long dataSourceId;

	@Column(name = "financial_account_id")
	private Long financialAccountId;

	/** {@code PENDING / VERIFIED / FAILED / EXPIRED}. */
	@Column(name = "verification_status", nullable = false, length = 20)
	private String verificationStatus;

	@Column(name = "verification_method", nullable = false, length = 30)
	private String verificationMethod;

	@Column(name = "provider", nullable = false, length = 50)
	private String provider;

	@Column(name = "adapter_mode", nullable = false, length = 10)
	private String adapterMode;

	@Column(name = "bank_code", length = 50)
	private String bankCode;

	@Column(name = "account_number_masked", nullable = false, length = 100)
	private String accountNumberMasked;

	/** 정규화한 provider/은행/계좌 식별값의 서버 HMAC. 계좌번호 원문이 아니다. */
	@Column(name = "account_identity_hash", nullable = false, length = 255)
	private String accountIdentityHash;

	/**
	 * 제공자 참조값 — {@code openAccountAuth} 의 {@code transactionUniqueNo}.
	 *
	 * <p><b>{@code null} 이 두 가지를 뜻한다</b> — 제공자를 아직 부르지 않았거나,
	 * 부르는 도중에 우리가 죽어 응답을 기록하지 못했거나. 둘을 구분할 수단이 없다.
	 * 그 모호함을 어떻게 다루는지는 {@link AccountVerificationRepository#findRestorable} 에 적었다.
	 */
	@Column(name = "provider_reference", length = 255)
	private String providerReference;

	@Column(name = "failure_reason", length = 500)
	private String failureReason;

	@Column(name = "attempt_count", nullable = false)
	private int attemptCount;

	@Column(name = "max_attempts", nullable = false)
	private int maxAttempts;

	@Column(name = "requested_at", nullable = false)
	private Instant requestedAt;

	/**
	 * 국면에 따라 뜻이 다르다 — {@code PENDING} 이면 "코드 입력 시한",
	 * {@code VERIFIED} 면 "연결 완료 시한" 이다. 한 칸이 두 시한을 겸하는 이유는
	 * {@code VerificationPolicy} 참조.
	 */
	@Column(name = "expires_at", nullable = false)
	private Instant expiresAt;

	@Column(name = "verified_at")
	private Instant verifiedAt;

	/** 일회 소비 표시. {@code null} 이어야 연결에 쓸 수 있다. */
	@Column(name = "used_at")
	private Instant usedAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected AccountVerificationEntity() {
	}

	/**
	 * DS-07 이 만드는 새 소유 확인 — {@code PENDING}, 시도 0회.
	 *
	 * <h2>제공자를 부르기 <b>전</b>에 이 행을 커밋한다</h2>
	 * 순서를 뒤집으면(호출 먼저, 기록 나중) 그 사이에 프로세스가 죽었을 때
	 * <b>1원은 나갔는데 그 사실을 아는 행이 없다.</b> 되돌릴 수단이 없으므로 그 1원은
	 * 사용자 계좌에 영구히 남고, 사용자는 코드를 넣을 곳조차 없다.
	 *
	 * <p>반대 순서의 손해는 훨씬 가볍다 — 행만 남고 1원이 안 나가면 사용자는 입금을
	 * 기다리다 만료(10분)를 보고 다시 시작하면 된다. <b>손해가 비대칭이라 안전한 쪽을
	 * 기본 순서로 둔다.</b>
	 *
	 * <p>그래서 {@code providerReference} 와 {@code verificationCodeHash} 는 여기서 채우지
	 * 않는다. 전자는 호출 성공 후 별도 UPDATE 로 붙이고, 후자는 이 방식에서 영원히
	 * NULL 이다 — 인증코드는 제공자가 만들어 사용자 거래내역에만 적는다.
	 *
	 * @param expiresAt {@code VerificationPolicy.codeEntryDeadline(requestedAt)}
	 */
	public static AccountVerificationEntity start(
			long businessId,
			Long storeId,
			String publicId,
			long requestedByUserId,
			String provider,
			String adapterMode,
			VerificationMethod method,
			String bankCode,
			String accountNumberMasked,
			String accountIdentityHash,
			int maxAttempts,
			Instant requestedAt,
			Instant expiresAt) {

		AccountVerificationEntity entity = new AccountVerificationEntity();
		entity.businessId = businessId;
		entity.storeId = storeId;
		entity.publicId = publicId;
		entity.requestedByUserId = requestedByUserId;
		entity.provider = provider;
		entity.adapterMode = adapterMode;
		entity.verificationMethod = method.name();
		entity.bankCode = bankCode;
		entity.accountNumberMasked = accountNumberMasked;
		entity.accountIdentityHash = accountIdentityHash;
		entity.verificationStatus = VerificationState.PENDING.name();
		entity.attemptCount = 0;
		entity.maxAttempts = maxAttempts;
		entity.requestedAt = requestedAt;
		entity.expiresAt = expiresAt;
		entity.createdAt = requestedAt;
		entity.updatedAt = requestedAt;
		return entity;
	}

	public Long accountVerificationId() {
		return accountVerificationId;
	}

	public long businessId() {
		return businessId;
	}

	public Long storeId() {
		return storeId;
	}

	public String publicId() {
		return publicId;
	}

	public long requestedByUserId() {
		return requestedByUserId;
	}

	public Long dataSourceId() {
		return dataSourceId;
	}

	public String verificationStatus() {
		return verificationStatus;
	}

	public String verificationMethod() {
		return verificationMethod;
	}

	public String provider() {
		return provider;
	}

	public String adapterMode() {
		return adapterMode;
	}

	public String bankCode() {
		return bankCode;
	}

	public String accountNumberMasked() {
		return accountNumberMasked;
	}

	public String accountIdentityHash() {
		return accountIdentityHash;
	}

	public String providerReference() {
		return providerReference;
	}

	public int attemptCount() {
		return attemptCount;
	}

	public int maxAttempts() {
		return maxAttempts;
	}

	/** DS-07·DS-08 응답의 {@code attemptsRemaining}. 음수가 되지 않게 막는다. */
	public int attemptsRemaining() {
		return Math.max(0, maxAttempts - attemptCount);
	}

	public Instant requestedAt() {
		return requestedAt;
	}

	public Instant expiresAt() {
		return expiresAt;
	}

	public Instant verifiedAt() {
		return verifiedAt;
	}

	public Instant usedAt() {
		return usedAt;
	}

	public Instant createdAt() {
		return createdAt;
	}
}

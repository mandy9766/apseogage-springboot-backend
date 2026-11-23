package com.ssafy.apseogage.auth.auth.application;

import com.ssafy.apseogage.auth.audit.application.AuditRecorder;
import com.ssafy.apseogage.auth.audit.domain.AuditAction;
import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.domain.AuthIdentity;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.auth.domain.EmailAddress;
import com.ssafy.apseogage.auth.auth.domain.PasswordPolicy;
import com.ssafy.apseogage.auth.auth.domain.SignupIdempotency;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.LoginAttemptLimiter;
import com.ssafy.apseogage.auth.auth.infrastructure.SignupIdempotencyRepository;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.ssafy.apseogage.auth.common.error.ErrorResponse;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LocalAuthService {

	private final AppUserRepository userRepository;
	private final AuthIdentityRepository identityRepository;
	private final PasswordEncoder passwordEncoder;
	private final SessionService sessionService;
	private final SignupIdempotencyRepository signupIdempotencyRepository;
	private final EntityManager entityManager;
	private final IdentityVerificationService identityVerificationService;
	private final UserIdentityService userIdentityService;
	private final LoginAttemptLimiter loginAttemptLimiter;
	private final AuditRecorder auditRecorder;
	private final Clock clock;
	private final String dummyPasswordHash;

	public LocalAuthService(
			AppUserRepository userRepository,
			AuthIdentityRepository identityRepository,
			PasswordEncoder passwordEncoder,
			SessionService sessionService,
			SignupIdempotencyRepository signupIdempotencyRepository,
			EntityManager entityManager,
			IdentityVerificationService identityVerificationService,
			UserIdentityService userIdentityService,
			LoginAttemptLimiter loginAttemptLimiter,
			AuditRecorder auditRecorder,
			Clock clock) {
		this.userRepository = userRepository;
		this.identityRepository = identityRepository;
		this.passwordEncoder = passwordEncoder;
		this.sessionService = sessionService;
		this.signupIdempotencyRepository = signupIdempotencyRepository;
		this.entityManager = entityManager;
		this.identityVerificationService = identityVerificationService;
		this.userIdentityService = userIdentityService;
		this.loginAttemptLimiter = loginAttemptLimiter;
		this.auditRecorder = auditRecorder;
		this.clock = clock;
		// 없는 이메일도 실제 Hash 비교를 한 번 수행해 계정 열거용 시간 차이를 줄인다.
		this.dummyPasswordHash = passwordEncoder.encode("dummy-password-never-used-2026!");
	}

	@Transactional(readOnly = true)
	public EmailAvailability checkEmailAvailability(String email) {
		String normalized = EmailAddress.normalizeOrNull(email);
		if (normalized == null) {
			return new EmailAvailability(email, false, EmailAvailability.UnavailableReason.INVALID_FORMAT);
		}
		boolean exists = identityRepository.existsByProviderAndProviderUserId(
				AuthProvider.LOCAL, normalized);
		return new EmailAvailability(
				normalized,
				!exists,
				exists ? EmailAvailability.UnavailableReason.ALREADY_REGISTERED : null);
	}

	@Transactional
	public SignupResult signupIdempotent(
			UUID idempotencyKey,
			String email,
			String password,
			String nickname,
			boolean termsAgreed,
			String identityVerificationId) {
		String normalizedEmail = EmailAddress.require(email);
		PasswordPolicy.validate(password);
		String normalizedNickname = requireNickname(nickname);
		if (!termsAgreed) {
			throw validation("termsAgreed", "이용약관에 동의해 주세요.");
		}

		String requestHash = signupRequestHash(normalizedEmail, normalizedNickname, termsAgreed);
		signupIdempotencyRepository.lock(idempotencyKey);
		var previous = signupIdempotencyRepository.findById(idempotencyKey);
		if (previous.isPresent()) {
			SignupIdempotency record = previous.get();
			if (!record.hasRequestHash(requestHash)
					|| !passwordEncoder.matches(password, record.passwordHash())) {
				throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
			}

			// 가입 당시 Hash는 "같은 요청 본문인가"만 판정한다. 현재 로그인 자격증명으로
			// 다시 확인하지 않고 세션을 열면 비밀번호 변경 전 요청이 영구 로그인 수단이 된다.
			AppUser user = userRepository.findByPublicIdForUpdate(record.user().publicId().value())
					.orElseThrow(() -> new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED));
			// record.user()를 읽을 때 1차 캐시에 들어온 ACTIVE 상태는 행 잠금을 기다리는 동안
			// SUSPENDED/WITHDRAWN으로 바뀔 수 있다. 잠금을 얻은 뒤 DB 값으로 강제 갱신한다.
			entityManager.refresh(user);
			AuthIdentity currentIdentity = identityRepository
					.findByUserAndProvider(user, AuthProvider.LOCAL)
					.filter(AuthIdentity::isUsableLocalIdentity)
					.orElseThrow(() -> new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED));
			if (!passwordEncoder.matches(password, currentIdentity.passwordHash())) {
				throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
			}
			return new SignupResult(authenticated(user), true);
		}

		AppUser user = registerNewUser(
				normalizedEmail, password, normalizedNickname, identityVerificationId);
		signupIdempotencyRepository.save(
				SignupIdempotency.record(
						idempotencyKey,
						requestHash,
						passwordEncoder.encode(password),
						user,
						clock.instant()));
		return new SignupResult(authenticated(user), false);
	}

	@Transactional
	public AuthenticatedSession signup(
			String email, String password, String nickname, boolean termsAgreed) {
		String normalizedEmail = EmailAddress.require(email);
		PasswordPolicy.validate(password);
		String normalizedNickname = requireNickname(nickname);
		if (!termsAgreed) {
			throw validation("termsAgreed", "이용약관에 동의해 주세요.");
		}

		return authenticated(
				registerNewUser(normalizedEmail, password, normalizedNickname, null));
	}

	/**
	 * @param identityVerificationId 가입 전 본인인증 식별자. {@code null} 이면 CI 없이 만든다 —
	 *     계약상 선택 필드다 ({@code AuthRequests.Signup})
	 */
	private AppUser registerNewUser(
			String normalizedEmail,
			String password,
			String normalizedNickname,
			String identityVerificationId) {
		if (identityRepository.existsByProviderAndProviderUserId(
				AuthProvider.LOCAL, normalizedEmail)) {
			throw new BusinessException(ErrorCode.EMAIL_ALREADY_EXISTS);
		}

		// 계정을 만들기 전에 본다. 만든 뒤에 막으면 CI 없는 계정이 남는다.
		IdentityVerificationService.SignupVerification verified = identityVerificationId == null
				? null
				: identityVerificationService.signupVerification(identityVerificationId);
		if (verified != null && userIdentityService.ownerOfCi(verified.ci()) != null) {
			// 같은 사람이 이미 가입했다. 새 계정을 만들고 나중에 합치지 않는다 (FR-AUTH-009).
			throw new BusinessException(ErrorCode.CI_ALREADY_REGISTERED);
		}

		Instant now = clock.instant();
		AppUser user = userRepository.save(AppUser.register(normalizedEmail, normalizedNickname, now));
		String passwordHash = passwordEncoder.encode(password);
		try {
			identityRepository.saveAndFlush(
					AuthIdentity.local(user, normalizedEmail, passwordHash, now));
		} catch (DataIntegrityViolationException e) {
			// 사전 조회 이후 동시에 같은 이메일로 가입한 요청은 DB UNIQUE가 최종 차단한다.
			throw new BusinessException(ErrorCode.EMAIL_ALREADY_EXISTS);
		}

		if (verified != null) {
			try {
				userIdentityService.attachCi(
						user, verified.ci(), identityVerificationId, verified.verifiedAt(), null);
			} catch (DataIntegrityViolationException e) {
				// 같은 CI 로 동시에 두 가입이 들어왔다. UNIQUE 가 하나를 막는다.
				throw new BusinessException(ErrorCode.CI_ALREADY_REGISTERED);
			}
			// 한 번의 본인인증은 한 번만 쓴다. 실패해도 가입은 이미 끝났고 기록은 10분 뒤 사라진다.
			identityVerificationService.consumeSignupVerification(identityVerificationId);
		}

		return user;
	}

	@Transactional
	public AuthenticatedSession login(String email, String password) {
		String normalizedEmail = EmailAddress.normalizeOrNull(email);
		// 잠긴 계정은 비밀번호를 보기 전에 거절한다 — 해시 비교(≈250ms) 도 하지 않는다.
		// 없는 이메일도 같은 키로 세므로 429 가 나는 조건이 가입 여부를 드러내지 않는다.
		if (loginAttemptLimiter.isBlocked(normalizedEmail)) {
			throw new BusinessException(ErrorCode.RATE_LIMITED);
		}
		String userPublicId = normalizedEmail == null ? null : identityRepository
				.findUserPublicIdByProviderAndProviderUserId(AuthProvider.LOCAL, normalizedEmail)
				.orElse(null);
		AppUser user = userPublicId == null ? null : userRepository
				.findByPublicIdForUpdate(userPublicId)
				.orElse(null);
		AuthIdentity identity = user == null ? null : identityRepository
				.findByUserAndProvider(user, AuthProvider.LOCAL)
				.orElse(null);

		String hashToCheck = identity == null ? dummyPasswordHash : identity.passwordHash();
		boolean passwordMatches = passwordEncoder.matches(password == null ? "" : password, hashToCheck);
		if (identity == null || !passwordMatches || !identity.isUsableLocalIdentity()) {
			loginAttemptLimiter.recordFailure(normalizedEmail);
			// 실패한 시도야말로 남아야 한다 — 무차별 대입은 실패 기록으로만 보인다.
			// 별도 트랜잭션이라 아래 예외로 롤백돼도 기록은 남는다 (AuditRecorder).
			auditRecorder.record(AuditAction.LOGIN_FAILED,
					loginTarget(normalizedEmail), user == null ? null : user.internalId());
			throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
		}

		loginAttemptLimiter.reset(normalizedEmail);
		identity.recordLogin(clock.instant());
		auditRecorder.record(
				AuditAction.LOGIN_SUCCEEDED, user.publicId().value(), user.internalId());
		return authenticated(user);
	}

	private AuthenticatedSession authenticated(AppUser user) {
		return sessionService.open(user);
	}

	/**
	 * 실패한 로그인 시도의 감사 대상 (BE-040-2).
	 *
	 * <p>성공과 달리 사용자를 특정하지 못할 수 있어 <b>마스킹한 로그인 식별자</b>를 쓴다 —
	 * 같은 대상에 반복된 실패를 묶어 보려면 시도마다 같은 값이어야 한다. 원문을 넣지
	 * 않는 이유는 감사 로그 자체가 유출 대상이 되지 않게 하기 위해서다 (NFR-008).
	 *
	 * <p>형식이 틀려 정규화조차 안 되는 값은 가릴 로컬부도 없다. 그런 시도도 있었다는
	 * 사실은 남겨야 하므로 고정 문자열로 센다.
	 */
	private static String loginTarget(String normalizedEmail) {
		String masked = EmailAddress.mask(normalizedEmail);
		return masked == null ? "unknown" : masked;
	}

	private static String requireNickname(String nickname) {
		if (nickname == null) {
			throw validation("nickname", "표시명을 입력해 주세요.");
		}
		String normalized = nickname.trim();
		if (normalized.isEmpty() || normalized.length() > 20) {
			throw validation("nickname", "표시명은 1~20자로 입력해 주세요.");
		}
		return normalized;
	}

	private static BusinessException validation(String field, String reason) {
		return new BusinessException(
				ErrorCode.VALIDATION_ERROR,
				List.of(ErrorResponse.FieldError.of(field, reason)));
	}

	private static String signupRequestHash(String email, String nickname, boolean termsAgreed) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			String canonical = email + "\n" + nickname + "\n" + termsAgreed;
			return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException("SHA-256 is not available", impossible);
		}
	}
}

package com.ssafy.apseogage.auth.auth.application;

import com.ssafy.apseogage.auth.audit.application.AuditRecorder;
import com.ssafy.apseogage.auth.audit.domain.AuditAction;
import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.domain.AuthIdentity;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.auth.domain.EmailAddress;
import com.ssafy.apseogage.auth.auth.domain.PasswordPolicy;
import com.ssafy.apseogage.auth.auth.domain.PasswordResetToken;
import com.ssafy.apseogage.auth.auth.domain.SecretToken;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.PasswordResetTokenRepository;
import com.ssafy.apseogage.auth.common.api.PublicId;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * LOCAL 계정 비밀번호 재설정 (FR-AUTH-012 · AUTH-13 · AUTH-14).
 *
 * <p>Token 은 일회용이고 30분에 만료되며, 재발급하면 이전 Token 을 폐기한다.
 * 원문은 저장하지 않고 Hash 만 남긴다 (NFR-008).
 *
 * <p>메일 발송은 {@code PasswordResetController}가 {@code PasswordResetMailSender}로
 * 이어 붙인다 (S15P21A308-452).
 */
@Service
public class PasswordResetService {

	private final AuthIdentityRepository identityRepository;
	private final AppUserRepository userRepository;
	private final PasswordResetTokenRepository tokenRepository;
	private final PasswordEncoder passwordEncoder;
	private final SessionService sessionService;
	private final AuditRecorder auditRecorder;
	private final Clock clock;

	public PasswordResetService(
			AuthIdentityRepository identityRepository,
			AppUserRepository userRepository,
			PasswordResetTokenRepository tokenRepository,
			PasswordEncoder passwordEncoder,
			SessionService sessionService,
			AuditRecorder auditRecorder,
			Clock clock) {
		this.identityRepository = identityRepository;
		this.userRepository = userRepository;
		this.tokenRepository = tokenRepository;
		this.passwordEncoder = passwordEncoder;
		this.sessionService = sessionService;
		this.auditRecorder = auditRecorder;
		this.clock = clock;
	}

	/**
	 * 재설정 Token 을 발급한다 (AUTH-13).
	 *
	 * <p><b>호출자는 결과가 비어 있든 아니든 완전히 같은 응답을 내야 한다.</b>
	 * 비어 있음은 "LOCAL 계정이 없거나 쓸 수 없다"는 뜻이고, 그 차이가 응답에 드러나면
	 * 가입된 이메일을 찾는 수단이 된다 (AUTH-13 §2).
	 *
	 * <p>이메일 형식 오류만 예외다 — 계정 존재와 무관하므로 그대로 거부한다.
	 */
	@Transactional
	public Optional<PasswordResetIssued> requestReset(String email) {
		String normalizedEmail = EmailAddress.require(email);

		String userPublicId = identityRepository
				.findUserPublicIdByProviderAndProviderUserId(AuthProvider.LOCAL, normalizedEmail)
				.orElse(null);
		AppUser user = userPublicId == null ? null : userRepository
				.findByPublicIdForUpdate(userPublicId)
				.orElse(null);
		AuthIdentity identity = user == null ? null : identityRepository
				.findByUserAndProvider(user, AuthProvider.LOCAL)
				.orElse(null);
		if (identity == null || !identity.isUsableLocalIdentity()) {
			return Optional.empty();
		}

		Instant now = clock.instant();
		// FR-AUTH-012: 재발급하면 이전 Token 은 쓸 수 없다.
		revokeLiveTokens(user, now);

		SecretToken token = SecretToken.generate();
		PasswordResetToken saved = tokenRepository.save(
				PasswordResetToken.issue(user, token.hash(), now));

		return Optional.of(new PasswordResetIssued(
				user.publicId(),
				normalizedEmail,
				token.raw(),
				saved.expiresAt()));
	}

	/**
	 * Token 으로 새 비밀번호를 저장한다 (AUTH-14).
	 *
	 * <p>Token 검사를 비밀번호 정책보다 먼저 한다. 만료된 링크라면 비밀번호를 아무리 고쳐도
	 * 다시 요청해야 하므로, 정책 오류를 먼저 보여주면 사용자가 두 번 헛수고한다.
	 * 인증되지 않은 요청의 비밀번호를 Hash 하지 않게 되는 이점도 있다.
	 */
	@Transactional
	public PublicId confirmReset(String rawToken, String newPassword) {
		String requestedHash = SecretToken.hashOf(rawToken);
		String userPublicId = tokenRepository.findUserPublicIdByTokenHash(requestedHash)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESET_TOKEN_EXPIRED));
		AppUser user = userRepository.findByPublicIdForUpdate(userPublicId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESET_TOKEN_EXPIRED));

		PasswordResetToken token = tokenRepository.findByTokenHash(requestedHash)
				// UNIQUE(token_hash) 조회로 값은 이미 확인됐지만, 조회 결과를 그대로 믿지 않고
				// 상수 시간으로 한 번 더 비교한다 (AUTH-14 §5).
				.filter(found -> SecretToken.matches(found.tokenHash(), requestedHash))
				.orElseThrow(() -> new BusinessException(ErrorCode.RESET_TOKEN_EXPIRED));
		// 사용자 잠금을 기다리는 동안 만료될 수 있으므로 잠금·재조회 뒤 시각을 읽는다.
		Instant now = clock.instant();

		if (token.isConsumed()) {
			throw new BusinessException(ErrorCode.RESET_TOKEN_ALREADY_USED);
		}
		if (token.isExpired(now)) {
			throw new BusinessException(ErrorCode.RESET_TOKEN_EXPIRED);
		}

		AuthIdentity identity = identityRepository
				.findByUserAndProvider(user, AuthProvider.LOCAL)
				.filter(AuthIdentity::isUsableLocalIdentity)
				// 비활성 사용자나 사라진 LOCAL 수단은 만료와 같은 응답으로 처리한다.
				// 여기서 상태를 구분하면 Token 으로 계정 상태를 물어볼 수 있다.
				.orElseThrow(() -> new BusinessException(ErrorCode.RESET_TOKEN_EXPIRED));

		PasswordPolicy.validate(newPassword);

		identity.changePassword(passwordEncoder.encode(newPassword), now);
		token.markUsed(now);
		// 같은 사용자에게 남아 있는 다른 재설정 Token 도 함께 폐기한다.
		revokeLiveTokens(user, now);

		// AUTH-14 §5: 비밀번호가 바뀌면 기존 로그인 세션을 남겨둘 수 없다.
		// 같은 트랜잭션이라 비밀번호 변경과 함께 커밋된다.
		sessionService.closeAll(user);

		// 자격증명이 바뀐 시점이다 — 사고 추적에서 가장 먼저 찾는 기록이다 (BE-040-2).
		auditRecorder.record(
				AuditAction.PASSWORD_RESET_CONFIRMED, user.publicId().value(), user.internalId());

		// 아직 하지 않은 것: 같은 항목의 "Redis 세션·인가 Cache 제거".
		// Redis 는 S15P21A308-230 이 들어와야 한다. 그때까지는 이미 발급된 Access Token 이
		// 남은 TTL(최대 30분) 동안 살아 있다 — Refresh 로 이어지지는 않는다.
		return user.publicId();
	}

	private void revokeLiveTokens(AppUser user, Instant now) {
		List<PasswordResetToken> live =
				tokenRepository.findByUserAndUsedAtIsNullAndRevokedAtIsNull(user);
		live.forEach(token -> token.revoke(now));
		tokenRepository.saveAll(live);
	}
}

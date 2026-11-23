package com.ssafy.apseogage.auth.auth.application;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.domain.AuthIdentity;
import com.ssafy.apseogage.auth.auth.domain.EmailAddress;
import com.ssafy.apseogage.auth.auth.domain.IdentityLinkStatus;
import com.ssafy.apseogage.auth.auth.domain.ProtectedCi;
import com.ssafy.apseogage.auth.auth.domain.UserIdentity;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.UserIdentityRepository;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 확인된 CI 의 저장과 연결 후보 탐색 ({@code core.user_identity}).
 *
 * <p><b>CI 한 개는 사람 한 명이고 행도 하나다.</b> DDL 의
 * {@code UNIQUE (identity_type, identity_hash)} 가 그 규칙이며 이것이 계정 통합 키다
 * (V1 컬럼 주석 · 요구사항 v1.5 §7.1). 그래서 같은 CI 로 두 번째 사용자가 들어오면
 * <b>행을 만들지 않는다</b> — 만들 수도 없다. 그 행의 주인이 곧 연결 후보다.
 *
 * <p>{@link IdentityVerificationService} 와 나눈 이유는 <b>PortOne 호출을 트랜잭션 밖에
 * 두기 위해서</b>다. 외부 HTTP 를 트랜잭션 안에서 기다리면 그 시간만큼 DB 커넥션이 묶인다.
 * 저쪽이 PortOne 을 부르고, 결과가 나온 뒤 여기 한 번만 들어온다.
 */
@Service
public class UserIdentityService {

	private final UserIdentityRepository userIdentityRepository;
	private final AppUserRepository appUserRepository;
	private final AuthIdentityRepository authIdentityRepository;
	private final Clock clock;

	public UserIdentityService(
			UserIdentityRepository userIdentityRepository,
			AppUserRepository appUserRepository,
			AuthIdentityRepository authIdentityRepository,
			Clock clock) {
		this.userIdentityRepository = userIdentityRepository;
		this.appUserRepository = appUserRepository;
		this.authIdentityRepository = authIdentityRepository;
		this.clock = clock;
	}

	/**
	 * 확인된 CI 를 기록하고, 그 CI 가 이미 다른 계정의 것이면 그 계정을 알려준다.
	 *
	 * <p>세 갈래다.
	 * <ul>
	 *   <li>처음 보는 CI → 이 사용자의 행을 만든다. 후보 없음
	 *   <li>이미 이 사용자의 CI → 인증 기록만 갱신한다. 후보 없음 (자기 자신은 후보가 아니다)
	 *   <li>다른 사용자의 CI → <b>아무것도 쓰지 않고</b> 그 계정을 후보로 준다
	 * </ul>
	 *
	 * <p>마지막 갈래에서 쓰지 않는 것이 핵심이다. 여기서 사용자를 바꿔치기하면 <b>동의
	 * 없이 계정이 병합</b>된다 (BR-025). 병합은 AUTH-10 이 사용자 동의를 받고 한다.
	 *
	 * @return 연결 후보. 없으면 {@code null} — 오류가 아니라 "이 CI 로는 처음"이다
	 */
	@Transactional
	public VerificationOutcome.LinkCandidate recordAndFindCandidate(
			long userId,
			ProtectedCi ci,
			String identityVerificationId,
			Instant verifiedAt,
			String requestId) {

		Optional<UserIdentity> owner = userIdentityRepository
				.findByIdentityTypeAndIdentityHash(UserIdentity.TYPE_CI, ci.value());

		if (owner.isPresent()) {
			UserIdentity existing = owner.get();
			if (!existing.isOwnedBy(userId)) {
				return candidateOf(existing.user());
			}
			existing.record(ci, identityVerificationId, verifiedAt, requestId);
			return null;
		}

		AppUser user = appUserRepository.findById(userId)
				// JWT 는 유효한데 사용자가 사라졌다 (탈퇴 후 Token 이 아직 살아 있음).
				.orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));

		userIdentityRepository
				.findFirstByUserUserIdAndIdentityTypeOrderByIdentityIdAsc(
						userId, UserIdentity.TYPE_CI)
				// 이 사용자에게 다른 CI 가 있었다. 행을 늘리지 않고 최신 인증 결과로 바꾼다 —
				// 옛 값을 남겨두면 그 값으로 엉뚱한 사람과 묶인다.
				.ifPresentOrElse(
						mine -> mine.record(ci, identityVerificationId, verifiedAt, requestId),
						() -> userIdentityRepository.save(UserIdentity.verifiedCi(
								user, ci, identityVerificationId, verifiedAt, requestId,
								clock.instant())));
		return null;
	}

	/**
	 * 이 CI 의 주인 (AUTH-16 가입 전 검증). 없으면 {@code null} — "이 CI 로는 처음"이다.
	 *
	 * <p>{@link #recordAndFindCandidate} 와 달리 <b>행을 만들지 않는다.</b> 가입 전에는 붙일
	 * 사용자가 없다.
	 */
	@Transactional(readOnly = true)
	public VerificationOutcome.LinkCandidate ownerOfCi(ProtectedCi ci) {
		return userIdentityRepository
				.findByIdentityTypeAndIdentityHash(UserIdentity.TYPE_CI, ci.value())
				.map(existing -> candidateOf(existing.user()))
				.orElse(null);
	}

	/**
	 * 가입으로 막 만들어진 사용자에게 CI 행을 붙인다 (AUTH-02 + 가입 전 본인인증).
	 *
	 * <p>호출자가 이미 주인 없음을 확인하고 같은 트랜잭션 안에서 부른다. 그래도 동시에 같은
	 * CI 로 두 가입이 들어오면 {@code UNIQUE (identity_type, identity_hash)} 가 하나를 막는다.
	 */
	public void attachCi(
			AppUser user,
			ProtectedCi ci,
			String identityVerificationId,
			Instant verifiedAt,
			String requestId) {
		userIdentityRepository.save(UserIdentity.verifiedCi(
				user, ci, identityVerificationId, verifiedAt, requestId, clock.instant()));
	}

	/**
	 * 이 CI 가 <b>이미</b> 그 사용자의 것인가 (AUTH-12 재인증의 근거).
	 *
	 * <p>{@link #recordAndFindCandidate} <b>전에</b> 불러야 한다. 저쪽은 사용자의 다른 CI 를
	 * 새 값으로 덮어쓰므로 그 뒤에는 항상 {@code true} 가 된다.
	 */
	@Transactional(readOnly = true)
	public boolean isOwnCi(long userId, ProtectedCi ci) {
		return userIdentityRepository
				.findByIdentityTypeAndIdentityHash(UserIdentity.TYPE_CI, ci.value())
				.filter(existing -> existing.isOwnedBy(userId))
				.isPresent();
	}

	/**
	 * 저장된 후보 공개 ID 로 요약을 다시 만든다 — 이미 {@code VERIFIED} 인 검증을 재조회할 때.
	 *
	 * <p>{@code null} 이면 후보가 없었던 것이다. 그 사이 사용자가 사라졌으면 후보도 없다 —
	 * 없는 계정에 연결하라고 안내할 수는 없다.
	 */
	@Transactional(readOnly = true)
	public VerificationOutcome.LinkCandidate candidateOf(String candidateUserPublicId) {
		if (candidateUserPublicId == null) {
			return null;
		}
		return appUserRepository.findByPublicId(candidateUserPublicId)
				.map(this::candidateOf)
				.orElse(null);
	}

	private VerificationOutcome.LinkCandidate candidateOf(AppUser candidate) {
		List<String> providers = authIdentityRepository
				.findByUserAndLinkStatus(candidate, IdentityLinkStatus.LINKED)
				.stream()
				.map(AuthIdentity::provider)
				.map(Enum::name)
				.distinct()
				.sorted()
				.toList();

		return new VerificationOutcome.LinkCandidate(
				candidate.publicId().value(),
				EmailAddress.mask(candidate.email()),
				providers);
	}
}

package com.ssafy.apseogage.auth.business.application;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.business.domain.Business;
import com.ssafy.apseogage.auth.business.domain.BusinessIdempotency;
import com.ssafy.apseogage.auth.business.domain.BusinessMember;
import com.ssafy.apseogage.auth.business.domain.Industry;
import com.ssafy.apseogage.auth.business.domain.MemberStatus;
import com.ssafy.apseogage.auth.business.domain.Store;
import com.ssafy.apseogage.auth.business.infrastructure.BusinessIdempotencyRepository;
import com.ssafy.apseogage.auth.business.infrastructure.BusinessMemberRepository;
import com.ssafy.apseogage.auth.business.infrastructure.BusinessRepository;
import com.ssafy.apseogage.auth.business.infrastructure.StoreRepository;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.ssafy.apseogage.auth.common.error.ErrorResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 사업장 생성·조회·수정·목록 (BIZ-01~04 · FR-AUTH-004·005·006).
 *
 * <p><b>타 사업장은 403 이 아니라 404 다</b> (공통규약 §2). 403 을 주면 "그 사업장은
 * 존재한다"는 정보가 새어 나간다.
 *
 * <p>권한을 바꾸는 경로는 커밋 뒤에 캐시를 지운다 — 자세한 이유는
 * {@link PermissionCacheWriter#evict}.
 */
@Service
public class BusinessService {

	private final AppUserRepository userRepository;
	private final BusinessRepository businessRepository;
	private final BusinessMemberRepository memberRepository;
	private final BusinessIdempotencyRepository idempotencyRepository;
	private final StoreRepository storeRepository;
	private final PermissionCacheWriter cacheWriter;
	private final Clock clock;

	public BusinessService(
			AppUserRepository userRepository,
			BusinessRepository businessRepository,
			BusinessMemberRepository memberRepository,
			BusinessIdempotencyRepository idempotencyRepository,
			StoreRepository storeRepository,
			PermissionCacheWriter cacheWriter,
			Clock clock) {
		this.userRepository = userRepository;
		this.businessRepository = businessRepository;
		this.memberRepository = memberRepository;
		this.idempotencyRepository = idempotencyRepository;
		this.storeRepository = storeRepository;
		this.cacheWriter = cacheWriter;
		this.clock = clock;
	}

	/**
	 * BIZ-01 사업장 생성.
	 *
	 * <p>사업장·권한·대표 지정이 <b>한 트랜잭션</b>이다. 권한 없는 사업장이나 주인 없는
	 * 권한이 남으면 Gateway 판정이 어긋난다.
	 *
	 * @return 새로 만들었으면 {@code created=true}, 같은 키의 재요청이면 {@code false}
	 */
	@Transactional
	public BusinessCreation create(
			long userId,
			UUID idempotencyKey,
			String name,
			String industry,
			Long minimumReserveAmount,
			LocalDate openedOn) {
		String normalizedName = requireName(name);
		Industry parsedIndustry = requireIndustry(industry);
		long reserve = requireReserve(minimumReserveAmount);
		String requestHash = requestHash(normalizedName, parsedIndustry, reserve, openedOn);

		// 사용자 행을 먼저 잠근다. 이유가 둘이다.
		//
		// 1. 같은 사용자의 최초 사업장 생성 두 건을 직렬화한다. 잠그지 않으면 둘 다
		//    "대표 없음"을 보고 business_one_primary_uq 에 함께 걸린다.
		// 2. **멱등성 조회를 잠금 안에서 한다.** 잠금 전에 조회하면, 진 쪽은 이미
		//    "없음"을 본 뒤라 사업장을 또 만들고 PK 충돌로 409 가 난다 — 본문이 같은데
		//    "다른 본문 재사용" 코드를 주는 셈이라 계약 위반이다 (common.md §8.4).
		AppUser user = userRepository.findByIdForUpdate(userId)
				.orElseThrow(BusinessException::notFound);

		var replayed = idempotencyRepository.findByUserAndIdempotencyKey(user, idempotencyKey);
		if (replayed.isPresent()) {
			BusinessIdempotency record = replayed.orElseThrow();
			if (!record.hasRequestHash(requestHash)) {
				throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
			}
			return new BusinessCreation(view(record.business()), false);
		}

		boolean primary = !businessRepository.existsByOwnerAndPrimaryIsTrue(user);

		Business business = businessRepository.save(Business.open(
				user, normalizedName, parsedIndustry, reserve, openedOn, primary, clock.instant()));
		memberRepository.save(BusinessMember.owner(business, user, clock.instant()));
		idempotencyRepository.saveAndFlush(BusinessIdempotency.record(
				user, idempotencyKey, requestHash, business, clock.instant()));
		evictAfterCommit(user.publicId().value());
		return new BusinessCreation(view(business), true);
	}

	/**
	 * 커밋된 뒤에 캐시를 지운다.
	 *
	 * <p>트랜잭션 안에서 지우면, 커밋 전에 들어온 조회가 <b>아직 옛 권한</b>으로 캐시를
	 * 다시 채운다. 그러면 새 사업장이 TTL 동안 안 보인다.
	 */
	private void evictAfterCommit(String userPublicId) {
		TransactionSynchronizationManager.registerSynchronization(
				new TransactionSynchronization() {
					@Override
					public void afterCommit() {
						cacheWriter.evict(userPublicId);
					}
				});
	}

	/** BIZ-02 사업장 조회. */
	@Transactional(readOnly = true)
	public BusinessView read(long userId, String businessPublicId) {
		return view(accessibleMembership(userId, businessPublicId).business());
	}

	/**
	 * BIZ-03 사업장 정보 수정.
	 *
	 * @param expectedVersion {@code If-Match} 가 준 값. 불일치면 {@code 409 VERSION_CONFLICT}
	 */
	@Transactional
	public BusinessView update(
			long userId,
			String businessPublicId,
			long expectedVersion,
			String name,
			String industry,
			Long minimumReserveAmount) {
		if (name == null && industry == null && minimumReserveAmount == null) {
			throw validation("body", "변경할 항목을 하나 이상 보내 주세요.");
		}
		Business business = businessRepository.findByPublicIdForUpdate(businessPublicId)
				.orElseThrow(BusinessException::notFound);
		accessibleMembership(userId, businessPublicId);
		if (business.version() != expectedVersion) {
			// JPA @Version 이 flush 때 잡아주지만, 그때는 이미 다른 쓰기가 섞인다.
			// 계약이 If-Match 를 요구하므로 진입 시점에 본다.
			throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		}

		String normalizedName = name == null ? null : requireName(name);
		Industry parsedIndustry = industry == null ? null : requireIndustry(industry);
		if (minimumReserveAmount != null && minimumReserveAmount < 0) {
			throw validation("minimumReserveAmount", "최소 유지 희망 잔액은 0원 이상이어야 합니다.");
		}

		try {
			business.update(normalizedName, parsedIndustry, minimumReserveAmount, clock.instant());
			for (Store store : storeRepository.findByBusinessOrderByPrimaryDescStoreIdAsc(business)) {
				store.inheritBusinessSettings(clock.instant());
			}
			businessRepository.saveAndFlush(business);
		} catch (ObjectOptimisticLockingFailureException concurrent) {
			throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		}
		// name 과 minimumReserveAmount 는 캐시된 BusinessAccess 에 들어 있다.
		// 지우지 않으면 TTL 동안 옛 금액이 남고, 그 값은 Simulation 접수가 쓰는
		// 서버 소유 판정값이다 (FR-AUTH-006).
		for (BusinessMember member : memberRepository.findByBusinessAndStatus(business, MemberStatus.ACTIVE)) {
			evictAfterCommit(member.user().publicId().value());
		}
		return view(business);
	}

	/**
	 * BIZ-04 내 사업장 목록.
	 *
	 * <p>인증된 사용자의 활성 멤버십만 본다. Client 가 userId 를 보내지 않는다 —
	 * 탈퇴·권한 해제된 사업장과 타 사용자 사업장은 들어오지 않는다.
	 */
	@Transactional(readOnly = true)
	public Page<BusinessSummary> list(long userId, Pageable pageable) {
		AppUser user = userRepository.findById(userId)
				.orElseThrow(BusinessException::notFound);
		Page<BusinessMember> memberships =
				memberRepository.findByUserAndStatus(user, MemberStatus.ACTIVE, pageable);

		// 사업장마다 매장을 따로 조회하면 페이지 크기만큼 쿼리가 난다 (N+1).
		// 계약상 size 가 최대 100 이라 최악 100 쿼리다. 한 번에 읽는다 —
		// PermissionService.accessesOf 가 쓰는 것과 같은 방식이다.
		Map<String, String> primaryStoreIds = primaryStoreIdsOf(
				memberships.getContent().stream().map(BusinessMember::business).toList());

		return memberships.map(membership -> {
			Business business = membership.business();
			return new BusinessSummary(
					business.publicId().value(),
					business.name(),
					membership.role(),
					primaryStoreIds.get(business.publicId().value()));
		});
	}

	/** 사업장 공개 ID → 대표 매장 공개 ID. 매장이 없는 사업장은 키가 없다. */
	private Map<String, String> primaryStoreIdsOf(List<Business> businesses) {
		if (businesses.isEmpty()) {
			return Map.of();
		}
		Map<String, String> primaryStoreIds = new LinkedHashMap<>();
		for (Store store : storeRepository.findByBusinessIn(businesses)) {
			if (store.isPrimary()) {
				primaryStoreIds.put(store.business().publicId().value(), store.publicId().value());
			}
		}
		return primaryStoreIds;
	}

	/** 접근할 수 없으면 {@code 404} 다. "없음"과 "남의 것"을 구분하지 않는다. */
	private BusinessMember accessibleMembership(long userId, String businessPublicId) {
		AppUser user = userRepository.findById(userId)
				.orElseThrow(BusinessException::notFound);
		return memberRepository
				.findByUserAndBusinessPublicIdAndStatus(
						user, businessPublicId, MemberStatus.ACTIVE)
				.orElseThrow(BusinessException::notFound);
	}

	private static BusinessView view(Business business) {
		return new BusinessView(
				business.publicId().value(),
				business.name(),
				business.industry(),
				business.minimumReserveAmount(),
				business.openedOn(),
				// twinVersion 은 Financial Service 의 Twin 상태를 봐야 한다.
				// 계약이 null 을 허용하므로 그 연동이 들어올 때까지 비워 둔다.
				null,
				business.createdAt(),
				business.updatedAt(),
				business.version());
	}

	private static String requireName(String name) {
		if (name == null) {
			throw validation("name", "사업장명을 입력해 주세요.");
		}
		String normalized = name.trim();
		if (normalized.isEmpty() || normalized.length() > Business.NAME_MAX) {
			throw validation("name", "사업장명은 1~" + Business.NAME_MAX + "자로 입력해 주세요.");
		}
		return normalized;
	}

	private static Industry requireIndustry(String industry) {
		if (industry == null || industry.isBlank()) {
			throw validation("industry", "업종을 선택해 주세요.");
		}
		try {
			return Industry.valueOf(industry.trim().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException unknown) {
			throw validation("industry", "지원하지 않는 업종입니다.");
		}
	}

	private static long requireReserve(Long minimumReserveAmount) {
		if (minimumReserveAmount == null) {
			throw validation("minimumReserveAmount", "최소 유지 희망 잔액을 입력해 주세요.");
		}
		if (minimumReserveAmount < 0) {
			throw validation("minimumReserveAmount", "최소 유지 희망 잔액은 0원 이상이어야 합니다.");
		}
		return minimumReserveAmount;
	}

	/** 같은 키를 다른 본문에 재사용했는지 보는 값이다. 본문 원문은 저장하지 않는다. */
	private static String requestHash(
			String name, Industry industry, long minimumReserveAmount, LocalDate openedOn) {
		String material = String.join("",
				name, industry.name(), Long.toString(minimumReserveAmount),
				openedOn == null ? "" : openedOn.toString());
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
					.digest(material.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException("SHA-256 을 쓸 수 없다.", impossible);
		}
	}

	private static BusinessException validation(String field, String reason) {
		return new BusinessException(
				ErrorCode.VALIDATION_ERROR,
				List.of(ErrorResponse.FieldError.of(field, reason)));
	}
}

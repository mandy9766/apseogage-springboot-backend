package com.ssafy.apseogage.auth.business.application;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.business.domain.Business;
import com.ssafy.apseogage.auth.business.domain.BusinessMember;
import com.ssafy.apseogage.auth.business.domain.BusinessStatus;
import com.ssafy.apseogage.auth.business.domain.MemberStatus;
import com.ssafy.apseogage.auth.business.domain.Store;
import com.ssafy.apseogage.auth.business.infrastructure.BusinessMemberRepository;
import com.ssafy.apseogage.auth.business.infrastructure.StoreRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 사용자의 사업장 접근 권한 (AUTH-I01 · NFR-011).
 *
 * <p><b>Auth 가 권한 캐시의 유일한 writer 다.</b> Gateway 는 읽기만 하고, miss 면 이
 * 서비스를 Internal REST 로 부른다. Gateway 는 DB 로 fallback 하지 않는다 (CLAUDE.md §5).
 *
 * <p>권한이 바뀌면 {@link PermissionCacheWriter#evict} 로 즉시 지운다. Auth 는 Kafka
 * Producer 를 가질 수 없으므로 (CLAUDE.md §5) 유일 writer 가 직접 지우는 것이 유일한
 * 즉시 무효화 수단이다. 그것마저 실패해도 TTL 이 받아낸다.
 */
@Service
public class PermissionService {

	private final AppUserRepository userRepository;
	private final BusinessMemberRepository memberRepository;
	private final StoreRepository storeRepository;
	private final PermissionCacheWriter cacheWriter;

	public PermissionService(
			AppUserRepository userRepository,
			BusinessMemberRepository memberRepository,
			StoreRepository storeRepository,
			PermissionCacheWriter cacheWriter) {
		this.userRepository = userRepository;
		this.memberRepository = memberRepository;
		this.storeRepository = storeRepository;
		this.cacheWriter = cacheWriter;
	}

	/**
	 * 권한을 읽고 캐시를 채운다 (AUTH-I01).
	 *
	 * <p>모르는 사용자도 빈 목록으로 답한다. 존재 여부를 알려주지 않는다.
	 */
	@Transactional(readOnly = true)
	public UserPermissions permissionsOf(String userPublicId) {
		UserPermissions permissions = userRepository.findByPublicId(userPublicId)
				.map(user -> new UserPermissions(
						userPublicId, user.internalId(), user.sessionsInvalidatedAt(), accessesOf(user)))
				.orElseGet(() -> new UserPermissions(userPublicId, null, null, List.of()));
		cacheWriter.put(permissions);
		return permissions;
	}

	private List<BusinessAccess> accessesOf(AppUser user) {
		List<BusinessMember> memberships =
				memberRepository.findByUserAndStatus(user, MemberStatus.ACTIVE).stream()
						.filter(member -> member.business().status() == BusinessStatus.ACTIVE).toList();
		if (memberships.isEmpty()) {
			return List.of();
		}

		List<Business> businesses = memberships.stream().map(BusinessMember::business).toList();
		// 사업장마다 매장을 따로 조회하면 사업장 수만큼 쿼리가 난다 (N+1).
		Map<String, List<String>> storeIds = new LinkedHashMap<>();
		Map<String, String> primaryStoreIds = new LinkedHashMap<>();
		Map<String, Map<String, Long>> internalStoreIds = new LinkedHashMap<>();
		for (Store store : storeRepository.findByBusinessIn(businesses)) {
			if (!store.isActive()) continue;
			String businessId = store.business().publicId().value();
			internalStoreIds.computeIfAbsent(businessId, key -> new LinkedHashMap<>())
					.put(store.publicId().value(), store.internalId());
			storeIds.computeIfAbsent(businessId, key -> new ArrayList<>())
					.add(store.publicId().value());
			if (store.isPrimary()) {
				primaryStoreIds.put(businessId, store.publicId().value());
			}
		}

		return memberships.stream()
				.map(membership -> {
					Business business = membership.business();
					String businessId = business.publicId().value();
					return new BusinessAccess(
							businessId,
							business.name(),
							membership.role(),
							primaryStoreIds.get(businessId),
							storeIds.getOrDefault(businessId, List.of()),
							business.minimumReserveAmount(), business.internalId(),
							internalStoreIds.getOrDefault(businessId, Map.of()));
				})
				.toList();
	}
}

package com.ssafy.apseogage.auth.business.presentation;

import com.ssafy.apseogage.auth.business.application.PermissionService;
import com.ssafy.apseogage.auth.business.application.UserPermissions;
import com.ssafy.apseogage.auth.common.api.ApiPaths;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 권한 조회 (AUTH-I01 · NFR-011).
 *
 * <p><b>{@code X-User-Id} 를 받지 않는다.</b> 사용자 문맥 자체가 조회 대상이라 경로에
 * 담는다 (공통규약 §13.3). Gateway 는 JWT {@code sub} 에서 얻은 {@code usr_} 공개 ID 로
 * 부른다 — 그 시점에는 내부 숫자 ID 를 모른다.
 *
 * <p>조회하면서 Redis 캐시를 채운다. Auth 가 그 캐시의 <b>유일한 writer</b> 다.
 *
 * <p>모르는 사용자도 빈 목록으로 {@code 200} 이다. {@code 404} 로 답하면 존재하는
 * 사용자 ID 를 찾는 수단이 된다. Gateway 는 어느 쪽이든 통과시키지 않는다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/auth/users")
public class PermissionController {

	private final PermissionService permissionService;

	public PermissionController(PermissionService permissionService) {
		this.permissionService = permissionService;
	}

	@GetMapping("/{userId}/permissions")
	public UserPermissions permissions(@PathVariable String userId) {
		return permissionService.permissionsOf(userId);
	}
}
